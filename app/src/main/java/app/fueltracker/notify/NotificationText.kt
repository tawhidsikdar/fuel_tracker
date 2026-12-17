package app.fueltracker.notify

import app.fueltracker.core.calc.ReminderState
import app.fueltracker.data.DistanceUnit
import app.fueltracker.ui.common.Format

/** The wording of every notification. Distances are in km. */
object NotificationText {
    private fun km(v: Double) = Format.distance(v, DistanceUnit.KM)

    fun refuel(drivenKm: Double) = "You've ridden ${km(drivenKm)} km since refuelling."

    fun fuelLow(rangeKm: Double) = "Fuel is getting low — about ${km(rangeKm)} km left."

    fun reminderSoon(name: String, state: ReminderState): String {
        val parts = listOfNotNull(
            state.kmLeft?.let { "${km(it)} km" },
            state.daysLeft?.let { if (it == 1L) "1 day" else "$it days" },
        )
        return if (parts.isEmpty()) "$name due soon" else "$name due soon — ${parts.joinToString(" or ")} left"
    }

    fun rideConfirm(rideKm: Double, vehicleName: String) = "Rode ${km(rideKm)} km. Was this on $vehicleName?"

    const val TRACKING = "Tracking ride distance"

    const val PERMISSION_LOST = "Rides are no longer tracked, so distance is estimated. Tap to fix the permissions in Settings."

    fun reminderDue(name: String) = "$name is due now"
}
