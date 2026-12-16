package app.fueltracker.core.calc

import app.fueltracker.core.model.Reminder

object Alerts {
    fun shouldSendRefuel(
        drivenKm: Double?,
        thresholdKm: Double,
        lastFillUpId: Long?,
        alertSentForFillUpId: Long?,
    ): Boolean = drivenKm != null && drivenKm >= thresholdKm &&
        lastFillUpId != null && alertSentForFillUpId != lastFillUpId

    fun shouldSendFuelLow(fraction: Double?, thresholdFraction: Double, alreadySent: Boolean): Boolean =
        fraction != null && fraction < thresholdFraction && !alreadySent

    /** The state to notify about, or null when nothing new should be sent. */
    fun reminderNotification(state: DueState, r: Reminder): DueState? = when {
        state == DueState.SOON && !r.notifiedSoon -> DueState.SOON
        state == DueState.DUE && !r.notifiedDue -> DueState.DUE
        else -> null
    }
}
