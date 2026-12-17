package app.fueltracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.VolumeUnit
import app.fueltracker.data.activeVehicle
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.Units
import app.fueltracker.ui.forms.toNumber
import app.fueltracker.ui.forms.toOdometer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class VehicleField { NAME, TANK, START_ODOMETER }

sealed interface VehicleSaveResult {
    data object Saved : VehicleSaveResult
    data class Invalid(val field: VehicleField) : VehicleSaveResult
    data object Ignored : VehicleSaveResult
}

/** The add/edit dialog's fields; tank and starting odometer are in the chosen units. */
data class VehicleForm(
    val id: Long = 0,
    val name: String = "",
    val type: VehicleType = VehicleType.MOTORBIKE,
    val tank: String = "",
    val startOdometer: String = "0",
    val color: Int? = null,
    val distanceLabel: String = "km",
    val volumeLabel: String = "L",
    val saving: Boolean = false,
)

/** Settings › Vehicles: list, add, edit, archive and unarchive (§5.7). */
class VehiclesViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    /** Switches distance tracking off (no active vehicle is left to track). */
    private val turnTrackingOff: suspend () -> Unit,
) : ViewModel() {
    /** Active vehicles first, then archived ones. Null until loaded. */
    val vehicles: StateFlow<List<Vehicle>?> = repo.vehicles()
        .map { list -> list.sortedBy { it.archived } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _form = MutableStateFlow<VehicleForm?>(null)
    /** The vehicle being added or edited, or null when the dialog is closed. */
    val form: StateFlow<VehicleForm?> = _form

    private var editing: Vehicle? = null
    private var loaded: VehicleForm? = null
    private var distanceUnit = DistanceUnit.KM
    private var volumeUnit = VolumeUnit.L
    private val lock = Mutex()

    /** Opens the dialog for vehicle [id], or for a new vehicle when null. */
    suspend fun edit(id: Long?) {
        val p = prefs.data.first()
        distanceUnit = p.distanceUnit
        volumeUnit = p.volumeUnit
        val v = id?.let { repo.vehicles().first().firstOrNull { it.id == id } }
        editing = v
        val labels = VehicleForm(distanceLabel = Format.distanceLabel(distanceUnit), volumeLabel = Units.volumeLabel(volumeUnit))
        val f = if (v == null) labels else labels.copy(
            id = v.id, name = v.name, type = v.type,
            tank = Units.volumeField(v.tankCapacityL, volumeUnit),
            startOdometer = v.startOdometerKm?.let { Units.distanceField(it, distanceUnit) } ?: "0",
            color = v.color,
        )
        loaded = f
        _form.value = f
    }

    fun update(f: (VehicleForm) -> VehicleForm) = _form.update { it?.let(f) }
    fun close() { _form.value = null }

    suspend fun save(): VehicleSaveResult {
        val f = lock.withLock {
            val f = _form.value ?: return VehicleSaveResult.Ignored
            if (f.saving) return VehicleSaveResult.Ignored
            f.copy(saving = true).also { _form.value = it }
        }
        try {
            val name = f.name.trim().ifEmpty { return VehicleSaveResult.Invalid(VehicleField.NAME) }
            val tank = f.tank.toNumber()?.takeIf { it > 0 } ?: return VehicleSaveResult.Invalid(VehicleField.TANK)
            val start = f.startOdometer.toOdometer() ?: return VehicleSaveResult.Invalid(VehicleField.START_ODOMETER)
            val old = editing
            val before = loaded
            val vehicle = Vehicle(
                id = old?.id ?: 0L,
                name = name,
                type = f.type,
                tankCapacityL = if (old != null && f.tank == before?.tank) old.tankCapacityL else Units.toLitres(tank, volumeUnit),
                startOdometerKm = if (old != null && f.startOdometer == before?.startOdometer) old.startOdometerKm
                else Units.toKm(start, distanceUnit),
                archived = old?.archived ?: false,
                color = f.color,
            )
            val id = repo.saveVehicle(vehicle)
            if (old == null) {
                repo.ensureBuiltInReminders(id)
                val p = prefs.data.first()
                val all = repo.vehicles().first()
                if (all.none { !it.archived && it.id == p.selectedVehicleId }) prefs.setSelectedVehicleId(id)
            }
            _form.value = null
            return VehicleSaveResult.Saved
        } finally {
            _form.update { it?.copy(saving = false) }
        }
    }

    /**
     * Archives vehicle [id]. The last active vehicle cannot be archived (returns false). When the archived vehicle
     * was selected or tracked, those move to another active vehicle; with none left, tracking switches off.
     */
    suspend fun archive(id: Long): Boolean = lock.withLock {
        val all = repo.vehicles().first()
        val target = all.firstOrNull { it.id == id && !it.archived } ?: return@withLock false
        if (all.count { !it.archived } <= 1) return@withLock false
        repo.saveVehicle(target.copy(archived = true))
        val remaining = all.map { if (it.id == id) it.copy(archived = true) else it }
        val p = prefs.data.first()
        val next = activeVehicle(remaining, p.selectedVehicleId)
        if (p.selectedVehicleId == id) prefs.setSelectedVehicleId(next?.id)
        if (p.trackedVehicleId == id) prefs.setTrackedVehicleId(next?.id)
        if (next == null) turnTrackingOff()
        true
    }

    suspend fun unarchive(id: Long) = lock.withLock {
        val v = repo.vehicles().first().firstOrNull { it.id == id && it.archived } ?: return@withLock
        repo.saveVehicle(v.copy(archived = false))
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                VehiclesViewModel(c.repository, c.prefs) { c.tracking.setEnabled(false) }
            }
        }
    }
}
