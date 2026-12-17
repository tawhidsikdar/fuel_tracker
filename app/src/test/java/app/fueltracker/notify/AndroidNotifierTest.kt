package app.fueltracker.notify

import android.app.Application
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
}
