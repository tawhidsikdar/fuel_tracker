package app.fueltracker.notify

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.home.HomeFixture
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
        assertThat(notifier.refuels.single()).isEqualTo(300.0) // the configured km, not the driven km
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
        assertThat(prefs.data.first().fuelLowSentForFillUpId).isEqualTo(lastFillUpId)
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

    @Test
    fun editingAnOldFillUpDoesNotRepeatAlerts(): Unit = runBlocking {
        prefs.setRefuelAlertKm(300.0); prefs.setFuelLowOn(true); prefs.setFuelLowFraction(0.5)
        run()
        assertThat(notifier.refuels).hasSize(1)
        assertThat(notifier.fuelLows).hasSize(1)
        val old = repo.fillUps(vehicleId).first().first { it.id != lastFillUpId }
        repo.saveFillUp(old.copy(note = "edited"))
        run()
        assertThat(notifier.refuels).hasSize(1)
        assertThat(notifier.fuelLows).hasSize(1)
    }

    @Test
    fun aNewFillUpRearmsTheAlerts(): Unit = runBlocking {
        prefs.setRefuelAlertKm(0.0); prefs.setFuelLowOn(true); prefs.setFuelLowFraction(1.01)
        run()
        assertThat(notifier.refuels).hasSize(1)
        assertThat(notifier.fuelLows).hasSize(1)
        repo.saveFillUp(FillUp(0, vehicleId, LocalDateTime.of(2026, 12, 16, 10, 0), 18000.0, 5.0, 100.0, 500.0, true, false, null, null))
        run()
        assertThat(notifier.refuels).hasSize(2)
        assertThat(notifier.fuelLows).hasSize(2)
    }

    @Test
    fun concurrentRunsCreateOneCopyAndOneNotificationOfEachKind(): Unit = runBlocking {
        val slow = object : Notifier by notifier {
            override fun refuel(alertKm: Double) { Thread.sleep(300); notifier.refuel(alertKm) }
        }
        repo.saveCost(Cost(0, vehicleId, LocalDate.of(2026, 10, 16), 1, "Insurance", 40.0, null, null, 1, null))
        prefs.setRefuelAlertKm(300.0); prefs.setFuelLowOn(true); prefs.setFuelLowFraction(0.5)
        repo.saveReminder(oil().copy(intervalKm = 1000.0))
        listOf(
            async(Dispatchers.Default) { Checks.runAll(repo, prefs, slow, clock) },
            async(Dispatchers.Default) { Checks.runAll(repo, prefs, slow, clock) },
        ).awaitAll()
        assertThat(repo.costs(vehicleId).first().count { it.repeatOriginId != null }).isEqualTo(2)
        assertThat(notifier.refuels).hasSize(1)
        assertThat(notifier.fuelLows).hasSize(1)
        assertThat(notifier.reminders).hasSize(1)
    }

    // --- Repeating costs never resurrect or duplicate (final review I1) ---

    private suspend fun monthlyInsurance(): Long =
        repo.saveCost(Cost(0, vehicleId, LocalDate.of(2026, 9, 16), 1, "Insurance", 40.0, null, null, 1, null))

    private suspend fun copies() = repo.costs(vehicleId).first().filter { it.repeatOriginId != null }

    @Test
    fun deletedCopyIsNotRegenerated(): Unit = runBlocking {
        monthlyInsurance()
        run()
        repo.deleteCost(copies().first { it.date == LocalDate.of(2026, 11, 16) }.id)
        run()
        assertThat(copies().map { it.date }).containsExactly(LocalDate.of(2026, 10, 16), LocalDate.of(2026, 12, 16))
    }

    @Test
    fun editedCopyDateDoesNotLeaveASlotToFill(): Unit = runBlocking {
        monthlyInsurance()
        run()
        val copy = copies().first { it.date == LocalDate.of(2026, 10, 16) }
        repo.saveCost(copy.copy(date = LocalDate.of(2026, 10, 20)))
        run()
        assertThat(copies().map { it.date })
            .containsExactly(LocalDate.of(2026, 10, 20), LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 16))
    }

    @Test
    fun editingTheOriginDateDoesNotStartANewSeries(): Unit = runBlocking {
        val id = monthlyInsurance()
        run()
        val origin = repo.costs(vehicleId).first().single { it.id == id }
        assertThat(origin.repeatGeneratedThrough).isEqualTo(LocalDate.of(2026, 12, 16))
        repo.saveCost(origin.copy(date = LocalDate.of(2026, 6, 2)))
        run()
        assertThat(copies()).hasSize(3)
    }

    // --- M2: tracking periods only for the tracked vehicle ---

    @Test
    fun anUntrackedVehicleIsEstimatedFromItsAverageEveryDay(): Unit = runBlocking {
        // The fixture's tracking period is open since 1 Nov, for the tracked bike. A second vehicle, not tracked,
        // was read at 1,000 km on 1 Dec and 1,100 km on 11 Dec (10 km a day): on 16 Dec it is about 1,140 km.
        val car = repo.saveVehicle(Vehicle(0, "Car", VehicleType.CAR, 40.0, null))
        prefs.setTrackedVehicleId(vehicleId)
        repo.saveCost(Cost(0, car, LocalDate.of(2026, 12, 1), 1, null, 1.0, 1000.0, null, null, null))
        repo.saveCost(Cost(0, car, LocalDate.of(2026, 12, 11), 1, null, 1.0, 1100.0, null, null, null))
        repo.ensureBuiltInReminders(car)
        val service = repo.reminders(car).first().first { it.kind == ReminderKind.SERVICE }
        // Due at 1,420 km; soon from 1,120. Only the off-day estimate (1,140) makes it "soon".
        repo.saveReminder(service.copy(intervalKm = 420.0, intervalMonths = null, lastDoneOdometerKm = 1000.0, lastDoneDate = LocalDate.of(2026, 12, 1)))
        run()
        assertThat(notifier.reminders.filter { it.first.vehicleId == car }.map { it.second }).containsExactly(DueState.SOON)
    }

    // --- M3: targeted flag writes ---

    @Test
    fun aReminderEditMadeWhileNotifyingIsNotOverwritten(): Unit = runBlocking {
        repo.saveReminder(oil().copy(intervalKm = 1000.0)) // 120 km left: soon
        val editing = object : Notifier by notifier {
            override fun reminder(r: app.fueltracker.core.model.Reminder, state: app.fueltracker.core.calc.ReminderState) {
                notifier.reminder(r, state)
                runBlocking { repo.saveReminder(oil().copy(name = "Engine oil", intervalKm = 1200.0)) } // the owner edits it meanwhile
            }
        }
        Checks.runAll(repo, prefs, editing, clock)
        assertThat(oil().name).isEqualTo("Engine oil")
        assertThat(oil().intervalKm).isEqualTo(1200.0)
        assertThat(oil().notifiedSoon).isTrue()
    }

    @Test
    fun checksWaitForTheDataWriteLock(): Unit = runBlocking {
        prefs.setRefuelAlertKm(300.0)
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val holder = async(Dispatchers.Default) { app.fueltracker.data.DataWriteLock.withLock { release.await() } }
        kotlinx.coroutines.delay(100)
        val checks = async(Dispatchers.Default) { run() }
        kotlinx.coroutines.delay(300)
        assertThat(checks.isCompleted).isFalse()
        assertThat(notifier.refuels).isEmpty()
        release.complete(Unit)
        holder.await(); checks.await()
        assertThat(notifier.refuels).hasSize(1)
    }

    // --- M4: a stale refuel notification is removed ---

    @Test
    fun raisingTheAlertDistancePastTheRiddenDistanceRemovesTheNotification(): Unit = runBlocking {
        prefs.setRefuelAlertKm(300.0)
        run()
        assertThat(notifier.refuels).hasSize(1)
        assertThat(notifier.cancelledRefuels).isEqualTo(0)
        prefs.setRefuelAlertKm(500.0)
        run()
        assertThat(notifier.cancelledRefuels).isGreaterThan(0)
        assertThat(notifier.refuels).hasSize(1)
    }

    @Test
    fun switchingTheAlertOffRemovesTheNotification(): Unit = runBlocking {
        prefs.setRefuelAlertKm(300.0)
        run()
        prefs.setRefuelAlertOn(false)
        run()
        assertThat(notifier.cancelledRefuels).isGreaterThan(0)
    }
}
