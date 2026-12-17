package app.fueltracker.notify

import android.app.Application
import app.fueltracker.core.model.Ride
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidNotifierTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Test
    fun sendsNothingWithoutPermissionAndDoesNotCrash() {
        shadowOf(app).denyPermissions("android.permission.POST_NOTIFICATIONS")
        val n = AndroidNotifier(app)
        n.refuel(500.0); n.fuelLow(80.0); n.permissionLost()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun repeatsReplaceEachOtherAndTapOpensTheApp() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        val n = AndroidNotifier(app)
        n.refuel(500.0); n.refuel(600.0)
        val all = shadowOf(manager).allNotifications
        assertThat(all).hasSize(1)
        val notification = all.single()
        assertThat(notification.extras.getCharSequence("android.text").toString()).isEqualTo("You've ridden 600 km since refuelling.")
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertThat(intent.component?.className).isEqualTo("app.fueltracker.MainActivity")
        assertThat(manager.notificationChannels.map { it.id }).containsAtLeast("alerts", "reminders", "tracking")
    }

    @Test
    fun rideConfirmAsksWithANotOnBikeActionAndCancelsCleanly() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        val n = AndroidNotifier(app)
        val start = java.time.Instant.parse("2026-12-16T08:00:00Z")
        n.rideConfirm(Ride(42, 1, start, start.plusSeconds(3600), 23.4, true, true), "My bike")
        val notification = shadowOf(manager).allNotifications.single()
        assertThat(notification.extras.getCharSequence("android.text").toString()).isEqualTo("Rode 23 km. Was this on My bike?")
        // The question must be seen: a default-importance channel, not the quiet tracking one.
        assertThat(notification.channelId).isEqualTo("rides")
        assertThat(manager.getNotificationChannel("rides").importance).isEqualTo(android.app.NotificationManager.IMPORTANCE_DEFAULT)
        val action = notification.actions.single()
        assertThat(action.title.toString()).isEqualTo("Not on bike")
        val pending = shadowOf(action.actionIntent)
        assertThat(pending.isBroadcast).isTrue()
        assertThat(pending.flags and android.app.PendingIntent.FLAG_IMMUTABLE).isNotEqualTo(0)
        assertThat(pending.savedIntent.component?.className).isEqualTo("app.fueltracker.tracking.RideConfirmReceiver")
        assertThat(pending.savedIntent.action).isEqualTo("app.fueltracker.action.NOT_ON_BIKE")
        assertThat(pending.savedIntent.getLongExtra("rideId", -1)).isEqualTo(42L)

        n.refuel(500.0)
        n.cancelRideConfirm(); n.cancelRefuel()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun permissionLostIsPostedOnTheDefaultImportanceRidesChannel() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        AndroidNotifier(app).permissionLost()
        assertThat(shadowOf(manager).allNotifications.single().channelId).isEqualTo("rides")
    }
}
