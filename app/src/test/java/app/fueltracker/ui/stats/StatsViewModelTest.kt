package app.fueltracker.ui.stats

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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StatsViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private val clock = Clock.fixed(Instant.parse("2026-12-17T09:00:00Z"), ZoneOffset.UTC)
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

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

    private suspend fun fill(vid: Long, day: LocalDate, odo: Double, litres: Double, total: Double, full: Boolean = true) =
        repo.saveFillUp(
            FillUp(0, vid, LocalDateTime.of(day, LocalTime.of(10, 0)), odo, litres, total / litres, total, full, false, null, null),
        )

    private suspend fun cost(vid: Long, day: LocalDate, cat: Long, amount: Double) =
        repo.saveCost(Cost(0, vid, day, cat, null, amount, null, null, null, null))

    /**
     * Start odometer 16900. Nov: fills 14th (17000, 5 L, 500) and 22nd (17213, 5 L, 500).
     * Dec: fill 1st (17426, 6 L, 600), repair 5th 250, partial 10th (17880, 4 L, 600), parking 10th 50.
     */
    private suspend fun load(): Long {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, 16900.0))
        val repair = repo.saveCategory(CostCategory(0, "Repair"))
        val parking = repo.saveCategory(CostCategory(0, "Parking"))
        fill(vid, d(11, 14), 17000.0, 5.0, 500.0)
        fill(vid, d(11, 22), 17213.0, 5.0, 500.0)
        fill(vid, d(12, 1), 17426.0, 6.0, 600.0)
        cost(vid, d(12, 5), repair, 250.0)
        fill(vid, d(12, 10), 17880.0, 4.0, 600.0, full = false)
        cost(vid, d(12, 10), parking, 50.0)
        prefs.setSelectedVehicleId(vid)
        return vid
    }

    private fun vm() = vms.own(StatsViewModel(repo, prefs, clock))

    private suspend fun StateFlow<StatsUi?>.await(p: (StatsUi) -> Boolean = { true }): StatsUi =
        withTimeout(10_000) { first { it != null && p(it) }!! }

    private fun StatsUi.bar(m: YearMonth) = bars.first { it.yearMonth == m }.value

    @Test
    fun spendingBarsEqualTheMonthlyTotalsAndTheCurrentMonthIsSelected() = runBlocking<Unit> {
        load()
        val ui = vm().ui.await()
        assertThat(ui.bars.map { it.yearMonth }).containsExactly(
            YearMonth.of(2026, 7), YearMonth.of(2026, 8), YearMonth.of(2026, 9), YearMonth.of(2026, 10), nov, dec,
        ).inOrder()
        assertThat(ui.bar(nov)).isWithin(1e-9).of(1000.0)
        assertThat(ui.bar(dec)).isWithin(1e-9).of(1500.0)
        assertThat(ui.bar(YearMonth.of(2026, 10))).isNull()
        assertThat(ui.selected).isEqualTo(dec)
        assertThat(ui.headline).isWithin(1e-9).of(1500.0)
        assertThat(ui.changePct).isEqualTo(50)
    }

    @Test
    fun selectingAMonthGivesACategoryBreakdownSummingToOne() = runBlocking<Unit> {
        load()
        val vm = vm()
        vm.ui.await()
        vm.selectMonth(dec)
        val ui = vm.ui.await { it.selected == dec }
        assertThat(ui.breakdown.map { it.label }).containsExactly("Fuel", "Repair", "Parking").inOrder()
        assertThat(ui.breakdown.map { it.value }).containsExactly(1200.0, 250.0, 50.0).inOrder()
        assertThat(ui.breakdown.sumOf { it.fraction }).isWithin(1e-9).of(1.0)
        assertThat(ui.breakdown.first().fraction).isWithin(1e-9).of(0.8)
        vm.selectMonth(nov)
        val novUi = vm.ui.await { it.selected == nov }
        assertThat(novUi.breakdown.map { it.label }).containsExactly("Fuel")
        assertThat(novUi.changePct).isNull() // October has no data
    }

    @Test
    fun mileageBarsAndBreakdownUseIntervalsClosingInTheMonth() = runBlocking<Unit> {
        load()
        val vm = vm()
        vm.setMetric(StatsMetric.MILEAGE)
        val ui = vm.ui.await { vm.metric.value == StatsMetric.MILEAGE && it.bar(dec) != null }
        assertThat(ui.bar(nov)).isWithin(1e-9).of(213.0 / 5.0)
        assertThat(ui.bar(dec)).isWithin(1e-9).of(213.0 / 6.0)
        assertThat(ui.bar(YearMonth.of(2026, 10))).isNull()
        assertThat(ui.headline).isWithin(1e-9).of(213.0 / 6.0)
        assertThat(ui.breakdown.map { it.label }).containsExactly("1 Dec")
        assertThat(ui.breakdown.single().fraction).isWithin(1e-9).of(1.0)
        vm.selectMonth(nov)
        val novUi = vm.ui.await { it.selected == nov }
        assertThat(novUi.breakdown.map { it.label }).containsExactly("22 Nov")
    }

    @Test
    fun distanceUsesTheOdometerReadingsAndTheStartOdometerForTheFirstMonth() = runBlocking<Unit> {
        load()
        val vm = vm()
        vm.setMetric(StatsMetric.DISTANCE)
        val ui = vm.ui.await { vm.metric.value == StatsMetric.DISTANCE && it.bar(dec) != null }
        assertThat(ui.bar(nov)).isWithin(1e-9).of(17213.0 - 16900.0)
        assertThat(ui.bar(dec)).isWithin(1e-9).of(17880.0 - 17213.0)
        assertThat(ui.bar(YearMonth.of(2026, 9))).isNull()
        assertThat(ui.breakdown.map { it.label }).containsExactly("km driven")
        assertThat(ui.breakdown.single().value).isWithin(1e-9).of(667.0)
        assertThat(ui.breakdown.single().fraction).isEqualTo(1.0)
        assertThat(ui.totals.km).isWithin(1e-9).of(313.0 + 667.0)
    }

    @Test
    fun totalsCoverTheVisibleRangeOnly() = runBlocking<Unit> {
        val vid = load()
        fill(vid, d(1, 5), 16000.0, 10.0, 900.0) // January is outside M6
        val vm = vm()
        val m6 = vm.ui.await { it.totals.fuelMoney > 0 }
        assertThat(m6.totals.fuelMoney).isWithin(1e-9).of(2200.0)
        assertThat(m6.totals.otherCosts).isWithin(1e-9).of(300.0)
        assertThat(m6.totals.litres).isWithin(1e-9).of(20.0)
        assertThat(m6.totals.avgPricePerLitre!!).isWithin(1e-9).of(110.0)
        vm.setRange(StatsRange.ALL)
        val all = vm.ui.await { it.totals.fuelMoney > 2200.0 }
        assertThat(all.bars.first().yearMonth).isEqualTo(YearMonth.of(2026, 1))
        assertThat(all.bars).hasSize(12)
        assertThat(all.totals.fuelMoney).isWithin(1e-9).of(3100.0)
    }

    @Test
    fun selectionSurvivesWhileVisibleAndResetsOtherwise() = runBlocking<Unit> {
        val vid = load()
        fill(vid, d(3, 5), 16500.0, 10.0, 900.0)
        val vm = vm()
        vm.ui.await()
        vm.setRange(StatsRange.M12)
        vm.selectMonth(YearMonth.of(2026, 3))
        vm.ui.await { it.selected == YearMonth.of(2026, 3) }
        vm.setMetric(StatsMetric.MILEAGE) // still visible
        assertThat(vm.ui.await { vm.metric.value == StatsMetric.MILEAGE }.selected).isEqualTo(YearMonth.of(2026, 3))
        vm.setRange(StatsRange.M6) // March is not in the last six months
        assertThat(vm.ui.await { it.bars.size == 6 }.selected).isEqualTo(dec)
        vm.setRange(StatsRange.M12) // and it does not come back by itself
        assertThat(vm.ui.await { it.bars.size == 12 }.selected).isEqualTo(dec)
    }

    @Test
    fun noDataGivesNullBarsAndNoCrash() = runBlocking<Unit> {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
        prefs.setSelectedVehicleId(vid)
        val vm = vm()
        for (m in StatsMetric.entries) {
            vm.setMetric(m)
            val ui = vm.ui.await { vm.metric.value == m }
            assertThat(ui.bars.map { it.value }.filterNotNull()).isEmpty()
            assertThat(ui.headline).isNull()
            assertThat(ui.changePct).isNull()
            assertThat(ui.totals.avgPricePerLitre).isNull()
        }
        vm.setRange(StatsRange.ALL)
        assertThat(vm.ui.await { vm.range.value == StatsRange.ALL }.bars.map { it.yearMonth }).containsExactly(dec)
    }

    @Test
    fun changeIsComputedAgainstAMonthOutsideTheVisibleWindow() = runBlocking<Unit> {
        val vid = load()
        fill(vid, d(6, 10), 16500.0, 5.0, 200.0) // June is just before the M6 window (Jul..Dec)
        fill(vid, d(7, 10), 16600.0, 5.0, 300.0)
        val vm = vm()
        vm.ui.await()
        vm.selectMonth(YearMonth.of(2026, 7))
        val ui = vm.ui.await { it.selected == YearMonth.of(2026, 7) }
        assertThat(ui.bars.first().yearMonth).isEqualTo(YearMonth.of(2026, 7))
        assertThat(ui.changePct).isEqualTo(50)
    }

    @Test
    fun distanceUsesACostOdometerInAMonthWithoutFillUps() = runBlocking<Unit> {
        val vid = load()
        val cat = repo.saveCategory(CostCategory(0, "Tyres"))
        repo.saveCost(Cost(0, vid, d(10, 15), cat, null, 80.0, 17100.0, null, null, null))
        val vm = vm()
        vm.setMetric(StatsMetric.DISTANCE)
        val ui = vm.ui.await { vm.metric.value == StatsMetric.DISTANCE && it.bar(YearMonth.of(2026, 10)) != null }
        assertThat(ui.bar(YearMonth.of(2026, 10))).isWithin(1e-9).of(200.0) // 17100 - start 16900
        assertThat(ui.bar(nov)).isWithin(1e-9).of(113.0) // 17213 - the cost reading 17100
    }

    @Test
    fun fillUpsAreBucketedByTheirOwnLocalMonth() = runBlocking<Unit> {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
        prefs.setSelectedVehicleId(vid)
        repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2026, 10, 31, 23, 30), 1000.0, 5.0, 10.0, 50.0, true, false, null, null))
        repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2026, 11, 1, 0, 0), 1100.0, 5.0, 20.0, 100.0, true, false, null, null))
        val ui = vm().ui.await()
        assertThat(ui.bar(YearMonth.of(2026, 10))).isWithin(1e-9).of(50.0)
        assertThat(ui.bar(nov)).isWithin(1e-9).of(100.0)
    }

    @Test
    fun allSpansMoreThanTwelveMonths() = runBlocking<Unit> {
        val vid = load()
        fill(vid, LocalDate.of(2025, 3, 5), 15000.0, 5.0, 100.0)
        val vm = vm()
        vm.setRange(StatsRange.ALL)
        val ui = vm.ui.await { vm.range.value == StatsRange.ALL }
        assertThat(ui.bars).hasSize(22)
        assertThat(ui.bars.first().yearMonth).isEqualTo(YearMonth.of(2025, 3))
        assertThat(ui.bars.last().yearMonth).isEqualTo(dec)
    }

    @Test
    fun fractionsAreNeverNaNForZeroKmIntervals() = runBlocking<Unit> {
        val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
        prefs.setSelectedVehicleId(vid)
        fill(vid, d(12, 1), 17000.0, 5.0, 500.0)
        fill(vid, d(12, 2), 17000.0, 5.0, 500.0) // same odometer: a 0 km interval
        val vm = vm()
        vm.setMetric(StatsMetric.MILEAGE)
        val ui = vm.ui.await { vm.metric.value == StatsMetric.MILEAGE }
        assertThat(ui.breakdown).isNotEmpty()
        assertThat(ui.breakdown.all { it.fraction.isFinite() }).isTrue()
    }
}
