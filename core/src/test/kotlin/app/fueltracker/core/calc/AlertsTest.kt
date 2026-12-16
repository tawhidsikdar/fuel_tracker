package app.fueltracker.core.calc

import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AlertsTest {
    @Test fun refuelAtThreshold() {
        assertThat(Alerts.shouldSendRefuel(500.0, 500.0, 7L, null)).isTrue()
        assertThat(Alerts.shouldSendRefuel(499.9, 500.0, 7L, null)).isFalse()
    }

    @Test fun refuelNotRepeatedForSameFillUp() {
        assertThat(Alerts.shouldSendRefuel(600.0, 500.0, 7L, 7L)).isFalse()
        assertThat(Alerts.shouldSendRefuel(600.0, 500.0, 8L, 7L)).isTrue()
        assertThat(Alerts.shouldSendRefuel(100.0, 500.0, 8L, 7L)).isFalse()
    }

    @Test fun refuelNeedsDataAndFillUp() {
        assertThat(Alerts.shouldSendRefuel(null, 500.0, 7L, null)).isFalse()
        assertThat(Alerts.shouldSendRefuel(600.0, 500.0, null, null)).isFalse()
    }

    @Test fun fuelLow() {
        assertThat(Alerts.shouldSendFuelLow(0.10, 0.15, false)).isTrue()
        assertThat(Alerts.shouldSendFuelLow(0.15, 0.15, false)).isFalse()
        assertThat(Alerts.shouldSendFuelLow(0.10, 0.15, true)).isFalse()
        assertThat(Alerts.shouldSendFuelLow(null, 0.15, false)).isFalse()
    }

    private val r = Reminder(
        id = 1, vehicleId = 1, kind = ReminderKind.OIL_CHANGE, name = "Oil",
        intervalKm = 3000.0, intervalMonths = null, lastDoneOdometerKm = 0.0, lastDoneDate = null,
    )

    @Test fun reminderNotification() {
        assertThat(Alerts.reminderNotification(DueState.SOON, r)).isEqualTo(DueState.SOON)
        assertThat(Alerts.reminderNotification(DueState.DUE, r)).isEqualTo(DueState.DUE)
        assertThat(Alerts.reminderNotification(DueState.SOON, r.copy(notifiedSoon = true))).isNull()
        assertThat(Alerts.reminderNotification(DueState.DUE, r.copy(notifiedDue = true))).isNull()
        assertThat(Alerts.reminderNotification(DueState.DUE, r.copy(notifiedSoon = true)))
            .isEqualTo(DueState.DUE)
        assertThat(Alerts.reminderNotification(DueState.OK, r)).isNull()
    }
}
