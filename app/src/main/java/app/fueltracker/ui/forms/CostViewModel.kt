package app.fueltracker.ui.forms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.time.LocalDate

enum class CostField { AMOUNT, ODOMETER, REPEAT, CATEGORY }

sealed interface CostSaveResult {
    /** [markReminderDone] is set when the category is linked to a reminder: the UI then asks to mark it done. */
    data class Saved(val markReminderDone: ReminderKind?) : CostSaveResult
    data class Invalid(val field: CostField) : CostSaveResult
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
)

/** [editId] null means a new cost. Call [load] once before use. */
class CostViewModel(
    private val repo: Repository,
    @Suppress("unused") private val prefs: Prefs,
    private val vehicleId: Long,
    private val editId: Long?,
) : ViewModel() {
    private val _state = MutableStateFlow(CostFormState(isEdit = editId != null))
    val state: StateFlow<CostFormState> = _state

    private var editing: Cost? = null
    private var lastSaved: Cost? = null

    suspend fun load() {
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
        if (existing != null) {
            _state.update {
                it.copy(
                    title = existing.title.orEmpty(),
                    amount = existing.amount.toFieldText(),
                    date = existing.date,
                    odometer = existing.odometerKm?.toFieldText().orEmpty(),
                    repeatMonths = existing.repeatEveryMonths?.toString().orEmpty(),
                    note = existing.note.orEmpty(),
                )
            }
        }
    }

    fun onTitle(v: String) = _state.update { it.copy(title = v) }
    fun onAmount(v: String) = _state.update { it.copy(amount = v) }
    fun onDate(v: LocalDate) = _state.update { it.copy(date = v) }
    fun onOdometer(v: String) = _state.update { it.copy(odometer = v) }
    fun onCategory(id: Long) = _state.update { it.copy(categoryId = id) }
    fun onRepeatMonths(v: String) = _state.update { it.copy(repeatMonths = v) }
    fun onNote(v: String) = _state.update { it.copy(note = v) }

    suspend fun save(): CostSaveResult {
        val s = _state.value
        val amount = s.amount.toNumber()?.takeIf { it > 0 } ?: return CostSaveResult.Invalid(CostField.AMOUNT)
        val category = s.categories.firstOrNull { it.id == s.categoryId } ?: return CostSaveResult.Invalid(CostField.CATEGORY)
        val odometer = if (s.odometer.isBlank()) null else s.odometer.toNumber() ?: return CostSaveResult.Invalid(CostField.ODOMETER)
        val repeat = if (s.repeatMonths.isBlank()) null else s.repeatMonths.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: return CostSaveResult.Invalid(CostField.REPEAT)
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
        )
        val id = repo.saveCost(cost)
        lastSaved = cost.copy(id = id)
        return CostSaveResult.Saved(category.reminderKind)
    }

    /**
     * Marks the vehicle's reminder of [kind] as done by the cost just saved: its odometer (or, without one,
     * the highest fill-up odometer) and date become the last-done values, and the sent-alert flags clear.
     */
    suspend fun markReminderDone(kind: ReminderKind) {
        val cost = lastSaved ?: return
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
        editing?.let { repo.deleteCost(it.id) }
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
