package app.fueltracker.notify

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.home.HomeFixture
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class ChecksTest {
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private val notifier = RecordingNotifier()
    private val clock = HomeFixture.clock
    private var vehicleId = 0L
    private var lastFillUpId = 0L

    @Before
    fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        repo.seedDefaults()
        val loaded = HomeFixture.load(repo)
        vehicleId = loaded.vehicleId
        lastFillUpId = loaded.fillUpIds.last()
        prefs.setSelectedVehicleId(vehicleId)
        HomeFixture.configureReminders(repo, vehicleId, repo.reminders(vehicleId).first())
    }

    @After fun tearDown() = db.close()

    private suspend fun run() = Checks.runAll(repo, prefs, notifier, clock)
    private suspend fun oil() = repo.reminders(vehicleId).first().first { it.kind == ReminderKind.OIL_CHANGE }

    @Test
    fun repeatingCostsAreGeneratedOnceEvenWhenRunTwice(): Unit = runBlocking {
        repo.saveCost(Cost(0, vehicleId, LocalDate.of(2026, 9, 16), 1, "Insurance", 40.0, null, null, 1, null))
        run(); run()
        val copies = repo.costs(vehicleId).first().filter { it.repeatOriginId != null }
        assertThat(copies.map { it.date }).containsExactly(LocalDate.of(2026, 10, 16), LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 16))
    }

    @Test
    fun refuelAlertIsSentOncePerFillUp(): Unit = runBlocking {
        prefs.setRefuelAlertKm(300.0)
        run(); run()
        assertThat(notifier.refuels).hasSize(1)
        assertThat(notifier.refuels.single()).isWithin(0.5).of(312.0)
        assertThat(prefs.data.first().refuelAlertSentForFillUpId).isEqualTo(lastFillUpId)
    }

    @Test
    fun refuelAlertNotSentBelowThresholdOrWhenOff(): Unit = runBlocking {
        run() // 312 km driven, threshold 500
        assertThat(notifier.refuels).isEmpty()
        prefs.setRefuelAlertKm(300.0); prefs.setRefuelAlertOn(false)
        run()
        assertThat(notifier.refuels).isEmpty()
    }

    @Test
    fun refuelCheckFollowsTheTrackedVehicle(): Unit = runBlocking {
        val other = repo.saveVehicle(Vehicle(0, "Other", VehicleType.MOTORBIKE, 10.0, null))
        prefs.setSelectedVehicleId(other); prefs.setTrackedVehicleId(vehicleId)
        prefs.setRefuelAlertKm(300.0)
        run()
        assertThat(notifier.refuels).hasSize(1)
    }

    @Test
    fun fuelLowIsSentOnceOnlyWhenOn(): Unit = runBlocking {
        prefs.setFuelLowFraction(0.5)
        run()
        assertThat(notifier.fuelLows).isEmpty() // setting is off
        prefs.setFuelLowOn(true)
        run(); run()
        assertThat(notifier.fuelLows).hasSize(1)
        assertThat(notifier.fuelLows.single()).isGreaterThan(0.0)
        assertThat(prefs.data.first().fuelLowSent).isTrue()
    }

    @Test
    fun fuelLowNotSentAboveThreshold(): Unit = runBlocking {
        prefs.setFuelLowOn(true) // default 15 %, the fixture tank is about 30 % full
        run()
        assertThat(notifier.fuelLows).isEmpty()
    }

    @Test
    fun soonReminderNotifiesOnceAndSetsFlag(): Unit = runBlocking {
        repo.saveReminder(oil().copy(intervalKm = 1000.0)) // 120 km left
        run(); run()
        assertThat(notifier.reminders.map { it.second }).containsExactly(DueState.SOON)
        assertThat(oil().notifiedSoon).isTrue()
        assertThat(oil().notifiedDue).isFalse()
    }

    @Test
    fun dueReminderNotifiesOnceAndSetsFlag(): Unit = runBlocking {
        repo.saveReminder(oil().copy(intervalKm = 800.0, notifiedSoon = true)) // 80 km over
        run(); run()
        assertThat(notifier.reminders.map { it.second }).containsExactly(DueState.DUE)
        assertThat(oil().notifiedDue).isTrue()
    }

    @Test
    fun snoozedReminderIsNotNotified(): Unit = runBlocking {
        repo.saveReminder(oil().copy(intervalKm = 800.0, snoozedUntil = LocalDate.of(2026, 12, 23)))
        run()
        assertThat(notifier.reminders).isEmpty()
    }

    @Test
    fun remindersOfEveryActiveVehicleAreChecked(): Unit = runBlocking {
        val other = repo.saveVehicle(Vehicle(0, "Other", VehicleType.MOTORBIKE, 10.0, null))
        repo.ensureBuiltInReminders(other)
        repo.saveCost(Cost(0, other, LocalDate.of(2026, 12, 1), 1, null, 10.0, 5000.0, null, null, null))
        val r = repo.reminders(other).first().first { it.kind == ReminderKind.SERVICE }
        repo.saveReminder(r.copy(lastDoneOdometerKm = 5000.0, lastDoneDate = LocalDate.of(2026, 12, 1))) // not yet due
        val archived = repo.saveVehicle(Vehicle(0, "Old", VehicleType.MOTORBIKE, 10.0, null, archived = true))
        repo.ensureBuiltInReminders(archived)
        repo.reminders(archived).first().first { it.kind == ReminderKind.SERVICE }
            .let { repo.saveReminder(it.copy(lastDoneOdometerKm = 0.0, lastDoneDate = LocalDate.of(2020, 1, 1))) }
        repo.saveReminder(oil().copy(intervalKm = 800.0))
        run()
        assertThat(notifier.reminders.map { it.first.vehicleId }).containsExactly(vehicleId)
    }
}
