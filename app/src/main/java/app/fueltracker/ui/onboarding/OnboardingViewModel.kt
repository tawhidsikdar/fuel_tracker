package app.fueltracker.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.DataWriteLock
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.LocalDate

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
    /**
     * When the oil was last changed and the vehicle last serviced. Prefilled once the vehicle exists (see
     * [OnboardingViewModel.saveVehicle], [OnboardingViewModel.continueAfterImport]); null dates mean not yet.
     */
    val oilLastKm: String = "",
    val oilLastDate: LocalDate? = null,
    val serviceLastKm: String = "",
    val serviceLastDate: LocalDate? = null,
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
    private val clock: Clock = Clock.systemDefaultZone(),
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
        val oil = lastDone(id, ReminderKind.OIL_CHANGE)
        val service = lastDone(id, ReminderKind.SERVICE)
        _state.update { it.copy(vehicleId = id).prefilled(oil, service) }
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
        val oilDone = lastDone(v.id, ReminderKind.OIL_CHANGE)
        val serviceDone = lastDone(v.id, ReminderKind.SERVICE)
        _state.update {
            it.copy(
                vehicleId = v.id, name = v.name, type = v.type,
                tankLitres = v.tankCapacityL.toPlainText(), odometer = (v.startOdometerKm ?: 0.0).toPlainText(),
                oilKm = oil?.intervalKm?.toPlainText() ?: it.oilKm,
                oilMonths = oil?.intervalMonths?.toString() ?: it.oilMonths,
                serviceKm = service?.intervalKm?.toPlainText() ?: it.serviceKm,
                serviceMonths = service?.intervalMonths?.toString() ?: it.serviceMonths,
                step = OnboardingStep.INTERVALS,
            ).prefilled(oilDone, serviceDone)
        }
    }

    /**
     * Writes the oil change and service intervals (empty fields mean no interval) and their last-done values
     * (an empty km means no odometer). A changed last-done value starts a new cycle, so that reminder's sent-alert
     * flags clear, as in the reminder editor; an unchanged one leaves them alone.
     */
    suspend fun saveIntervals() {
        val s = _state.value
        val id = s.vehicleId ?: return
        DataWriteLock.withLock {
            val reminders = repository.reminders(id).first().associateBy { it.kind }
            reminders[ReminderKind.OIL_CHANGE]?.let {
                repository.saveReminder(
                    it.copy(intervalKm = s.oilKm.toNumber(), intervalMonths = s.oilMonths.toNumber()?.toInt())
                        .withLastDone(s.oilLastKm.toNumber(), s.oilLastDate),
                )
            }
            reminders[ReminderKind.SERVICE]?.let {
                repository.saveReminder(
                    it.copy(intervalKm = s.serviceKm.toNumber(), intervalMonths = s.serviceMonths.toNumber()?.toInt())
                        .withLastDone(s.serviceLastKm.toNumber(), s.serviceLastDate),
                )
            }
        }
    }

    private fun Reminder.withLastDone(km: Double?, date: LocalDate?): Reminder = when {
        date == null -> this
        km == lastDoneOdometerKm && date == lastDoneDate -> this
        else -> copy(lastDoneOdometerKm = km, lastDoneDate = date, notifiedSoon = false, notifiedDue = false)
    }

    private data class LastDone(val km: Double?, val date: LocalDate)

    /** Fills the last-done fields the owner has not been offered yet; values already shown (and maybe edited) stay. */
    private fun OnboardingState.prefilled(oil: LastDone, service: LastDone): OnboardingState = copy(
        oilLastKm = if (oilLastDate == null) oil.km?.toPlainText().orEmpty() else oilLastKm,
        oilLastDate = oilLastDate ?: oil.date,
        serviceLastKm = if (serviceLastDate == null) service.km?.toPlainText().orEmpty() else serviceLastKm,
        serviceLastDate = serviceLastDate ?: service.date,
    )

    /**
     * The best known last time [kind] was done on [vehicleId]: the later of the reminder's own last-done value
     * (an import writes the detected oil change there) and the latest cost in a category tied to [kind] (a cost
     * without an odometer takes the highest reading on or before its date). With neither, the latest odometer
     * reading and today.
     */
    private suspend fun lastDone(vehicleId: Long, kind: ReminderKind): LastDone {
        val reminder = repository.reminders(vehicleId).first().filter { it.kind == kind }.minByOrNull { it.id }
        val fromReminder = reminder?.lastDoneDate?.let { LastDone(reminder.lastDoneOdometerKm, it) }
        val categories = repository.categories().first().filter { it.reminderKind == kind }.map { it.id }.toSet()
        val costs = repository.costs(vehicleId).first()
        val fillUps = repository.fillUps(vehicleId).first()
        fun highestReading(onOrBefore: LocalDate?): Double? {
            val readings = fillUps.filter { onOrBefore == null || !it.time.toLocalDate().isAfter(onOrBefore) }.map { it.odometerKm } +
                costs.filter { onOrBefore == null || !it.date.isAfter(onOrBefore) }.mapNotNull { it.odometerKm }
            return readings.maxOrNull()
        }
        val fromCost = costs.filter { it.categoryId in categories }
            .maxWithOrNull(compareBy({ it.date }, { it.odometerKm ?: -1.0 }, { it.id }))
            ?.let { LastDone(it.odometerKm ?: highestReading(it.date), it.date) }
        val known = listOfNotNull(fromReminder, fromCost).maxByOrNull { it.date }
        if (known != null) return known
        val start = repository.vehicles().first().firstOrNull { it.id == vehicleId }?.startOdometerKm
        return LastDone(listOfNotNull(highestReading(null), start).maxOrNull(), LocalDate.now(clock))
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
                OnboardingViewModel(c.repository, c.prefs, onTrackingDecided = { c.tracking.reconcile() }, clock = c.clock)
            }
        }
    }
}
