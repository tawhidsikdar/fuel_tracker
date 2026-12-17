package app.fueltracker.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

enum class OnboardingStep { WELCOME, VEHICLE, INTERVALS, TRACKING }

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val name: String = "",
    val type: VehicleType = VehicleType.MOTORBIKE,
    val tankLitres: String = "",
    val odometer: String = "",
    val oilKm: String = "",
    val oilMonths: String = "",
    val serviceKm: String = "3000",
    val serviceMonths: String = "3",
    /** Set once the vehicle is saved, so going back and saving again updates it. */
    val vehicleId: Long? = null,
) {
    val vehicleValid: Boolean
        get() = name.isNotBlank() && tankLitres.toNumber() != null && odometer.toNumber() != null
}

private fun Double.toPlainText(): String = java.math.BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()

private fun String.toNumber(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

class OnboardingViewModel(
    private val repository: Repository,
    private val prefs: Prefs,
    /** Registers transitions and opens a tracking period once tracking is on. */
    private val onTrackingDecided: suspend () -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state

    fun update(f: (OnboardingState) -> OnboardingState) = _state.update(f)
    fun go(step: OnboardingStep) = update { it.copy(step = step) }

    /** Saves the vehicle with its two built-in reminders and makes it selected and tracked. */
    suspend fun saveVehicle(): Long {
        val s = _state.value
        val odometer = s.odometer.toNumber() ?: 0.0
        val existing = s.vehicleId?.let { id -> repository.vehicles().first().firstOrNull { it.id == id } }
        val id = repository.saveVehicle(
            (existing ?: Vehicle(0L, "", s.type, 0.0, null)).copy(
                name = s.name.trim(), type = s.type, tankCapacityL = s.tankLitres.toNumber() ?: 0.0, startOdometerKm = odometer,
            ),
        )
        repository.ensureBuiltInReminders(id)
        prefs.setSelectedVehicleId(id)
        prefs.setTrackedVehicleId(id)
        _state.update { it.copy(vehicleId = id) }
        return id
    }

    /**
     * After a Fuelio import from the welcome screen: the imported vehicle becomes this onboarding's vehicle and the
     * owner carries on at the intervals step, then the tracking step, as after adding a vehicle by hand.
     */
    suspend fun continueAfterImport(vehicleId: Long) {
        val v = repository.vehicles().first().firstOrNull { it.id == vehicleId } ?: return
        repository.ensureBuiltInReminders(v.id)
        val reminders = repository.reminders(v.id).first().associateBy { it.kind }
        val oil = reminders[ReminderKind.OIL_CHANGE]
        val service = reminders[ReminderKind.SERVICE]
        _state.update {
            it.copy(
                vehicleId = v.id, name = v.name, type = v.type,
                tankLitres = v.tankCapacityL.toPlainText(), odometer = (v.startOdometerKm ?: 0.0).toPlainText(),
                oilKm = oil?.intervalKm?.toPlainText() ?: it.oilKm,
                oilMonths = oil?.intervalMonths?.toString() ?: it.oilMonths,
                serviceKm = service?.intervalKm?.toPlainText() ?: it.serviceKm,
                serviceMonths = service?.intervalMonths?.toString() ?: it.serviceMonths,
                step = OnboardingStep.INTERVALS,
            )
        }
    }

    /** Writes the oil change and service intervals; empty fields mean no interval. */
    suspend fun saveIntervals() {
        val s = _state.value
        val id = s.vehicleId ?: return
        val reminders = repository.reminders(id).first().associateBy { it.kind }
        reminders[ReminderKind.OIL_CHANGE]?.let {
            repository.saveReminder(it.copy(intervalKm = s.oilKm.toNumber(), intervalMonths = s.oilMonths.toNumber()?.toInt()))
        }
        reminders[ReminderKind.SERVICE]?.let {
            repository.saveReminder(it.copy(intervalKm = s.serviceKm.toNumber(), intervalMonths = s.serviceMonths.toNumber()?.toInt()))
        }
    }

    /** Tracking is switched on only when location, background location and activity recognition were all granted. */
    suspend fun finish(location: Boolean, background: Boolean, activity: Boolean) {
        prefs.setTrackingEnabled(location && background && activity)
        onTrackingDecided()
        prefs.setOnboardingDone(true)
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                OnboardingViewModel(c.repository, c.prefs) { c.tracking.reconcile() }
            }
        }
    }
}
