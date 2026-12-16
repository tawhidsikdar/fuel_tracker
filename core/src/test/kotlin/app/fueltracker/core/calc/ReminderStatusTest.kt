package app.fueltracker.core.calc

import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class ReminderStatusTest {
    private val today = LocalDate.of(2026, 12, 16)

    private val service = Reminder(
        id = 1, vehicleId = 1, kind = ReminderKind.SERVICE, name = "Service",
        intervalKm = 3000.0, intervalMonths = 3,
        lastDoneOdometerKm = 17000.0, lastDoneDate = LocalDate.of(2026, 11, 1),
    )

    @Test fun daysLeadWhenDateComesFirst() {
        val s = ReminderStatus.of(service, 17500.0, today, 34.0)
        assertThat(s.kmLeft).isWithin(1e-9).of(2500.0)
        assertThat(s.daysLeft).isEqualTo(47L)
        assertThat(s.lead).isEqualTo(Lead.DAYS)
        assertThat(s.state).isEqualTo(DueState.OK)
    }

    @Test fun kmLeadWhenKmComesFirst() {
        val s = ReminderStatus.of(service, 17500.0, today, 100.0)
        assertThat(s.lead).isEqualTo(Lead.KM)
    }

    @Test fun soonByKm() {
        val s = ReminderStatus.of(service, 19750.0, today, 34.0)
        assertThat(s.kmLeft).isWithin(1e-9).of(250.0)
        assertThat(s.state).isEqualTo(DueState.SOON)
    }

    @Test fun soonByDaysWhileKmLeads() {
        val r = service.copy(lastDoneDate = LocalDate.of(2026, 9, 20)) // due 2026-12-20, 4 days
        val s = ReminderStatus.of(r, 17100.0, today, 1000.0)
        assertThat(s.lead).isEqualTo(Lead.KM)
        assertThat(s.state).isEqualTo(DueState.SOON)
    }

    @Test fun dueByKm() {
        assertThat(ReminderStatus.of(service, 20000.0, today, 34.0).state).isEqualTo(DueState.DUE)
        assertThat(ReminderStatus.of(service, 20100.0, today, 34.0).state).isEqualTo(DueState.DUE)
    }

    @Test fun dueByDaysEvenWithKmRemaining() {
        val r = service.copy(lastDoneDate = LocalDate.of(2026, 9, 16)) // due today
        val s = ReminderStatus.of(r, 17100.0, today, 1000.0)
        assertThat(s.daysLeft).isEqualTo(0L)
        assertThat(s.lead).isEqualTo(Lead.DAYS)
        assertThat(s.state).isEqualTo(DueState.DUE)
    }

    @Test fun nullAverageWithBothIntervalsLeadsKm() {
        assertThat(ReminderStatus.of(service, 17500.0, today, null).lead).isEqualTo(Lead.KM)
        assertThat(ReminderStatus.of(service, 17500.0, today, 0.0).lead).isEqualTo(Lead.KM)
    }

    @Test fun onlyMonthsLeadsDays() {
        val r = service.copy(intervalKm = null)
        val s = ReminderStatus.of(r, 17500.0, today, 34.0)
        assertThat(s.kmLeft).isNull()
        assertThat(s.lead).isEqualTo(Lead.DAYS)
    }

    @Test fun onlyKmLeadsKmAndUnknownOdometerGivesNullKm() {
        val r = service.copy(intervalMonths = null)
        val s = ReminderStatus.of(r, 17500.0, today, 34.0)
        assertThat(s.daysLeft).isNull()
        assertThat(s.lead).isEqualTo(Lead.KM)
        assertThat(ReminderStatus.of(r, null, today, 34.0).kmLeft).isNull()
    }

    @Test fun neitherLeadsKmAndIsOk() {
        val r = service.copy(intervalKm = null, intervalMonths = null)
        val s = ReminderStatus.of(r, 17500.0, today, 34.0)
        assertThat(s.lead).isEqualTo(Lead.KM)
        assertThat(s.state).isEqualTo(DueState.OK)
    }

    @Test fun snoozeHidesStateUntilDate() {
        val r = service.copy(snoozedUntil = today.plusDays(1))
        val s = ReminderStatus.of(r, 20500.0, today, 34.0)
        assertThat(s.state).isEqualTo(DueState.OK)
        assertThat(s.kmLeft).isWithin(1e-9).of(-500.0)
        assertThat(ReminderStatus.of(r.copy(snoozedUntil = today), 20500.0, today, 34.0).state)
            .isEqualTo(DueState.DUE)
    }
}
