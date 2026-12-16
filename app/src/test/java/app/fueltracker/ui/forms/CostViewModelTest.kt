package app.fueltracker.ui.forms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class CostViewModelTest {
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var vehicleId = 0L

    @Before
    fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        repo.seedDefaults()
        vehicleId = repo.saveVehicle(Vehicle(0, "Honda", VehicleType.MOTORBIKE, 12.0, 17000.0))
        repo.ensureBuiltInReminders(vehicleId)
    }

    @After fun tearDown() = db.close()

    private suspend fun newVm(editId: Long? = null) = CostViewModel(repo, prefs, vehicleId, editId).also { it.load() }
    private suspend fun categoryId(name: String) = repo.categories().first().first { it.name == name }.id

    @Test
    fun validation(): Unit = runBlocking {
        val vm = newVm()
        assertThat(vm.save()).isEqualTo(CostSaveResult.Invalid(CostField.AMOUNT))
        vm.onAmount("abc")
        assertThat(vm.save()).isEqualTo(CostSaveResult.Invalid(CostField.AMOUNT))
        vm.onAmount("10"); vm.onOdometer("x")
        assertThat(vm.save()).isEqualTo(CostSaveResult.Invalid(CostField.ODOMETER))
        vm.onOdometer(""); vm.onRepeatMonths("0")
        assertThat(vm.save()).isEqualTo(CostSaveResult.Invalid(CostField.REPEAT))
        assertThat(repo.costs(vehicleId).first()).isEmpty()
    }

    @Test
    fun savesPlainCostWithoutReminderPrompt(): Unit = runBlocking {
        val vm = newVm()
        vm.onCategory(categoryId("Parking"))
        vm.onTitle("Mall"); vm.onAmount("3.5"); vm.onRepeatMonths("12")
        assertThat(vm.save()).isEqualTo(CostSaveResult.Saved(null))
        val c = repo.costs(vehicleId).first().single()
        assertThat(c.title).isEqualTo("Mall")
        assertThat(c.amount).isEqualTo(3.5)
        assertThat(c.date).isEqualTo(LocalDate.now())
        assertThat(c.odometerKm).isNull()
        assertThat(c.repeatEveryMonths).isEqualTo(12)
        assertThat(c.categoryId).isEqualTo(categoryId("Parking"))
    }

    @Test
    fun oilChangeCategoryAsksToMarkDoneAndUpdatesReminder(): Unit = runBlocking {
        val oil = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.OIL_CHANGE }
        repo.saveReminder(oil.copy(notifiedSoon = true, notifiedDue = true))
        val vm = newVm()
        vm.onCategory(categoryId("Oil change"))
        vm.onAmount("40"); vm.onOdometer("18200"); vm.onDate(LocalDate.of(2026, 3, 4))
        assertThat(vm.save()).isEqualTo(CostSaveResult.Saved(markReminderDone = ReminderKind.OIL_CHANGE))
        assertThat(repo.reminders(vehicleId).first().first { it.kind == ReminderKind.OIL_CHANGE }.lastDoneOdometerKm).isNull()
        vm.markReminderDone(ReminderKind.OIL_CHANGE)
        val r = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(r.lastDoneOdometerKm).isEqualTo(18200.0)
        assertThat(r.lastDoneDate).isEqualTo(LocalDate.of(2026, 3, 4))
        assertThat(r.notifiedSoon).isFalse()
        assertThat(r.notifiedDue).isFalse()
        val service = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.SERVICE }
        assertThat(service.lastDoneOdometerKm).isNull()
    }

    @Test
    fun markDoneFallsBackToLatestFillUpOdometer(): Unit = runBlocking {
        repo.saveFillUp(FillUp(0, vehicleId, LocalDateTime.of(2026, 1, 1, 9, 0), 17500.0, 10.0, 1.0, 10.0, true, false, null, null))
        repo.saveFillUp(FillUp(0, vehicleId, LocalDateTime.of(2026, 2, 1, 9, 0), 17880.0, 10.0, 1.0, 10.0, true, false, null, null))
        val vm = newVm()
        vm.onCategory(categoryId("Service")); vm.onAmount("90")
        assertThat(vm.save()).isEqualTo(CostSaveResult.Saved(ReminderKind.SERVICE))
        vm.markReminderDone(ReminderKind.SERVICE)
        val r = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.SERVICE }
        assertThat(r.lastDoneOdometerKm).isEqualTo(17880.0)
        assertThat(r.lastDoneDate).isEqualTo(LocalDate.now())
    }

    @Test
    fun editLoadsAndDeletes(): Unit = runBlocking {
        val vm = newVm()
        vm.onCategory(categoryId("Repair")); vm.onTitle("Chain"); vm.onAmount("55"); vm.onOdometer("18000")
        vm.save()
        val id = repo.costs(vehicleId).first().single().id
        val edit = newVm(id)
        assertThat(edit.state.value.title).isEqualTo("Chain")
        assertThat(edit.state.value.amount).isEqualTo("55")
        assertThat(edit.state.value.odometer).isEqualTo("18000")
        assertThat(edit.state.value.categoryId).isEqualTo(categoryId("Repair"))
        edit.onAmount("60")
        edit.save()
        assertThat(repo.costs(vehicleId).first().single().amount).isEqualTo(60.0)
        edit.delete()
        assertThat(repo.costs(vehicleId).first()).isEmpty()
    }
}
