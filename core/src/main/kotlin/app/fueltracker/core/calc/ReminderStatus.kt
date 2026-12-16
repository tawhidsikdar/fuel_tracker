package app.fueltracker.core.calc

import app.fueltracker.core.model.Reminder
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class DueState { OK, SOON, DUE }

enum class Lead { KM, DAYS }

data class ReminderState(val kmLeft: Double?, val daysLeft: Long?, val lead: Lead, val state: DueState)

object ReminderStatus {
    fun of(r: Reminder, odoKm: Double?, today: LocalDate, avgDailyKm: Double?): ReminderState {
        val lastKm = r.lastDoneOdometerKm
        val every = r.intervalKm
        val kmLeft = if (lastKm != null && every != null && odoKm != null) lastKm + every - odoKm else null
        val dueDate = r.lastDoneDate?.let { d -> r.intervalMonths?.let { d.plusMonths(it.toLong()) } }
        val daysLeft = dueDate?.let { ChronoUnit.DAYS.between(today, it) }

        val lead = when {
            kmLeft != null && daysLeft != null ->
                if (avgDailyKm != null && avgDailyKm > 0.0 && kmLeft / avgDailyKm >= daysLeft) Lead.DAYS else Lead.KM
            daysLeft != null -> Lead.DAYS
            else -> Lead.KM
        }

        val snoozed = r.snoozedUntil != null && today < r.snoozedUntil
        val state = when {
            snoozed -> DueState.OK
            (kmLeft != null && kmLeft <= 0.0) || (daysLeft != null && daysLeft <= 0L) -> DueState.DUE
            (kmLeft != null && kmLeft <= r.soonKm) || (daysLeft != null && daysLeft <= r.soonDays) -> DueState.SOON
            else -> DueState.OK
        }
        return ReminderState(kmLeft, daysLeft, lead, state)
    }
}
