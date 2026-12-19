package app.fueltracker.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.io.FuelioCsv
import app.fueltracker.core.io.FuelioParseResult
import app.fueltracker.core.io.ImportMerge
import app.fueltracker.core.io.ImportPlan
import app.fueltracker.core.io.ImportedVehicle
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.DataWriteLock
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.activeVehicle
import app.fueltracker.data.trackedVehicle
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.Units
import app.fueltracker.ui.forms.toOdometer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One picked file: its display name and how to read it (called off the main thread). */
class ImportFile(val name: String, val read: () -> String)

/** One preview card: a vehicle from one Fuelio file. */
data class ImportPreviewItem(
    val fileName: String,
    val plan: ImportPlan,
    val vehicleName: String,
    /** The active vehicle with the same name that the import merges into, or null for a new vehicle. */
    val existingVehicleId: Long?,
    val summaryText: String,
    /** "0 new, 10 duplicates skipped" when anything is already in the app; otherwise null. */
    val duplicatesText: String?,
    val warnings: List<String>,
    /** The odometer when the owner got the vehicle, in the chosen distance unit. */
    val startOdometer: String,
    /** The option's label, or null when the file has no oil change with an odometer. */
    val oilChangeText: String?,
    val setOilChange: Boolean,
    internal val parsed: ImportedVehicle,
    internal val fileWarnings: List<String>,
    internal val loadedStartOdometer: String,
    internal val existingStartOdometerKm: Double?,
)

sealed interface ImportState {
    data object Idle : ImportState
    data object Parsing : ImportState
    data class Preview(
        val items: List<ImportPreviewItem>,
        val importing: Boolean = false,
        /** The card whose starting odometer is not a valid number. */
        val invalidIndex: Int? = null,
    ) : ImportState {
        val plans: List<ImportPlan> get() = items.map { it.plan }
    }
    data class Done(val vehicleId: Long) : ImportState
    data class Error(val message: String) : ImportState
}

/** Fuelio CSV import (§8): parse and plan off the main thread, preview, then save. */
class ImportViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val work: CoroutineDispatcher = Dispatchers.Default,
    /** The Fuelio parser; a seam for tests. */
    private val parse: (String) -> FuelioParseResult = FuelioCsv::parse,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state

    private val lock = Mutex()
    private var distanceUnit = DistanceUnit.KM

    /** [load] in [viewModelScope], so leaving or rotating the screen does not cancel it. */
    fun startLoad(files: List<ImportFile>): Job = viewModelScope.launch { load(files) }

    /** [confirm] in [viewModelScope], so leaving or rotating the screen does not cancel it. */
    fun startImport(): Job = viewModelScope.launch { confirm() }

    /** Reads, parses and plans [files]. Ignored while an import is being saved or after it finished. */
    suspend fun load(files: List<ImportFile>) = lock.withLock {
        if (_state.value is ImportState.Done || files.isEmpty()) return@withLock
        _state.value = ImportState.Parsing
        distanceUnit = prefs.data.first().distanceUnit
        val items = mutableListOf<ImportPreviewItem>()
        for (file in files) {
            val text = try {
                withContext(io) { file.read() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read ${file.name}", e)
                _state.value = ImportState.Error("Couldn't read ${file.name}")
                return@withLock
            }
            try {
                val parsed = withContext(work) { parse(text) }
                if (parsed.vehicles.isEmpty()) {
                    _state.value = ImportState.Error(
                        if (files.size == 1) NOT_FUELIO else "${file.name} doesn't look like a Fuelio CSV export",
                    )
                    return@withLock
                }
                for (v in parsed.vehicles) items += preview(file.name, v, parsed.warnings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // an unexpected parser or planning failure must not crash the app
                Log.w(TAG, "Could not parse ${file.name}", e)
                _state.value = ImportState.Error("Couldn't read ${file.name} as a Fuelio CSV export")
                return@withLock
            }
        }
        _state.value = ImportState.Preview(items)
    }

    private suspend fun plan(v: ImportedVehicle, warnings: List<String>): Pair<ImportPlan, Vehicle?> {
        val existing = repo.activeVehicleNamed(v.vehicle.name)
        val fillUps = existing?.let { repo.fillUps(it.id).first() } ?: emptyList()
        val costs = existing?.let { repo.costs(it.id).first() } ?: emptyList()
        val categories = repo.categories().first()
        return withContext(work) { ImportMerge.plan(v, fillUps, costs, categories, warnings) } to existing
    }

    private suspend fun preview(fileName: String, v: ImportedVehicle, warnings: List<String>): ImportPreviewItem {
        val (plan, existing) = plan(v, warnings)
        val start = existing?.startOdometerKm?.let { Units.distanceField(it, distanceUnit) } ?: "0"
        return ImportPreviewItem(
            fileName = fileName,
            plan = plan,
            vehicleName = v.vehicle.name,
            existingVehicleId = existing?.id,
            summaryText = summaryText(plan),
            duplicatesText = plan.summary.duplicatesSkipped.takeIf { it > 0 }?.let {
                "${plan.summary.fillUps + plan.summary.costs} new, $it duplicates skipped"
            },
            warnings = plan.summary.warnings,
            startOdometer = start,
            oilChangeText = plan.lastOilChange?.let {
                "Set oil change reminder from last oil change " +
                    "(${Format.distance(it.km, distanceUnit)} ${Format.distanceLabel(distanceUnit)}, ${it.date.format(DAY)})"
            },
            setOilChange = plan.lastOilChange != null,
            parsed = v,
            fileWarnings = warnings,
            loadedStartOdometer = start,
            existingStartOdometerKm = existing?.startOdometerKm,
        )
    }

    private fun summaryText(plan: ImportPlan): String {
        val s = plan.summary
        val counts = "${s.fillUps} fill-ups, ${s.costs} costs"
        val from = s.from ?: return counts
        val to = s.to ?: from
        return "$counts, ${month(from)} – ${month(to)}"
    }

    private fun month(d: LocalDate) = d.format(MONTH)

    fun onStartOdometer(index: Int, text: String) = editItem(index) { it.copy(startOdometer = text) }
    fun onSetOilChange(index: Int, checked: Boolean) = editItem(index) { it.copy(setOilChange = checked && it.oilChangeText != null) }

    private fun editItem(index: Int, change: (ImportPreviewItem) -> ImportPreviewItem) = _state.update { s ->
        if (s !is ImportState.Preview || s.importing || index !in s.items.indices) return@update s
        s.copy(items = s.items.mapIndexed { i, item -> if (i == index) change(item) else item }, invalidIndex = null)
    }

    /**
     * Saves every previewed vehicle. Each file is planned again against the data as it is now, so files for the
     * same vehicle, or entries added since the preview, are not duplicated. Ignored unless a preview is showing.
     */
    suspend fun confirm() {
        val preview = lock.withLock {
            val s = _state.value as? ImportState.Preview ?: return
            if (s.importing) return
            val invalid = s.items.indexOfFirst { it.startOdometer.toOdometer() == null }
            if (invalid >= 0) {
                _state.value = s.copy(invalidIndex = invalid)
                return
            }
            s.copy(importing = true).also { _state.value = it }
        }
        try {
            // Under the data lock, so the daily check or a ride being saved never sees a half-applied import.
            DataWriteLock.withLock { save(preview) }
        } catch (e: CancellationException) {
            _state.value = preview // not saved, or only partly: let the owner try again
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Import failed", e)
            _state.value = ImportState.Error("Import failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private suspend fun save(preview: ImportState.Preview) {
        val before = repo.vehicles().first()
        val p = prefs.data.first()
        val ids = preview.items.map { item ->
            val (plan, _) = plan(item.parsed, item.fileWarnings)
            val startKm = if (item.startOdometer == item.loadedStartOdometer && item.existingStartOdometerKm != null) {
                item.existingStartOdometerKm
            } else {
                Units.toKm(item.startOdometer.toOdometer()!!, distanceUnit)
            }
            repo.applyImport(plan, startKm, plan.lastOilChange.takeIf { item.setOilChange }, LocalDate.now(clock))
        }
        val first = ids.first()
        if (activeVehicle(before, p.selectedVehicleId) == null) prefs.setSelectedVehicleId(first)
        if (trackedVehicle(before, p.trackedVehicleId, p.selectedVehicleId) == null) prefs.setTrackedVehicleId(first)
        _state.value = ImportState.Done(first)
    }

    /** Back to choosing files, after an error. */
    fun reset() {
        if (_state.value is ImportState.Error) _state.value = ImportState.Idle
    }

    companion object {
        private const val TAG = "ImportViewModel"
        const val NOT_FUELIO = "This doesn't look like a Fuelio CSV export"
        private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
        private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                ImportViewModel(c.repository, c.prefs, clock = c.clock)
            }
        }
    }
}
