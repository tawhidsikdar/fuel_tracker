package app.fueltracker.ui.forms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.calc.FillUpMath
import app.fueltracker.core.model.FillUp
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.VolumeUnit
import app.fueltracker.ui.common.Units
import app.fueltracker.ui.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import app.fueltracker.notify.Notifier
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class FillUpField { ODOMETER, LITRES, PRICE, TOTAL }

sealed interface FillUpSaveResult {
    data object Saved : FillUpSaveResult
    data class NeedsConfirm(val message: String) : FillUpSaveResult
    data class Invalid(val field: FillUpField) : FillUpSaveResult
    data object Ignored : FillUpSaveResult
}

data class FillUpFormState(
    val odometer: String = "",
    val odometerHint: String = "",
    val litres: String = "",
    val price: String = "",
    val total: String = "",
    val date: LocalDate = LocalDate.now(),
    /** Time of day (§5.2: date and time, default now); shown to the minute. */
    val time: LocalTime = LocalTime.now().withSecond(0).withNano(0),
    val full: Boolean = true,
    val missedPrevious: Boolean = false,
    val station: String = "",
    val note: String = "",
    val knownStations: List<String> = emptyList(),
    val isEdit: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val saving: Boolean = false,
    /** Litres/price/total in the order the user edited them, oldest first. */
    val editOrder: List<FillUpField> = emptyList(),
    val distanceLabel: String = "km",
    val volumeLabel: String = "L",
) {
    val stationSuggestions: List<String>
        get() = knownStations.filter { it.contains(station.trim(), ignoreCase = true) && !it.equals(station.trim(), ignoreCase = true) }
}

/** [editId] null means a new fill-up. Call [load] once before use. */
class FillUpViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val vehicleId: Long,
    private val editId: Long?,
    clock: Clock = Clock.systemDefaultZone(),
    /** Removes a refuel notification made stale by a new latest fill-up (null: nothing to cancel, e.g. tests). */
    private val notifier: Notifier? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(
        LocalDateTime.now(clock).let { now ->
            FillUpFormState(isEdit = editId != null, date = now.toLocalDate(), time = now.toLocalTime().withSecond(0).withNano(0))
        },
    )
    val state: StateFlow<FillUpFormState> = _state

    private var editing: FillUp? = null
    /** The field texts as loaded; a field left as it was keeps its stored metric value exactly. */
    private var loadedText: FillUpFormState? = null
    private var distanceUnit = DistanceUnit.KM
    private var volumeUnit = VolumeUnit.L
    private var finished = false
    private val loadLock = Mutex()

    /** Applies stored values on the first call only; later calls (e.g. after rotation) change nothing. */
    suspend fun load() = loadLock.withLock {
        if (_state.value.loaded) return@withLock
        val p = prefs.data.first()
        distanceUnit = p.distanceUnit
        volumeUnit = p.volumeUnit
        val unit = Format.distanceLabel(distanceUnit)
        val all = repo.fillUps(vehicleId).first()
        val existing = editId?.let { id -> all.firstOrNull { it.id == id } }
        editing = existing
        val others = all.filter { it.id != existing?.id }
        val last = others.maxOfOrNull { it.odometerKm }
        _state.update {
            it.copy(
                odometerHint = last?.let { km -> "Last: ${Format.distance(km, distanceUnit)} $unit" } ?: "",
                distanceLabel = unit,
                volumeLabel = Units.volumeLabel(volumeUnit),
                knownStations = others.mapNotNull { f -> f.station?.trim()?.takeIf { s -> s.isNotEmpty() } }.distinct().sorted(),
            )
        }
        if (editId != null && existing == null) _state.update { it.copy(notFound = true, isEdit = false) }
        if (existing != null) {
            _state.update {
                it.copy(
                    odometer = Units.distanceField(existing.odometerKm, distanceUnit),
                    litres = Units.volumeField(existing.litres, volumeUnit),
                    price = Units.priceField(existing.pricePerLitre, volumeUnit),
                    total = existing.totalCost.toFieldText(),
                    date = existing.time.toLocalDate(),
                    time = existing.time.toLocalTime(),
                    full = existing.isFull,
                    missedPrevious = existing.missedPrevious,
                    station = existing.station.orEmpty(),
                    note = existing.note.orEmpty(),
                )
            }
        }
        _state.update { it.copy(loaded = true) }
        loadedText = _state.value
    }

    fun onOdometer(v: String) = _state.update { it.copy(odometer = v) }
    fun onLitres(v: String) = editAmount(FillUpField.LITRES, v)
    fun onPrice(v: String) = editAmount(FillUpField.PRICE, v)
    fun onTotal(v: String) = editAmount(FillUpField.TOTAL, v)
    fun onDate(v: LocalDate) = _state.update { it.copy(date = v) }
    fun onTime(v: LocalTime) = _state.update { it.copy(time = v) }
    fun onFull(v: Boolean) = _state.update { it.copy(full = v) }
    fun onMissedPrevious(v: Boolean) = _state.update { it.copy(missedPrevious = v) }
    fun onStation(v: String) = _state.update { it.copy(station = v) }
    fun onNote(v: String) = _state.update { it.copy(note = v) }

    private fun editAmount(field: FillUpField, text: String) = _state.update { s ->
        val order = s.editOrder.filter { it != field } + field
        var next = s.withField(field, text).copy(editOrder = order)
        if (text.isBlank()) return@update next // clearing a field must not refill it
        if (text.toNumber() == null) return@update next // half-typed ("." or "-"): leave it alone
        val values = mapOf(
            FillUpField.LITRES to next.litres.toNumber(),
            FillUpField.PRICE to next.price.toNumber(),
            FillUpField.TOTAL to next.total.toNumber(),
        )
        val missing = values.filterValues { it == null }.keys
        val target = when {
            missing.size == 1 -> missing.first()
            missing.isEmpty() -> values.keys.filter { it != field }.minBy { order.indexOf(it) } // -1 (never edited) sorts first
            else -> return@update next
        }
        // Hide the target so complete() derives it from the other two.
        val c = FillUpMath.complete(
            litres = values[FillUpField.LITRES].takeIf { target != FillUpField.LITRES },
            pricePerLitre = values[FillUpField.PRICE].takeIf { target != FillUpField.PRICE },
            total = values[FillUpField.TOTAL].takeIf { target != FillUpField.TOTAL },
        ) ?: return@update next
        next = when (target) {
            FillUpField.LITRES -> next.copy(litres = c.litres.toFieldText())
            FillUpField.PRICE -> next.copy(price = c.pricePerLitre.toFieldText())
            else -> next.copy(total = c.total.toFieldText())
        }
        next
    }

    private fun FillUpFormState.withField(field: FillUpField, text: String) = when (field) {
        FillUpField.LITRES -> copy(litres = text)
        FillUpField.PRICE -> copy(price = text)
        else -> copy(total = text)
    }

    /** Ignored while loading, while another save or delete runs, and once the record is saved or deleted. */
    suspend fun save(confirmed: Boolean = false): FillUpSaveResult {
        val s = _state.value
        if (!s.loaded || s.notFound || s.saving || finished) return FillUpSaveResult.Ignored
        _state.update { it.copy(saving = true) }
        try {
            return doSave(s, confirmed)
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private suspend fun doSave(s: FillUpFormState, confirmed: Boolean): FillUpSaveResult {
        val typedOdometer = s.odometer.toOdometer() ?: return FillUpSaveResult.Invalid(FillUpField.ODOMETER)
        val amounts = FillUpMath.complete(s.litres.toNumber(), s.price.toNumber(), s.total.toNumber())
            ?: return FillUpSaveResult.Invalid(FillUpField.LITRES)
        val old = editing
        val loaded = loadedText
        val odometer = if (old != null && s.odometer == loaded?.odometer) old.odometerKm else Units.toKm(typedOdometer, distanceUnit)
        val amountsUnchanged = old != null && loaded != null &&
            s.litres == loaded.litres && s.price == loaded.price && s.total == loaded.total
        val litres = if (amountsUnchanged) old!!.litres else Units.toLitres(amounts.litres, volumeUnit)
        val pricePerLitre = if (amountsUnchanged) old!!.pricePerLitre else Units.toPricePerLitre(amounts.pricePerLitre, volumeUnit)
        val total = if (amountsUnchanged) old!!.totalCost else amounts.total
        if (!confirmed) {
            val highest = repo.fillUps(vehicleId).first().filter { it.id != editing?.id }.maxOfOrNull { it.odometerKm }
            if (highest != null && odometer <= highest) {
                val shown = "${Format.distance(highest, distanceUnit)} ${Format.distanceLabel(distanceUnit)}"
                return FillUpSaveResult.NeedsConfirm("Odometer is lower than your last entry ($shown). Save anyway?")
            }
        }
        // An edit whose time was left alone keeps its stored seconds; the picker itself works to the minute.
        val time = LocalDateTime.of(s.date, s.time)
        val saved = repo.saveFillUp(
            FillUp(
                id = editing?.id ?: 0L,
                vehicleId = vehicleId,
                time = time,
                odometerKm = odometer,
                litres = litres,
                pricePerLitre = pricePerLitre,
                totalCost = total,
                isFull = s.full,
                missedPrevious = s.missedPrevious,
                station = s.station.trim().ifEmpty { null },
                note = s.note.trim().ifEmpty { null },
            ),
        )
        finished = true
        // The refuel alert belongs to the latest fill-up; once this one is the latest, its notification is stale.
        val latest = repo.fillUps(vehicleId).first().maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time })
        if (latest?.id == saved) notifier?.cancelRefuel()
        return FillUpSaveResult.Saved
    }

    suspend fun delete() {
        val s = _state.value
        val target = editing ?: return
        if (s.saving || finished) return
        _state.update { it.copy(saving = true) }
        try {
            repo.deleteFillUp(target.id)
            finished = true
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    companion object {
        fun factory(vehicleId: Long, editId: Long?) = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                FillUpViewModel(c.repository, c.prefs, vehicleId, editId, c.clock, c.notifier)
            }
        }
    }
}
