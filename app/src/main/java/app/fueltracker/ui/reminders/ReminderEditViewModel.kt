package app.fueltracker.ui.reminders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.ReminderStatus
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.data.Odometer
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Prefs
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.Units
import app.fueltracker.data.Repository
import app.fueltracker.ui.forms.toFieldText
import app.fueltracker.ui.forms.toNumber
import app.fueltracker.ui.forms.toOdometer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import kotlin.math.roundToLong

/** A new reminder's "due soon" distance, as in [Reminder]'s default. */
private const val DEFAULT_SOON_KM = 300.0

enum class ReminderField { NAME, INTERVAL, LAST_ODOMETER, SOON_KM, SOON_DAYS }

sealed interface ReminderSaveResult {
    data object Saved : ReminderSaveResult
    data class Invalid(val field: ReminderField) : ReminderSaveResult
    data object Ignored : ReminderSaveResult
}

data class ReminderEditState(
    val name: String = "",
    val intervalKm: String = "",
    val intervalMonths: String = "",
    val lastOdometer: String = "",
    val lastDate: LocalDate? = null,
    val soonKm: String = "300",
    val soonDays: String = "14",
    val isEdit: Boolean = false,
    /** Only custom reminders can be deleted; Oil change and Service stay. */
    val canDelete: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val saving: Boolean = false,
    val distanceLabel: String = "km",
)

/** [editId] null means a new custom reminder. Call [load] once before use. */
class ReminderEditViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val clock: Clock,
    private val vehicleId: Long,
    private val editId: Long?,
) : ViewModel() {
    private val _state = MutableStateFlow(ReminderEditState(isEdit = editId != null))
    val state: StateFlow<ReminderEditState> = _state

    private var editing: Reminder? = null
    private var finished = false
    private val loadLock = Mutex()
    private var unit = DistanceUnit.KM
    /** The distance texts as loaded; a field left unchanged keeps its stored km value exactly. */
    private var loadedText: ReminderEditState? = null

    /** Applies stored values on the first call only; later calls (e.g. after rotation) change nothing. */
    suspend fun load() = loadLock.withLock {
        if (_state.value.loaded) return@withLock
        unit = prefs.data.first().distanceUnit
        _state.update {
            it.copy(distanceLabel = Format.distanceLabel(unit), soonKm = Units.distanceField(DEFAULT_SOON_KM, unit))
        }
        val existing = editId?.let { id -> repo.reminders(vehicleId).first().firstOrNull { it.id == id } }
        editing = existing
        if (editId != null && existing == null) {
            _state.update { it.copy(notFound = true, isEdit = false, loaded = true) }
            return@withLock
        }
        _state.update {
            if (existing == null) it.copy(loaded = true)
            else it.copy(
                name = existing.name,
                intervalKm = existing.intervalKm?.let { km -> Units.distanceField(km, unit) }.orEmpty(),
                intervalMonths = existing.intervalMonths?.toString().orEmpty(),
                lastOdometer = existing.lastDoneOdometerKm?.let { km -> Units.distanceField(km, unit) }.orEmpty(),
                lastDate = existing.lastDoneDate,
                soonKm = Units.distanceField(existing.soonKm, unit),
                soonDays = existing.soonDays.toString(),
                canDelete = existing.kind == ReminderKind.CUSTOM,
                loaded = true,
            )
        }
        loadedText = _state.value
    }

    fun onName(v: String) = _state.update { it.copy(name = v) }
    fun onIntervalKm(v: String) = _state.update { it.copy(intervalKm = v) }
    fun onIntervalMonths(v: String) = _state.update { it.copy(intervalMonths = v) }
    fun onLastOdometer(v: String) = _state.update { it.copy(lastOdometer = v) }
    fun onLastDate(v: LocalDate?) = _state.update { it.copy(lastDate = v) }
    fun onSoonKm(v: String) = _state.update { it.copy(soonKm = v) }
    fun onSoonDays(v: String) = _state.update { it.copy(soonDays = v) }

    /** Ignored while loading, while another write runs, and once the reminder is saved, changed or deleted. */
    suspend fun save(): ReminderSaveResult {
        val s = _state.value
        if (!s.loaded || s.notFound || s.saving || finished) return ReminderSaveResult.Ignored
        _state.update { it.copy(saving = true) }
        try {
            return doSave(s)
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private suspend fun doSave(s: ReminderEditState): ReminderSaveResult {
        val name = s.name.trim().ifEmpty { return ReminderSaveResult.Invalid(ReminderField.NAME) }
        val loaded = loadedText
        val old = editing
        fun km(text: String, loadedText: String?, stored: Double?, typed: Double?): Double? =
            if (old != null && text == loadedText) stored else typed?.let { Units.toKm(it, unit) }
        val typedKm = if (s.intervalKm.isBlank()) null else s.intervalKm.toOdometer()?.takeIf { it > 0 }
            ?: return ReminderSaveResult.Invalid(ReminderField.INTERVAL)
        val km = km(s.intervalKm, loaded?.intervalKm, old?.intervalKm, typedKm)
        val months = if (s.intervalMonths.isBlank()) null else s.intervalMonths.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: return ReminderSaveResult.Invalid(ReminderField.INTERVAL)
        if (km == null && months == null) return ReminderSaveResult.Invalid(ReminderField.INTERVAL)
        val typedLast = if (s.lastOdometer.isBlank()) null else s.lastOdometer.toOdometer()
            ?: return ReminderSaveResult.Invalid(ReminderField.LAST_ODOMETER)
        val lastOdo = km(s.lastOdometer, loaded?.lastOdometer, old?.lastDoneOdometerKm, typedLast)
        val typedSoon = s.soonKm.toNumber() ?: return ReminderSaveResult.Invalid(ReminderField.SOON_KM)
        val soonKm = km(s.soonKm, loaded?.soonKm, old?.soonKm, typedSoon)!!
        val soonDays = s.soonDays.trim().toIntOrNull()?.takeIf { it >= 0 } ?: return ReminderSaveResult.Invalid(ReminderField.SOON_DAYS)
        val base = editing ?: Reminder(0, vehicleId, ReminderKind.CUSTOM, name, null, null, null, null)
        val edited = base.copy(
            name = name, intervalKm = km, intervalMonths = months, lastDoneOdometerKm = lastOdo, lastDoneDate = s.lastDate,
            soonKm = soonKm, soonDays = soonDays,
        )
        repo.saveReminder(edited.withFlagsReset(base))
        finished = true
        return ReminderSaveResult.Saved
    }

    /**
     * A changed last-done value starts a new cycle: both flags clear. Other changed values (interval, thresholds)
     * re-evaluate the state: OK clears both flags, SOON keeps "soon" and clears "due", DUE keeps both.
     * A rename alone changes nothing.
     */
    private suspend fun Reminder.withFlagsReset(old: Reminder): Reminder {
        if (editing == null) return this
        if (lastDoneOdometerKm != old.lastDoneOdometerKm || lastDoneDate != old.lastDoneDate) {
            return copy(notifiedSoon = false, notifiedDue = false)
        }
        if (copy(name = old.name) == old) return this
        val estimate = Odometer.estimate(
            repo.fillUps(vehicleId).first(), repo.costs(vehicleId).first(), repo.rides(vehicleId).first(),
            repo.trackingPeriods().first(), clock,
        )
        return when (ReminderStatus.of(this, estimate?.km, LocalDate.now(clock), estimate?.avgDailyKm).state) {
            DueState.OK -> copy(notifiedSoon = false, notifiedDue = false)
            DueState.SOON -> copy(notifiedDue = false)
            DueState.DUE -> this
        }
    }

    /** Last done becomes the current estimated odometer (rounded) and today; alerts and snooze clear. */
    suspend fun markDoneNow() = write { r ->
        val estimate = Odometer.estimate(
            repo.fillUps(vehicleId).first(), repo.costs(vehicleId).first(), repo.rides(vehicleId).first(),
            repo.trackingPeriods().first(), clock,
        )
        r.copy(
            lastDoneOdometerKm = estimate?.km?.roundToLong()?.toDouble() ?: r.lastDoneOdometerKm,
            lastDoneDate = LocalDate.now(clock),
            notifiedSoon = false, notifiedDue = false, snoozedUntil = null,
        )
    }

    /** Silences the reminder for 7 days; it can notify again afterwards. */
    suspend fun snooze() = write { r ->
        r.copy(snoozedUntil = LocalDate.now(clock).plusDays(7), notifiedSoon = false, notifiedDue = false)
    }

    private suspend fun write(change: suspend (Reminder) -> Reminder) {
        val target = editing ?: return
        if (!_state.value.loaded || _state.value.saving || finished) return
        _state.update { it.copy(saving = true) }
        try {
            repo.saveReminder(change(target))
            finished = true
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    suspend fun delete() {
        val target = editing ?: return
        if (target.kind != ReminderKind.CUSTOM || _state.value.saving || finished) return
        _state.update { it.copy(saving = true) }
        try {
            repo.deleteReminder(target.id)
            finished = true
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    companion object {
        fun factory(vehicleId: Long, editId: Long?) = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                ReminderEditViewModel(c.repository, c.prefs, Clock.systemDefaultZone(), vehicleId, editId)
            }
        }
    }
}
