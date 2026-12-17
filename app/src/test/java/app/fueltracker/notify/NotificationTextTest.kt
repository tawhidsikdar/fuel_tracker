package app.fueltracker.notify

import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.Lead
import app.fueltracker.core.calc.ReminderState
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NotificationTextTest {
    @Test fun refuel() = assertThat(NotificationText.refuel(500.0)).isEqualTo("You've ridden 500 km since refuelling.")

    @Test fun refuelGroupsThousands() = assertThat(NotificationText.refuel(1234.4)).isEqualTo("You've ridden 1,234 km since refuelling.")

    @Test fun fuelLow() = assertThat(NotificationText.fuelLow(87.6)).isEqualTo("Fuel is getting low — about 88 km left.")

    private fun state(km: Double?, days: Long?) = ReminderState(km, days, Lead.KM, DueState.SOON)

    @Test fun soonShowsBothParts() =
        assertThat(NotificationText.reminderSoon("Service", state(1180.0, 14))).isEqualTo("Service due soon — 1,180 km or 14 days left")

    @Test fun soonShowsOnlyApplicableParts() {
        assertThat(NotificationText.reminderSoon("Oil change", state(120.0, null))).isEqualTo("Oil change due soon — 120 km left")
        assertThat(NotificationText.reminderSoon("Chain", state(null, 1))).isEqualTo("Chain due soon — 1 day left")
    }

    @Test fun due() = assertThat(NotificationText.reminderDue("Oil change")).isEqualTo("Oil change is due now")

    @Test fun rideConfirmNamesTheDistanceAndVehicle() =
        assertThat(NotificationText.rideConfirm(23.4, "My bike")).isEqualTo("Rode 23 km. Was this on My bike?")
}
