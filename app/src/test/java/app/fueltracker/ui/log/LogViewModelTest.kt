package app.fueltracker.ui.log

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LogViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
    }

    @After
    fun tearDown() {
        vms.clear() // before closing the database: cancels the view models' flows
        db.close()
        Dispatchers.resetMain()
    }

    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    private suspend fun fill(vid: Long, day: LocalDate, odo: Double, litres: Double, total: Double, full: Boolean = true, hour: Int = 10) =
        repo.saveFillUp(
            FillUp(0, vid, LocalDateTime.of(day, LocalTime.of(hour, 0)), odo, litres, total / litres, total, full, false, null, null),
        )

    private suspend fun cost(vid: Long, day: LocalDate, cat: Long, amount: Double, title: String? = null) =
        repo.saveCost(Cost(0, vid, day, cat, title, amount, null, null, null, null))

    private class Data(val vid: Long, val repair: Long, val parking: Long)

    /**
     * Nov: fill 14th (17000 full), fill 22nd (17213 full). Dec: fill 1st (17426 full), repair 5th 250,
     * fill 10th (17880 partial, 600), parking 10th 40.
     */
    private suspend fun load(): Data {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
        val repair = repo.saveCategory(CostCategory(0, "Repair"))
        val parking = repo.saveCategory(CostCategory(0, "Parking"))
        repo.saveCategory(CostCategory(0, "Unused"))
        fill(vid, d(11, 14), 17000.0, 5.0, 500.0)
        fill(vid, d(11, 22), 17213.0, 5.0, 500.0)
        fill(vid, d(12, 1), 17426.0, 5.0, 500.0)
        cost(vid, d(12, 5), repair, 250.0, "Chain")
        fill(vid, d(12, 10), 17880.0, 4.0, 600.0, full = false)
        cost(vid, d(12, 10), parking, 40.0)
        prefs.setSelectedVehicleId(vid)
        return Data(vid, repair, parking)
    }

    /** Waits for a loaded (non-null) list that satisfies [p]. */
    private suspend fun StateFlow<List<LogRow>?>.await(p: (List<LogRow>) -> Boolean = { true }): List<LogRow> =
        withTimeout(10_000) { first { it != null && p(it) }!! }

    private suspend fun LogViewModel.all() = rows.await { it.isNotEmpty() }

    @Test
    fun rowsAreNewestFirstGroupedByMonthWithTotals(): Unit = runBlocking {
        load()
        val rows = vms.own(LogViewModel(repo, prefs)).all()
        val shape = rows.map {
            when (it) {
                is LogRow.MonthHeader -> "H${it.yearMonth}:${it.total}"
                is LogRow.FillUpRow -> "F${it.fillUp.odometerKm.toInt()}"
                is LogRow.CostRow -> "C${it.cost.amount.toInt()}"
            }
        }
        // Dec 10: the fill-up has a time, the cost has none, so the fill-up is newer.
        assertThat(shape).containsExactly(
            "H2026-12:1390.0", "F17880", "C40", "C250", "F17426",
            "H2026-11:1000.0", "F17213", "F17000",
        ).inOrder()
        assertThat((rows[0] as LogRow.MonthHeader).yearMonth).isEqualTo(YearMonth.of(2026, 12))
    }

    @Test
    fun sameDayEntriesOrderByTimeThenIdDescending(): Unit = runBlocking {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
        prefs.setSelectedVehicleId(vid)
        val early = fill(vid, d(12, 1), 100.0, 5.0, 50.0, hour = 8)
        val lateA = fill(vid, d(12, 1), 200.0, 5.0, 50.0, hour = 18)
        val lateB = fill(vid, d(12, 1), 300.0, 5.0, 50.0, hour = 18)
        val ids = vms.own(LogViewModel(repo, prefs)).all().filterIsInstance<LogRow.FillUpRow>().map { it.fillUp.id }
        assertThat(ids).containsExactly(lateB, lateA, early).inOrder()
    }

    @Test
    fun kmPerLitreOnlyOnClosingFillUpsAndIgnoresTheFilter(): Unit = runBlocking {
        val data = load()
        val vm = vms.own(LogViewModel(repo, prefs))
        val byOdo = vm.all().filterIsInstance<LogRow.FillUpRow>().associate { it.fillUp.odometerKm.toInt() to it.kmPerLitre }
        assertThat(byOdo[17000]).isNull()
        assertThat(byOdo[17213]).isWithin(1e-9).of(42.6)
        assertThat(byOdo[17426]).isWithin(1e-9).of(42.6)
        assertThat(byOdo[17880]).isNull() // partial, closes nothing

        vm.setFilter(LogFilter.Fuel)
        val fuel = vm.rows.await { it.isNotEmpty() && it.none { r -> r is LogRow.CostRow } }.filterIsInstance<LogRow.FillUpRow>()
        assertThat(fuel.associate { it.fillUp.odometerKm.toInt() to it.kmPerLitre }).isEqualTo(byOdo)
        vm.setFilter(LogFilter.Category(data.repair))
        assertThat(vm.rows.await { it.isNotEmpty() && it.none { r -> r is LogRow.FillUpRow } }.filterIsInstance<LogRow.FillUpRow>()).isEmpty()
    }

    @Test
    fun filtersSelectRowsAndRecomputeMonthTotals(): Unit = runBlocking {
        val data = load()
        val vm = vms.own(LogViewModel(repo, prefs))

        vm.setFilter(LogFilter.Fuel)
        val fuel = vm.rows.await { it.isNotEmpty() && it.none { r -> r is LogRow.CostRow } }
        assertThat(fuel.none { it is LogRow.CostRow }).isTrue()
        assertThat(fuel.filterIsInstance<LogRow.MonthHeader>().map { it.total }).containsExactly(1100.0, 1000.0).inOrder()

        vm.setFilter(LogFilter.Category(data.repair))
        val repair = vm.rows.await { it.isNotEmpty() && it.none { r -> r is LogRow.FillUpRow } }
        assertThat(repair.map { it::class }).containsExactly(LogRow.MonthHeader::class, LogRow.CostRow::class).inOrder()
        assertThat((repair[0] as LogRow.MonthHeader).total).isEqualTo(250.0)
        assertThat((repair[1] as LogRow.CostRow).categoryName).isEqualTo("Repair")
        assertThat((repair[1] as LogRow.CostRow).cost.title).isEqualTo("Chain")

        // November has no repair costs, so it gets no header.
        assertThat(repair.filterIsInstance<LogRow.MonthHeader>().map { it.yearMonth }).containsExactly(YearMonth.of(2026, 12))
    }

    @Test
    fun chipsListOnlyCategoriesWithCostsForThisVehicle(): Unit = runBlocking {
        val data = load()
        val vm = vms.own(LogViewModel(repo, prefs))
        val cats = withTimeout(10_000) { vm.costCategories.first { it.isNotEmpty() } }
        assertThat(cats.map { it.id }).containsExactly(data.repair, data.parking)
    }

    @Test
    fun deleteThenUndoRestoresTheIdenticalRow(): Unit = runBlocking {
        load()
        val vm = vms.own(LogViewModel(repo, prefs))
        val before = vm.all()
        val closing = before.filterIsInstance<LogRow.FillUpRow>().first { it.fillUp.odometerKm == 17213.0 }
        val cost = before.filterIsInstance<LogRow.CostRow>().first { it.cost.amount == 250.0 }

        vm.delete(closing)
        val afterFill = vm.rows.await { rows -> rows.none { it == closing } }
        assertThat(afterFill.filterIsInstance<LogRow.FillUpRow>().map { it.fillUp.id }).doesNotContain(closing.fillUp.id)
        assertThat(vm.canUndo.value).isTrue()
        vm.undoDelete()
        assertThat(vm.rows.await { it.contains(closing) }).isEqualTo(before)
        assertThat(vm.canUndo.value).isFalse()

        vm.delete(cost)
        vm.rows.await { rows -> rows.none { it == cost } }
        vm.undoDelete()
        assertThat(vm.rows.await { it.contains(cost) }).isEqualTo(before)
    }

    @Test
    fun aSecondDeleteReplacesThePendingUndo(): Unit = runBlocking {
        load()
        val vm = vms.own(LogViewModel(repo, prefs))
        val before = vm.all()
        val first = before.filterIsInstance<LogRow.FillUpRow>().first { it.fillUp.odometerKm == 17000.0 }
        val second = before.filterIsInstance<LogRow.CostRow>().first { it.cost.amount == 40.0 }
        vm.delete(first)
        vm.delete(second)
        vm.undoDelete()
        vm.rows.await { it.contains(second) && !it.contains(first) }
        vm.undoDelete() // nothing pending any more: a no-op
        assertThat(vm.canUndo.value).isFalse()
    }

    @Test
    fun noEntriesGivesNoRows(): Unit = runBlocking {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
        prefs.setSelectedVehicleId(vid)
        assertThat(vms.own(LogViewModel(repo, prefs)).rows.await()).isEmpty()
    }

    @Test
    fun noVehicleGivesALoadedEmptyList(): Unit = runBlocking {
        assertThat(vms.own(LogViewModel(repo, prefs)).rows.await()).isEmpty()
    }

    @Test
    fun rowsAreNullUntilLoadedAndSwitchingFilterNeverFlashesEmpty(): Unit = runBlocking {
        val data = load()
        val vm = vms.own(LogViewModel(repo, prefs))
        val seen = java.util.Collections.synchronizedList(mutableListOf<List<LogRow>?>())
        val job = launch(Dispatchers.Unconfined) { vm.rows.collect { seen += it } }
        vm.rows.await { it.isNotEmpty() }
        vm.setFilter(LogFilter.Fuel)
        vm.setFilter(LogFilter.Category(data.repair))
        vm.setFilter(LogFilter.All)
        vm.setFilter(LogFilter.Category(data.parking))
        vm.rows.await { it.none { r -> r is LogRow.FillUpRow } && it.isNotEmpty() }
        withTimeout(10_000) {
            while (seen.lastOrNull()?.let { l -> l.isNotEmpty() && l.none { it is LogRow.FillUpRow } } != true) kotlinx.coroutines.delay(10)
        }
        job.cancel()
        val firstLoaded = seen.indexOfFirst { it != null }
        assertThat(seen.take(firstLoaded).all { it == null }).isTrue()
        assertThat(seen.drop(firstLoaded).all { !it.isNullOrEmpty() }).isTrue()
    }

    @Test
    fun deletingTheLastCostOfTheSelectedCategoryFallsBackToAll(): Unit = runBlocking {
        val data = load()
        val vm = vms.own(LogViewModel(repo, prefs))
        vm.setFilter(LogFilter.Category(data.repair))
        val repairRows = vm.rows.await { it.isNotEmpty() && it.none { r -> r is LogRow.FillUpRow } }
        vm.delete(repairRows.filterIsInstance<LogRow.CostRow>().single())
        val rows = vm.rows.await { r -> r.any { it is LogRow.FillUpRow } }
        assertThat(withTimeout(10_000) { vm.filter.first { it == LogFilter.All } }).isEqualTo(LogFilter.All)
        assertThat(rows.filterIsInstance<LogRow.FillUpRow>()).hasSize(4)
        assertThat(rows.filterIsInstance<LogRow.CostRow>().map { it.cost.amount }).containsExactly(40.0)
        // Undo brings the category back and, with it, the selection the user made.
        vm.undoDelete()
        withTimeout(10_000) { vm.filter.first { it == LogFilter.Category(data.repair) } }
    }
}
