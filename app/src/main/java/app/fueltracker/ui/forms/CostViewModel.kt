package app.fueltracker.ui.forms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Prefs
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.Units
import app.fueltracker.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

enum class CostField { AMOUNT, ODOMETER, REPEAT, CATEGORY }

sealed interface CostSaveResult {
    /** [markReminderDone] is set when the category is linked to a reminder: the UI then asks to mark it done. */
    data class Saved(val markReminderDone: ReminderKind?) : CostSaveResult
    data class Invalid(val field: CostField) : CostSaveResult
    /** The odometer is below the vehicle's highest reading; save again with confirmed = true to keep it. */
    data class NeedsConfirm(val message: String) : CostSaveResult
    data object Ignored : CostSaveResult
}

data class CostFormState(
    val title: String = "",
    val amount: String = "",
    val date: LocalDate = LocalDate.now(),
    val odometer: String = "",
    val categoryId: Long? = null,
    val repeatMonths: String = "",
    val note: String = "",
    val categories: List<CostCategory> = emptyList(),
    /** Names of the vehicle's reminders by kind, for the "Mark <reminder> as done?" prompt. */
    val reminderNames: Map<ReminderKind, String> = emptyMap(),
    val isEdit: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val saving: Boolean = false,
    val distanceLabel: String = "km",
)

/** [editId] null means a new cost. Call [load] once before use. */
class CostViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val vehicleId: Long,
    private val editId: Long?,
) : ViewModel() {
    private val _state = MutableStateFlow(CostFormState(isEdit = editId != null))
    val state: StateFlow<CostFormState> = _state

    private var editing: Cost? = null
    private var lastSaved: Cost? = null
    private var finished = false
    private val loadLock = Mutex()
    private var distanceUnit = DistanceUnit.KM
    /** The odometer text as loaded; left unchanged, the stored km value is kept exactly. */
    private var loadedOdometer: String? = null

    /** Applies stored values on the first call only; later calls (e.g. after rotation) change nothing. */
    suspend fun load() = loadLock.withLock {
        if (_state.value.loaded) return@withLock
        distanceUnit = prefs.data.first().distanceUnit
        _state.update { it.copy(distanceLabel = Format.distanceLabel(distanceUnit)) }
        val categories = repo.categories().first()
        val existing = editId?.let { id -> repo.costs(vehicleId).first().firstOrNull { it.id == id } }
        editing = existing
        val visible = categories.filter { !it.hidden || it.id == existing?.categoryId }
        val names = repo.reminders(vehicleId).first().groupBy { it.kind }.mapValues { (_, l) -> l.first().name }
        _state.update {
            it.copy(
                categories = visible,
                reminderNames = names,
                categoryId = existing?.categoryId ?: visible.firstOrNull()?.id,
            )
        }
        if (editId != null && existing == null) _state.update { it.copy(notFound = true, isEdit = false) }
        if (existing != null) {
            _state.update {
                it.copy(
                    title = existing.title.orEmpty(),
                    amount = existing.amount.toFieldText(),
                    date = existing.date,
                    odometer = existing.odometerKm?.let { km -> Units.distanceField(km, distanceUnit) }.orEmpty(),
                    repeatMonths = existing.repeatEveryMonths?.toString().orEmpty(),
                    note = existing.note.orEmpty(),
                )
            }
        }
        _state.update { it.copy(loaded = true) }
        loadedOdometer = _state.value.odometer
    }

    fun onTitle(v: String) = _state.update { it.copy(title = v) }
    fun onAmount(v: String) = _state.update { it.copy(amount = v) }
    fun onDate(v: LocalDate) = _state.update { it.copy(date = v) }
    fun onOdometer(v: String) = _state.update { it.copy(odometer = v) }
    fun onCategory(id: Long) = _state.update { it.copy(categoryId = id) }
    fun onRepeatMonths(v: String) = _state.update { it.copy(repeatMonths = v) }
    fun onNote(v: String) = _state.update { it.copy(note = v) }

    /** Ignored while loading, while another save or delete runs, and once the record is saved or deleted. */
    suspend fun save(confirmed: Boolean = false): CostSaveResult {
        val s = _state.value
        if (!s.loaded || s.notFound || s.saving || finished) return CostSaveResult.Ignored
        _state.update { it.copy(saving = true) }
        try {
            return doSave(s, confirmed)
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private suspend fun doSave(s: CostFormState, confirmed: Boolean): CostSaveResult {
        val amount = s.amount.toNumber()?.takeIf { it > 0 } ?: return CostSaveResult.Invalid(CostField.AMOUNT)
        val category = s.categories.firstOrNull { it.id == s.categoryId } ?: return CostSaveResult.Invalid(CostField.CATEGORY)
        val typed = if (s.odometer.isBlank()) null else s.odometer.toOdometer() ?: return CostSaveResult.Invalid(CostField.ODOMETER)
        val old = editing
        val odometer = if (old != null && s.odometer == loadedOdometer) old.odometerKm else typed?.let { Units.toKm(it, distanceUnit) }
        val repeat = if (s.repeatMonths.isBlank()) null else s.repeatMonths.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: return CostSaveResult.Invalid(CostField.REPEAT)
        // Like the fill-up form: a typed odometer below the highest one logged is probably a typo. The same value
        // is fine (a cost logged with a fill-up), and an edit that leaves the odometer alone is not asked again.
        if (!confirmed && odometer != null && !(old != null && s.odometer == loadedOdometer)) {
            val highest = (
                repo.fillUps(vehicleId).first().map { it.odometerKm } +
                    repo.costs(vehicleId).first().filter { it.id != old?.id }.mapNotNull { it.odometerKm }
                ).maxOrNull()
            if (highest != null && odometer < highest) {
                val shown = "${Format.distance(highest, distanceUnit)} ${Format.distanceLabel(distanceUnit)}"
                return CostSaveResult.NeedsConfirm("Odometer is lower than your last entry ($shown). Save anyway?")
            }
        }
        val cost = Cost(
            id = editing?.id ?: 0L,
            vehicleId = vehicleId,
            date = s.date,
            categoryId = category.id,
            title = s.title.trim().ifEmpty { null },
            amount = amount,
            odometerKm = odometer,
            note = s.note.trim().ifEmpty { null },
            repeatEveryMonths = repeat,
            repeatOriginId = editing?.repeatOriginId,
            // The series' "generated through" date stays: editing the origin's date never restarts the series.
            repeatGeneratedThrough = editing?.repeatGeneratedThrough,
        )
        val id = repo.saveCost(cost)
        lastSaved = cost.copy(id = id)
        finished = true
        return CostSaveResult.Saved(category.reminderKind)
    }

    /**
     * Marks the vehicle's reminder of [kind] as done by the cost just saved: its odometer (or, without one,
     * the highest fill-up odometer) and date become the last-done values, and the sent-alert flags clear.
     */
    suspend fun markReminderDone(kind: ReminderKind) {
        val cost = lastSaved ?: return
        if (_state.value.saving) return
        _state.update { it.copy(saving = true) }
        try {
            applyMarkDone(cost, kind)
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private suspend fun applyMarkDone(cost: Cost, kind: ReminderKind) {
        val reminder = repo.reminders(vehicleId).first().firstOrNull { it.kind == kind } ?: return
        val odometer = cost.odometerKm ?: repo.fillUps(vehicleId).first().maxOfOrNull { it.odometerKm }
        repo.saveReminder(
            reminder.copy(
                lastDoneOdometerKm = odometer ?: reminder.lastDoneOdometerKm,
                lastDoneDate = cost.date,
                notifiedSoon = false,
                notifiedDue = false,
            ),
        )
    }

    suspend fun delete() {
        val target = editing ?: return
        if (_state.value.saving || finished) return
        _state.update { it.copy(saving = true) }
        try {
            repo.deleteCost(target.id)
            finished = true
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    companion object {
        fun factory(vehicleId: Long, editId: Long?) = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                CostViewModel(c.repository, c.prefs, vehicleId, editId)
            }
        }
    }
}
