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
        val id = repository.saveVehicle(
            Vehicle(s.vehicleId ?: 0L, s.name.trim(), s.type, s.tankLitres.toNumber() ?: 0.0, odometer),
        )
        repository.ensureBuiltInReminders(id)
        prefs.setSelectedVehicleId(id)
        prefs.setTrackedVehicleId(id)
        _state.update { it.copy(vehicleId = id) }
        return id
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
