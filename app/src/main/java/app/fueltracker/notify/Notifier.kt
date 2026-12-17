package app.fueltracker.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.fueltracker.MainActivity
import app.fueltracker.tracking.RideConfirmReceiver
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.Ride

/** Everything the app tells the rider in the notification shade. */
interface Notifier {
    fun refuel(alertKm: Double)
    fun fuelLow(rangeKm: Double)
    fun reminder(r: Reminder, state: ReminderState)
    /** Asks whether an automatically detected ride was on [vehicleName], with a "Not on bike" action. */
    fun rideConfirm(ride: Ride, vehicleName: String)
    fun permissionLost()
    fun cancelRefuel()
    fun cancelRideConfirm()
}

object Channels {
    const val ALERTS = "alerts"
    const val REMINDERS = "reminders"
    const val TRACKING = "tracking"
    /** Ride questions and tracking problems: they need to be seen, unlike the quiet tracking notification. */
    const val RIDES = "rides"

    /** Creates the app's channels; safe to call any number of times. */
    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(ALERTS, "Alerts", NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(TRACKING, "Ride tracking", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(RIDES, "Rides", NotificationManager.IMPORTANCE_DEFAULT))
    }
}

/** Stable ids: a repeat of the same notification replaces the earlier one instead of stacking. */
internal object NotificationIds {
    const val REFUEL = 1001
    const val FUEL_LOW = 1002
    const val RIDE_CONFIRM = 1003
    const val PERMISSION_LOST = 1004
    const val TRACKING = 1005
    private const val REMINDER_BASE = 100_000
    fun reminder(id: Long) = REMINDER_BASE + (id % 1_000_000).toInt()
}

class AndroidNotifier(private val context: Context) : Notifier {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        Channels.ensure(context)
    }

    override fun refuel(alertKm: Double) =
        post(NotificationIds.REFUEL, Channels.ALERTS, "Time to refuel", NotificationText.refuel(alertKm))

    override fun fuelLow(rangeKm: Double) =
        post(NotificationIds.FUEL_LOW, Channels.ALERTS, "Fuel is low", NotificationText.fuelLow(rangeKm))

    override fun reminder(r: Reminder, state: ReminderState) {
        val text = if (state.state == DueState.DUE) NotificationText.reminderDue(r.name) else NotificationText.reminderSoon(r.name, state)
        post(NotificationIds.reminder(r.id), Channels.REMINDERS, r.name, text)
    }

    override fun rideConfirm(ride: Ride, vehicleName: String) {
        val notOnBike = PendingIntent.getBroadcast(
            context, NotificationIds.RIDE_CONFIRM,
            Intent(context, RideConfirmReceiver::class.java)
                .setAction(RideConfirmReceiver.ACTION_NOT_ON_BIKE)
                .putExtra(RideConfirmReceiver.EXTRA_RIDE_ID, ride.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(
            NotificationIds.RIDE_CONFIRM, Channels.RIDES, "Ride recorded", NotificationText.rideConfirm(ride.km, vehicleName),
            Notification.Action.Builder(null, "Not on bike", notOnBike).build(),
        )
    }

    override fun permissionLost() = post(
        NotificationIds.PERMISSION_LOST, Channels.RIDES, "Ride tracking paused", NotificationText.PERMISSION_LOST,
        open = PendingIntent.getActivity(
            context, NotificationIds.PERMISSION_LOST,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )

    override fun cancelRefuel() = manager.cancel(NotificationIds.REFUEL)

    override fun cancelRideConfirm() = manager.cancel(NotificationIds.RIDE_CONFIRM)

    private fun canPost(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(id: Int): PendingIntent = PendingIntent.getActivity(
        context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(
        id: Int, channel: String, title: String, text: String,
        vararg actions: Notification.Action,
        open: PendingIntent = openApp(id),
    ) {
        if (!canPost()) return
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(context, channel) else Notification.Builder(context)
        actions.forEach { builder.addAction(it) }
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
