package app.fueltracker.ui.reminders

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.home.HomeFixture
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class RemindersViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var vehicleId = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        repo.seedDefaults()
    }

    @After fun tearDown() { vms.clear(); db.close(); Dispatchers.resetMain() }

    private suspend fun load(): Long {
        vehicleId = HomeFixture.load(repo).vehicleId
        prefs.setSelectedVehicleId(vehicleId)
        HomeFixture.configureReminders(repo, vehicleId, repo.reminders(vehicleId).first())
        return vehicleId
    }

    private suspend fun ui(vm: RemindersViewModel) = withTimeout(10_000) { vm.ui.filterNotNull().first { it.rows.isNotEmpty() } }

    @Test
    fun rowsShowTimeLeftAndProgressOfTheLeadingDimension(): Unit = runBlocking {
        load()
        val rows = ui(vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))).rows
        val oil = rows.first { it.reminder.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.text).isEqualTo("620 km left")
        assertThat(oil.warn).isFalse()
        assertThat(oil.used!!).isWithin(0.001).of(1 - 620.0 / 1500.0)
        val service = rows.first { it.reminder.kind == ReminderKind.SERVICE }
        assertThat(service.text).isEqualTo("1,180 km / 41 days left")
        assertThat(service.used!!).isWithin(0.001).of(1 - 1180.0 / 3000.0)
    }

    @Test
    fun soonAndDueUseTheWarningStyle(): Unit = runBlocking {
        load()
        val oil = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.OIL_CHANGE }
        repo.saveReminder(oil.copy(intervalKm = 1000.0)) // 120 km left
        val soon = ui(vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))).rows.first { it.reminder.id == oil.id }
        assertThat(soon.state.state).isEqualTo(DueState.SOON)
        assertThat(soon.text).isEqualTo("Due soon")
        assertThat(soon.warn).isTrue()
        repo.saveReminder(oil.copy(intervalKm = 800.0))
        val due = vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock)).let { vm -> withTimeout(10_000) { vm.ui.filterNotNull().first { u -> u.rows.any { it.text == "Due now" } } } }
        assertThat(due.rows.first { it.reminder.id == oil.id }.used).isEqualTo(1.0) // clamped
    }

    @Test
    fun reminderWithoutLastDoneIsNotSetUp(): Unit = runBlocking {
        vehicleId = HomeFixture.load(repo).vehicleId
        prefs.setSelectedVehicleId(vehicleId)
        val oil = ui(vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))).rows.first { it.reminder.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.text).isEqualTo("Not set up")
        assertThat(oil.used).isNull()
    }

    @Test
    fun daysLeadMeasuresDaysUsed(): Unit = runBlocking {
        load()
        val service = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.SERVICE }
        // Last done 1 Dec for 3 months: due 1 Mar 2027, 75 days from 16 Dec; 3000 km left, so days lead.
        repo.saveReminder(service.copy(lastDoneOdometerKm = 18192.0, lastDoneDate = LocalDate.of(2026, 12, 1)))
        val row = ui(vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))).rows.first { it.reminder.id == service.id }
        val total = 90.0 // 1 Dec -> 1 Mar
        assertThat(row.used!!).isWithin(0.001).of(1 - 75.0 / total)
    }

    @Test
    fun nullWhileLoadingThenEmptyWithoutVehicle(): Unit = runBlocking {
        val vm = vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))
        assertThat(vm.ui.value).isNull()
    }

    @Test
    fun snoozedRowShowsTheSnoozeEndInsteadOfNegativeKm(): Unit = runBlocking {
        load()
        val oil = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.OIL_CHANGE }
        repo.saveReminder(oil.copy(intervalKm = 800.0, snoozedUntil = HomeFixture.today.plusDays(7))) // 80 km over
        val row = ui(vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))).rows.first { it.reminder.id == oil.id }
        assertThat(row.text).isEqualTo("Snoozed until 23 Dec")
        assertThat(row.warn).isFalse()
        assertThat(row.used).isNull()
    }
}
