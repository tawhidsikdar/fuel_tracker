package app.fueltracker.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.io.Backup
import app.fueltracker.core.io.BackupData
import app.fueltracker.core.io.CsvExport
import app.fueltracker.data.DataWriteLock
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.activeVehicle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Reads and writes the documents the system file picker returns. Behind an interface so tests can fake it. */
interface DocumentStore {
    suspend fun write(uri: Uri, text: String)
    suspend fun read(uri: Uri): String
}

class ContentResolverDocuments(private val resolver: ContentResolver) : DocumentStore {
    override suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        // "wt" truncates, so a shorter file over a longer one leaves no old bytes behind.
        val out = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
        out.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
    }

    override suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        input.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}

/** Settings › Data: CSV export, backup and restore (§8). Results are shown through [message]. */
class DataViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val docs: DocumentStore,
    private val clock: Clock,
    /** Replaces the settings with the backup's; a seam for tests. */
    private val restoreSettings: suspend (Map<String, String>) -> Unit = prefs::restore,
    /** Brings ride tracking in line with the restored settings; given whether tracking is on in them. */
    private val afterRestore: suspend (trackingEnabled: Boolean) -> Unit,
) : ViewModel() {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val lock = Mutex()

    private fun today() = LocalDate.now(clock)
    fun fillUpsFileName() = "fuel-tracker-fillups-${today()}.csv"
    fun costsFileName() = "fuel-tracker-costs-${today()}.csv"
    fun backupFileName() = "fuel-tracker-backup-${today()}.json"

    fun clearMessage() { _message.value = null }

    /**
     * Runs operations one after another in [viewModelScope], so leaving or rotating the screen does not cancel them
     * (the buttons are disabled while [busy]). Any failure becomes a message; nothing escapes to crash the app.
     */
    private fun perform(failure: String, block: suspend () -> String): Job = viewModelScope.launch {
        lock.lock()
        _busy.value = true
        try {
            _message.value = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, failure, e)
                failure
            }
        } finally {
            _busy.value = false
            lock.unlock()
        }
    }

    /** The vehicle Home shows; exports are for that vehicle. */
    private suspend fun exportVehicleId(): Long? =
        activeVehicle(repo.vehicles().first(), prefs.data.first().selectedVehicleId)?.id

    fun exportFillUps(uri: Uri): Job = perform(SAVE_FAILED) {
        val id = exportVehicleId() ?: return@perform "No vehicle to export"
        val list = repo.fillUps(id).first().sortedWith(compareBy({ it.time }, { it.odometerKm }))
        docs.write(uri, CsvExport.fillUps(list))
        "Fill-ups exported"
    }

    fun exportCosts(uri: Uri): Job = perform(SAVE_FAILED) {
        val id = exportVehicleId() ?: return@perform "No vehicle to export"
        val list = repo.costs(id).first().sortedWith(compareBy({ it.date }, { it.id }))
        docs.write(uri, CsvExport.costs(list, repo.categories().first()))
        "Costs exported"
    }

    fun backup(uri: Uri): Job = perform(SAVE_FAILED) {
        docs.write(uri, Backup.encode(repo.exportBackup()))
        "Backup saved"
    }

    /**
     * Replaces all data with the backup in [uri]. Nothing changes when the file can't be read or decoded. Once the
     * database is replaced, settings, tracking periods and tracking registration are always brought in line too,
     * even if the view model is cleared meanwhile.
     */
    fun restore(uri: Uri): Job = perform("Restore failed") {
        val text = try {
            docs.read(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@perform READ_FAILED
        }
        val data: BackupData = try {
            Backup.decode(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // bad JSON, missing fields, unreadable dates, a newer version…
            return@perform if (e is IllegalArgumentException && e.message == NEWER) NEWER else NOT_A_BACKUP
        }
        withContext(NonCancellable) {
            // Under the data lock: a daily check or a ride being saved must not interleave with the replacement.
            val settingsRestored = DataWriteLock.withLock {
                try {
                    repo.restoreDatabase(data)
                } catch (e: Exception) {
                    Log.w(TAG, "Restore failed", e)
                    return@withLock null
                }
                try {
                    restoreSettings(data.settings)
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "Settings restore failed", e)
                    false
                }
            } ?: return@withContext "Restore failed; your data was not changed"
            try {
                // No rides were tracked between the backup and now: end any open period at the backup's time.
                repo.closeOpenTrackingPeriod(backupTime(data) ?: clock.instant())
                afterRestore(prefs.data.first().trackingEnabled)
            } catch (e: Exception) {
                Log.w(TAG, "Tracking update after restore failed", e)
            }
            if (settingsRestored) "Backup restored" else "Data restored, but settings could not be restored"
        }
    }

    private fun backupTime(d: BackupData): Instant? =
        try { Instant.parse(d.exportedAt) } catch (e: DateTimeParseException) { null }

    companion object {
        const val NEWER = "Backup is from a newer app version"
        const val NOT_A_BACKUP = "This file isn't a Fuel Tracker backup"
        private const val SAVE_FAILED = "Couldn't save the file"
        private const val READ_FAILED = "Couldn't read the file"
        private const val TAG = "DataViewModel"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FuelTrackerApp
                val c = app.container
                DataViewModel(c.repository, c.prefs, ContentResolverDocuments(app.contentResolver), c.clock) { enabled: Boolean ->
                    // A fresh registration: the restored settings may switch tracking on, and the entered activity
                    // types from before are stale. Switched off, the registration and any ride are stopped.
                    if (enabled) c.tracking.reconcile(freshRegistration = true) else c.tracking.setEnabled(false)
                }
            }
        }
    }
}
