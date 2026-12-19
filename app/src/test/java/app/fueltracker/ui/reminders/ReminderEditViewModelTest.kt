package app.fueltracker.ui.reminders

import app.fueltracker.data.DistanceUnit
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.home.HomeFixture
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class ReminderEditViewModelTest {
    private val vms = TestViewModels()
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
        vehicleId = HomeFixture.load(repo).vehicleId
        HomeFixture.configureReminders(repo, vehicleId, repo.reminders(vehicleId).first())
    }

    @After fun tearDown() { vms.clear(); db.close() }

    private suspend fun newVm(editId: Long?) =
        vms.own(ReminderEditViewModel(repo, prefs, HomeFixture.clock, vehicleId, editId)).also { it.load() }

    private suspend fun reminder(kind: ReminderKind): Reminder = repo.reminders(vehicleId).first().first { it.kind == kind }

    @Test
    fun newReminderHasDefaultsAndRequiresAnInterval(): Unit = runBlocking {
        val vm = newVm(null)
        assertThat(vm.state.value.soonKm).isEqualTo("300")
        assertThat(vm.state.value.soonDays).isEqualTo("14")
        assertThat(vm.state.value.isEdit).isFalse()
        vm.onName("Chain")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Invalid(ReminderField.INTERVAL))
        vm.onName("  ")
        vm.onIntervalKm("500")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Invalid(ReminderField.NAME))
        assertThat(repo.reminders(vehicleId).first().none { it.kind == ReminderKind.CUSTOM }).isTrue()
    }

    @Test
    fun savesNewCustomReminder(): Unit = runBlocking {
        val vm = newVm(null)
        vm.onName("Chain"); vm.onIntervalMonths("6"); vm.onLastOdometer("18,000"); vm.onSoonDays("7")
        vm.onLastDate(LocalDate.of(2026, 12, 1))
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Saved)
        val r = reminder(ReminderKind.CUSTOM)
        assertThat(r.name).isEqualTo("Chain")
        assertThat(r.intervalKm).isNull()
        assertThat(r.intervalMonths).isEqualTo(6)
        assertThat(r.lastDoneOdometerKm).isEqualTo(18000.0)
        assertThat(r.lastDoneDate).isEqualTo(LocalDate.of(2026, 12, 1))
        assertThat(r.soonKm).isEqualTo(300.0)
        assertThat(r.soonDays).isEqualTo(7)
        assertThat(r.vehicleId).isEqualTo(vehicleId)
    }

    @Test
    fun invalidNumbersAreRejected(): Unit = runBlocking {
        val vm = newVm(null)
        vm.onName("X"); vm.onIntervalKm("0")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Invalid(ReminderField.INTERVAL))
        vm.onIntervalKm("1000"); vm.onSoonKm("abc")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Invalid(ReminderField.SOON_KM))
        vm.onSoonKm("300"); vm.onSoonDays("1.5")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Invalid(ReminderField.SOON_DAYS))
        vm.onSoonDays("14"); vm.onLastOdometer("x")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Invalid(ReminderField.LAST_ODOMETER))
    }

    @Test
    fun editLoadsOnceAndBuiltInsCannotBeDeleted(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        val vm = newVm(oil.id)
        assertThat(vm.state.value.name).isEqualTo("Oil change")
        assertThat(vm.state.value.intervalKm).isEqualTo("1500")
        assertThat(vm.state.value.isEdit).isTrue()
        assertThat(vm.state.value.canDelete).isFalse()
        vm.onName("Oil")
        vm.load() // a second load (rotation) must not overwrite edits
        assertThat(vm.state.value.name).isEqualTo("Oil")
        vm.delete()
        assertThat(repo.reminders(vehicleId).first().any { it.id == oil.id }).isTrue()
    }

    @Test
    fun customReminderCanBeDeletedOnce(): Unit = runBlocking {
        val id = repo.saveReminder(Reminder(0, vehicleId, ReminderKind.CUSTOM, "Chain", 500.0, null, null, null))
        val vm = newVm(id)
        assertThat(vm.state.value.canDelete).isTrue()
        vm.delete(); vm.delete()
        assertThat(repo.reminders(vehicleId).first().none { it.id == id }).isTrue()
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Ignored) // finished
    }

    @Test
    fun unknownIdIsNotFound(): Unit = runBlocking {
        val vm = newVm(9999)
        assertThat(vm.state.value.notFound).isTrue()
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Ignored)
    }

    @Test
    fun saveIsIgnoredBeforeLoadAndWhileFinished(): Unit = runBlocking {
        val unloaded = vms.own(ReminderEditViewModel(repo, prefs, HomeFixture.clock, vehicleId, null))
        unloaded.onName("A"); unloaded.onIntervalKm("100")
        assertThat(unloaded.save()).isEqualTo(ReminderSaveResult.Ignored)
        val vm = newVm(null)
        vm.onName("A"); vm.onIntervalKm("100")
        val results = listOf(async { vm.save() }, async { vm.save() }, async { vm.save() }).awaitAll()
        assertThat(results.count { it == ReminderSaveResult.Saved }).isEqualTo(1)
        assertThat(repo.reminders(vehicleId).first().count { it.kind == ReminderKind.CUSTOM }).isEqualTo(1)
    }

    @Test
    fun markDoneNowUsesEstimatedOdometerAndTodayAndClearsFlags(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(notifiedSoon = true, notifiedDue = true, snoozedUntil = LocalDate.of(2026, 12, 20)))
        val vm = newVm(oil.id)
        vm.markDoneNow()
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.lastDoneOdometerKm).isEqualTo(18192.0)
        assertThat(r.lastDoneDate).isEqualTo(HomeFixture.today)
        assertThat(r.notifiedSoon).isFalse()
        assertThat(r.notifiedDue).isFalse()
        assertThat(r.snoozedUntil).isNull()
        assertThat(r.intervalKm).isEqualTo(1500.0)
    }

    @Test
    fun snoozeSetsSevenDaysAndClearsFlags(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(notifiedSoon = true, notifiedDue = true))
        val vm = newVm(oil.id)
        vm.snooze()
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.snoozedUntil).isEqualTo(HomeFixture.today.plusDays(7))
        assertThat(r.notifiedSoon).isFalse()
        assertThat(r.notifiedDue).isFalse()
        assertThat(r.lastDoneOdometerKm).isEqualTo(17312.0)
    }

    @Test
    fun markDoneAndSnoozeDoNothingInNewMode(): Unit = runBlocking {
        val vm = newVm(null)
        vm.markDoneNow(); vm.snooze()
        assertThat(repo.reminders(vehicleId).first().none { it.kind == ReminderKind.CUSTOM }).isTrue()
    }

    @Test
    fun editingOnlyASoonThresholdKeepsADueNotification(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(intervalKm = 800.0, notifiedSoon = true, notifiedDue = true)) // 80 km over: DUE
        val vm = newVm(oil.id)
        vm.onSoonKm("400")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Saved)
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.notifiedSoon).isTrue()
        assertThat(r.notifiedDue).isTrue()
    }

    @Test
    fun editingAThresholdWhenSoonKeepsSoonAndClearsDue(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(intervalKm = 1000.0, notifiedSoon = true, notifiedDue = true)) // 120 km left: SOON
        val vm = newVm(oil.id)
        vm.onSoonKm("400")
        vm.save()
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.notifiedSoon).isTrue()
        assertThat(r.notifiedDue).isFalse()
    }

    @Test
    fun editingAThresholdWhenOkClearsBothFlags(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(notifiedSoon = true, notifiedDue = true)) // 620 km left: OK
        val vm = newVm(oil.id)
        vm.onSoonKm("200")
        vm.save()
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.notifiedSoon).isFalse()
        assertThat(r.notifiedDue).isFalse()
    }

    @Test
    fun changingLastDoneStartsANewCycleAndClearsBothFlags(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(intervalKm = 800.0, notifiedSoon = true, notifiedDue = true)) // DUE
        val vm = newVm(oil.id)
        vm.onLastOdometer("17000") // still due
        vm.save()
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.notifiedSoon).isFalse()
        assertThat(r.notifiedDue).isFalse()
    }

    @Test
    fun renamingKeepsFlags(): Unit = runBlocking {
        val oil = reminder(ReminderKind.OIL_CHANGE)
        repo.saveReminder(oil.copy(intervalKm = 800.0, notifiedSoon = true, notifiedDue = true))
        val vm = newVm(oil.id)
        vm.onName("Oil")
        vm.save()
        val r = reminder(ReminderKind.OIL_CHANGE)
        assertThat(r.notifiedSoon).isTrue()
        assertThat(r.notifiedDue).isTrue()
    }

    @Test
    fun distancesInMilesAreStoredInKmAndShownInMiles(): Unit = runBlocking {
        prefs.setDistanceUnit(DistanceUnit.MI)
        val vm = newVm(null)
        assertThat(vm.state.value.distanceLabel).isEqualTo("mi")
        assertThat(vm.state.value.soonKm).isEqualTo("186.41") // 300 km default
        vm.onName("Chain")
        vm.onIntervalKm("100")
        vm.onLastOdometer("1000")
        vm.onSoonKm("10")
        assertThat(vm.save()).isEqualTo(ReminderSaveResult.Saved)
        val saved = repo.reminders(vehicleId).first().single { it.name == "Chain" }
        assertThat(saved.intervalKm!!).isWithin(0.001).of(160.934)
        assertThat(saved.lastDoneOdometerKm!!).isWithin(0.001).of(1609.344)
        assertThat(saved.soonKm).isWithin(0.001).of(16.093)
        val again = newVm(saved.id).state.value
        assertThat(again.intervalKm).isEqualTo("100")
        assertThat(again.lastOdometer).isEqualTo("1000")
        assertThat(again.soonKm).isEqualTo("10")
    }

}
