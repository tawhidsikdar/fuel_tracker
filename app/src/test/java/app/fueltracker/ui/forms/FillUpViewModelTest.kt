package app.fueltracker.ui.forms

import app.fueltracker.data.VolumeUnit
import app.fueltracker.data.DistanceUnit
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class FillUpViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var vehicleId = 0L

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        vehicleId = runBlocking { repo.saveVehicle(Vehicle(0, "Honda", VehicleType.MOTORBIKE, 12.0, 17000.0)) }
    }

    @After fun tearDown() { vms.clear(); db.close() }

    private fun fill(odo: Double, station: String? = null, vehicle: Long = vehicleId, day: Int = 1) = FillUp(
        0, vehicle, LocalDateTime.of(2026, 1, day, 10, 0), odo, 10.0, 1.5, 15.0, true, false, station, null,
    )

    private suspend fun newVm(editId: Long? = null) = vms.own(FillUpViewModel(repo, prefs, vehicleId, editId)).also { it.load() }

    @Test
    fun odometerStartsEmptyWithLastHint(): Unit = runBlocking {
        repo.saveFillUp(fill(17500.0, day = 1))
        repo.saveFillUp(fill(17880.0, day = 2))
        repo.saveFillUp(fill(99999.0, vehicle = repo.saveVehicle(Vehicle(0, "Other", VehicleType.CAR, 40.0, 0.0))))
        val s = newVm().state.value
        assertThat(s.odometer).isEmpty()
        assertThat(s.odometerHint).isEqualTo("Last: 17,880 km")
        assertThat(s.full).isTrue()
        assertThat(s.missedPrevious).isFalse()
        assertThat(s.date).isEqualTo(LocalDate.now())
    }

    @Test
    fun noHintWithoutFillUps(): Unit = runBlocking {
        assertThat(newVm().state.value.odometerHint).isEmpty()
    }

    @Test
    fun litresAndPriceGiveTotalThenEditRecomputesLeastRecent(): Unit = runBlocking {
        val vm = newVm()
        vm.onLitres("2")
        vm.onPrice("120")
        assertThat(vm.state.value.total).isEqualTo("240")
        vm.onTotal("300") // litres was edited least recently
        assertThat(vm.state.value.litres).isEqualTo("2.5")
        assertThat(vm.state.value.price).isEqualTo("120")
        vm.onLitres("3") // price was edited least recently now
        assertThat(vm.state.value.price).isEqualTo("100")
        assertThat(vm.state.value.total).isEqualTo("300")
    }

    @Test
    fun litresAndTotalGivePrice(): Unit = runBlocking {
        val vm = newVm()
        vm.onTotal("240")
        vm.onLitres("2")
        assertThat(vm.state.value.price).isEqualTo("120")
    }

    @Test
    fun clearingAFieldDoesNotRefillIt(): Unit = runBlocking {
        val vm = newVm()
        vm.onLitres("2"); vm.onPrice("120")
        vm.onLitres("")
        assertThat(vm.state.value.litres).isEmpty()
    }

    @Test
    fun lowerOrEqualOdometerNeedsConfirm(): Unit = runBlocking {
        repo.saveFillUp(fill(17880.0))
        val vm = newVm()
        vm.onOdometer("17000"); vm.onLitres("2"); vm.onPrice("120")
        val r = vm.save()
        assertThat(r).isEqualTo(FillUpSaveResult.NeedsConfirm("Odometer is lower than your last entry (17,880 km). Save anyway?"))
        assertThat(repo.fillUps(vehicleId).first()).hasSize(1)
        vm.onOdometer("17880")
        assertThat(vm.save()).isInstanceOf(FillUpSaveResult.NeedsConfirm::class.java)
        assertThat(vm.save(confirmed = true)).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first()).hasSize(2)
    }

    @Test
    fun higherOdometerSavesWithEnteredValues(): Unit = runBlocking {
        repo.saveFillUp(fill(17880.0))
        val vm = newVm()
        vm.onOdometer("18000"); vm.onLitres("2"); vm.onPrice("120")
        vm.onStation("Shell")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        val saved = repo.fillUps(vehicleId).first().first { it.odometerKm == 18000.0 }
        assertThat(saved.litres).isEqualTo(2.0)
        assertThat(saved.pricePerLitre).isEqualTo(120.0)
        assertThat(saved.totalCost).isEqualTo(240.0)
        assertThat(saved.isFull).isTrue()
        assertThat(saved.missedPrevious).isFalse()
        assertThat(saved.station).isEqualTo("Shell")
        assertThat(saved.vehicleId).isEqualTo(vehicleId)
    }

    @Test
    fun invalidOdometerAndAmounts(): Unit = runBlocking {
        val vm = newVm()
        vm.onLitres("2"); vm.onPrice("120")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Invalid(FillUpField.ODOMETER))
        vm.onOdometer("abc")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Invalid(FillUpField.ODOMETER))
        vm.onOdometer("100")
        vm.onPrice(""); vm.onTotal("") // only litres left
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Invalid(FillUpField.LITRES))
        assertThat(repo.fillUps(vehicleId).first()).isEmpty()
    }

    @Test
    fun savingLeavesAlertStateAlone(): Unit = runBlocking {
        prefs.setFuelLowSentForFillUpId(5)
        prefs.setRefuelAlertSentForFillUpId(5)
        val vm = newVm()
        vm.onOdometer("100"); vm.onLitres("2"); vm.onPrice("120")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        val p = prefs.data.first()
        assertThat(p.fuelLowSentForFillUpId).isEqualTo(5L)
        assertThat(p.refuelAlertSentForFillUpId).isEqualTo(5L)
    }

    @Test
    fun editLoadsRecordIgnoresItselfForCheckAndDeletes(): Unit = runBlocking {
        repo.saveFillUp(fill(17000.0, day = 1))
        val id = repo.saveFillUp(fill(17880.0, station = "Shell", day = 2))
        val vm = newVm(id)
        val s = vm.state.value
        assertThat(s.odometer).isEqualTo("17880")
        assertThat(s.litres).isEqualTo("10")
        assertThat(s.price).isEqualTo("1.5")
        assertThat(s.total).isEqualTo("15")
        assertThat(s.station).isEqualTo("Shell")
        assertThat(s.odometerHint).isEqualTo("Last: 17,000 km")
        vm.onOdometer("17900")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first().map { it.odometerKm }).containsExactly(17000.0, 17900.0)
        newVm(id).delete() // a saved form is finished, so delete from a fresh one
        assertThat(repo.fillUps(vehicleId).first().map { it.odometerKm }).containsExactly(17000.0)
    }

    @Test
    fun stationSuggestionsAreDistinctAndFiltered(): Unit = runBlocking {
        repo.saveFillUp(fill(1.0, "Shell"))
        repo.saveFillUp(fill(2.0, "Shell"))
        repo.saveFillUp(fill(3.0, "Total"))
        repo.saveFillUp(fill(4.0, null))
        val vm = newVm()
        assertThat(vm.state.value.stationSuggestions).containsExactly("Shell", "Total")
        vm.onStation("sh")
        assertThat(vm.state.value.stationSuggestions).containsExactly("Shell")
    }

    @Test
    fun commaGroupedOdometerIsSavedAsThousands(): Unit = runBlocking {
        val vm = newVm()
        vm.onOdometer("17,880"); vm.onLitres("2"); vm.onPrice("120")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first().single().odometerKm).isEqualTo(17880.0)
        val vm2 = newVm()
        vm2.onOdometer("17 880 5x"); vm2.onLitres("2"); vm2.onPrice("120")
        assertThat(vm2.save()).isEqualTo(FillUpSaveResult.Invalid(FillUpField.ODOMETER))
    }

    @Test
    fun typingLoneSeparatorKeepsTheText(): Unit = runBlocking {
        val vm = newVm()
        vm.onLitres("2"); vm.onPrice("120")
        assertThat(vm.state.value.total).isEqualTo("240")
        vm.onLitres("")
        vm.onLitres(".")
        assertThat(vm.state.value.litres).isEqualTo(".")
        vm.onLitres(",")
        assertThat(vm.state.value.litres).isEqualTo(",")
        vm.onLitres("-")
        assertThat(vm.state.value.litres).isEqualTo("-")
    }

    @Test
    fun doubleSaveLeavesOneRow(): Unit = runBlocking {
        val vm = newVm()
        vm.onOdometer("100"); vm.onLitres("2"); vm.onPrice("120")
        val results = listOf(async { vm.save() }, async { vm.save() }).awaitAll()
        assertThat(results.count { it == FillUpSaveResult.Saved }).isEqualTo(1)
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Ignored)
        assertThat(repo.fillUps(vehicleId).first()).hasSize(1)
        assertThat(vm.state.value.saving).isFalse()
    }

    @Test
    fun doubleDeleteIsHarmlessAndSecondSaveIsIgnored(): Unit = runBlocking {
        val id = repo.saveFillUp(fill(100.0))
        val other = repo.saveFillUp(fill(50.0))
        val vm = newVm(id)
        listOf(async { vm.delete() }, async { vm.delete() }).awaitAll()
        assertThat(repo.fillUps(vehicleId).first().map { it.id }).containsExactly(other)
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Ignored) // must not re-insert the deleted record
        assertThat(repo.fillUps(vehicleId).first()).hasSize(1)
    }

    @Test
    fun loadIsIdempotent(): Unit = runBlocking {
        val id = repo.saveFillUp(fill(17880.0))
        val vm = vms.own(FillUpViewModel(repo, prefs, vehicleId, id))
        assertThat(vm.state.value.loaded).isFalse()
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Ignored) // not loaded yet
        vm.load()
        assertThat(vm.state.value.loaded).isTrue()
        vm.onOdometer("18000")
        vm.load()
        assertThat(vm.state.value.odometer).isEqualTo("18000")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first().map { it.odometerKm }).containsExactly(18000.0)
    }

    @Test
    fun missingEditIdIsNotFound(): Unit = runBlocking {
        val vm = newVm(editId = 999)
        assertThat(vm.state.value.notFound).isTrue()
        assertThat(vm.state.value.isEdit).isFalse()
        vm.onOdometer("100"); vm.onLitres("2"); vm.onPrice("120")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Ignored)
        assertThat(repo.fillUps(vehicleId).first()).isEmpty()
    }

    @Test
    fun milesAndGallonsAreConvertedToMetricAndBack(): Unit = runBlocking {
        prefs.setDistanceUnit(DistanceUnit.MI)
        prefs.setVolumeUnit(VolumeUnit.GAL)
        val vm = newVm()
        assertThat(vm.state.value.distanceLabel).isEqualTo("mi")
        assertThat(vm.state.value.volumeLabel).isEqualTo("gal")
        vm.onOdometer("100")
        vm.onLitres("2")
        vm.onPrice("10")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        val saved = repo.fillUps(vehicleId).first().single()
        assertThat(saved.odometerKm).isWithin(0.001).of(160.934)
        assertThat(saved.litres).isWithin(1e-6).of(7.570823568)
        assertThat(saved.totalCost).isWithin(1e-9).of(20.0)
        assertThat(saved.pricePerLitre).isWithin(1e-6).of(20.0 / 7.570823568)

        val edit = newVm(saved.id).state.value
        assertThat(edit.odometer).isEqualTo("100")
        assertThat(edit.litres).isEqualTo("2")
        assertThat(edit.price).isEqualTo("10")
        assertThat(edit.total).isEqualTo("20")
    }

    @Test
    fun unchangedEditKeepsStoredMetricValues(): Unit = runBlocking {
        val id = repo.saveFillUp(fill(17880.0))
        prefs.setDistanceUnit(DistanceUnit.MI)
        prefs.setVolumeUnit(VolumeUnit.GAL)
        val vm = newVm(id)
        assertThat(vm.save(confirmed = true)).isEqualTo(FillUpSaveResult.Saved)
        val saved = repo.fillUps(vehicleId).first().single()
        assertThat(saved.odometerKm).isEqualTo(17880.0)
        assertThat(saved.litres).isEqualTo(10.0)
        assertThat(saved.pricePerLitre).isEqualTo(1.5)
    }

    @Test
    fun odometerHintUsesMiles(): Unit = runBlocking {
        repo.saveFillUp(fill(16093.44))
        prefs.setDistanceUnit(DistanceUnit.MI)
        assertThat(newVm().state.value.odometerHint).isEqualTo("Last: 10,000 mi")
    }


    // --- time of day (final review I3) and refuel notification (M4) ---

    private val clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-16T08:42:31Z"), java.time.ZoneOffset.UTC)
    private val notifier = app.fueltracker.notify.RecordingNotifier()

    private suspend fun clockedVm(editId: Long? = null) =
        vms.own(FillUpViewModel(repo, prefs, vehicleId, editId, clock, notifier)).also { it.load() }

    @Test
    fun newFillUpDefaultsToNowAndSavesTheChosenTime(): Unit = runBlocking {
        val vm = clockedVm()
        assertThat(vm.state.value.date).isEqualTo(LocalDate.of(2026, 12, 16))
        assertThat(vm.state.value.time).isEqualTo(java.time.LocalTime.of(8, 42))
        vm.onOdometer("18000"); vm.onLitres("2"); vm.onPrice("120")
        vm.onTime(java.time.LocalTime.of(7, 15))
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first().single().time).isEqualTo(LocalDateTime.of(2026, 12, 16, 7, 15))
    }

    @Test
    fun editLoadsTheStoredTimeAndKeepsItWhenUntouched(): Unit = runBlocking {
        val id = repo.saveFillUp(fill(17880.0).copy(time = LocalDateTime.of(2026, 1, 1, 18, 5, 59)))
        val vm = clockedVm(id)
        assertThat(vm.state.value.time.hour).isEqualTo(18)
        assertThat(vm.state.value.time.minute).isEqualTo(5)
        vm.onDate(LocalDate.of(2026, 1, 2))
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first().single().time).isEqualTo(LocalDateTime.of(2026, 1, 2, 18, 5, 59))
    }

    @Test
    fun editedTimeIsSaved(): Unit = runBlocking {
        val id = repo.saveFillUp(fill(17880.0))
        val vm = clockedVm(id)
        vm.onTime(java.time.LocalTime.of(6, 30))
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(repo.fillUps(vehicleId).first().single().time).isEqualTo(LocalDateTime.of(2026, 1, 1, 6, 30))
    }

    @Test
    fun savingTheLatestFillUpRemovesTheRefuelNotification(): Unit = runBlocking {
        repo.saveFillUp(fill(17880.0))
        val vm = clockedVm()
        vm.onOdometer("18200"); vm.onLitres("2"); vm.onPrice("120")
        assertThat(vm.save()).isEqualTo(FillUpSaveResult.Saved)
        assertThat(notifier.cancelledRefuels).isEqualTo(1)
    }

    @Test
    fun savingABackdatedFillUpLeavesTheRefuelNotification(): Unit = runBlocking {
        repo.saveFillUp(fill(17880.0, day = 5))
        val vm = clockedVm()
        vm.onOdometer("17500"); vm.onLitres("2"); vm.onPrice("120")
        vm.onDate(LocalDate.of(2026, 1, 2))
        assertThat(vm.save(confirmed = true)).isEqualTo(FillUpSaveResult.Saved)
        assertThat(notifier.cancelledRefuels).isEqualTo(0)
    }
}
