package app.fueltracker.ui.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.io.Backup
import app.fueltracker.core.io.BackupData
import app.fueltracker.core.io.CsvExport
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.activeVehicle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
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

    /** Runs one operation at a time; a second tap while one runs is ignored. */
    private suspend fun perform(block: suspend () -> String) {
        if (!lock.tryLock()) return
        _busy.value = true
        try {
            _message.value = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                "Couldn't save the file"
            } catch (e: SecurityException) {
                "Couldn't save the file"
            }
        } finally {
            _busy.value = false
            lock.unlock()
        }
    }

    /** The vehicle Home shows; exports are for that vehicle. */
    private suspend fun exportVehicleId(): Long? =
        activeVehicle(repo.vehicles().first(), prefs.data.first().selectedVehicleId)?.id

    suspend fun exportFillUps(uri: Uri) = perform {
        val id = exportVehicleId() ?: return@perform "No vehicle to export"
        val list = repo.fillUps(id).first().sortedWith(compareBy({ it.time }, { it.odometerKm }))
        docs.write(uri, CsvExport.fillUps(list))
        "Fill-ups exported"
    }

    suspend fun exportCosts(uri: Uri) = perform {
        val id = exportVehicleId() ?: return@perform "No vehicle to export"
        val list = repo.costs(id).first().sortedWith(compareBy({ it.date }, { it.id }))
        docs.write(uri, CsvExport.costs(list, repo.categories().first()))
        "Costs exported"
    }

    suspend fun backup(uri: Uri) = perform {
        docs.write(uri, Backup.encode(repo.exportBackup()))
        "Backup saved"
    }

    /** Replaces all data with the backup in [uri]. Nothing changes when the file can't be used. */
    suspend fun restore(uri: Uri) = perform {
        val text = try {
            docs.read(uri)
        } catch (e: IOException) {
            return@perform "Couldn't read the file"
        } catch (e: SecurityException) {
            return@perform "Couldn't read the file"
        }
        val data: BackupData = try {
            Backup.decode(text)
        } catch (e: IllegalArgumentException) { // SerializationException is one too
            return@perform if (e.message == NEWER) NEWER else NOT_A_BACKUP
        } catch (e: IllegalStateException) {
            return@perform NOT_A_BACKUP
        }
        try {
            repo.restoreBackup(data)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@perform "Restore failed: ${e.message ?: e.javaClass.simpleName}"
        }
        // No rides were tracked between the backup and now: end any open period at the backup's time.
        repo.closeOpenTrackingPeriod(backupTime(data) ?: clock.instant())
        afterRestore(prefs.data.first().trackingEnabled)
        "Backup restored"
    }

    private fun backupTime(d: BackupData): Instant? =
        try { Instant.parse(d.exportedAt) } catch (e: DateTimeParseException) { null }

    companion object {
        const val NEWER = "Backup is from a newer app version"
        const val NOT_A_BACKUP = "This file isn't a Fuel Tracker backup"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FuelTrackerApp
                val c = app.container
                DataViewModel(c.repository, c.prefs, ContentResolverDocuments(app.contentResolver), c.clock) { enabled ->
                    // A fresh registration: the restored settings may switch tracking on, and the entered activity
                    // types from before are stale. Switched off, the registration and any ride are stopped.
                    if (enabled) c.tracking.reconcile(freshRegistration = true) else c.tracking.setEnabled(false)
                }
            }
        }
    }
}
