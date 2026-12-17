package app.fueltracker.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.fueltracker.MainActivity
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.Ride

/** Everything the app tells the rider in the notification shade. */
interface Notifier {
    fun refuel(drivenKm: Double)
    fun fuelLow(rangeKm: Double)
    fun reminder(r: Reminder, state: ReminderState)
    fun rideConfirm(ride: Ride)
    fun permissionLost()
}

object Channels {
    const val ALERTS = "alerts"
    const val REMINDERS = "reminders"
    const val TRACKING = "tracking"
}

/** Stable ids: a repeat of the same notification replaces the earlier one instead of stacking. */
internal object NotificationIds {
    const val REFUEL = 1001
    const val FUEL_LOW = 1002
    const val RIDE_CONFIRM = 1003
    const val PERMISSION_LOST = 1004
    private const val REMINDER_BASE = 100_000
    fun reminder(id: Long) = REMINDER_BASE + (id % 1_000_000).toInt()
}

class AndroidNotifier(private val context: Context) : Notifier {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(Channels.ALERTS, "Alerts", NotificationManager.IMPORTANCE_DEFAULT))
            manager.createNotificationChannel(NotificationChannel(Channels.REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
            manager.createNotificationChannel(NotificationChannel(Channels.TRACKING, "Ride tracking", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun refuel(drivenKm: Double) =
        post(NotificationIds.REFUEL, Channels.ALERTS, "Time to refuel", NotificationText.refuel(drivenKm))

    override fun fuelLow(rangeKm: Double) =
        post(NotificationIds.FUEL_LOW, Channels.ALERTS, "Fuel is low", NotificationText.fuelLow(rangeKm))

    override fun reminder(r: Reminder, state: ReminderState) {
        val text = if (state.state == DueState.DUE) NotificationText.reminderDue(r.name) else NotificationText.reminderSoon(r.name, state)
        post(NotificationIds.reminder(r.id), Channels.REMINDERS, r.name, text)
    }

    override fun rideConfirm(ride: Ride) = post(
        NotificationIds.RIDE_CONFIRM, Channels.TRACKING, "Ride finished", NotificationText.rideConfirm(ride.km),
    )

    override fun permissionLost() = post(
        NotificationIds.PERMISSION_LOST, Channels.TRACKING, "Ride tracking paused",
        "Location permission was removed, so rides are no longer tracked.",
    )

    private fun canPost(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun post(id: Int, channel: String, title: String, text: String) {
        if (!canPost()) return
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(context, channel) else Notification.Builder(context)
        val n = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call: nothing to send.
        }
    }
}
