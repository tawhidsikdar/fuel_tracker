package app.fueltracker.tracking

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import app.fueltracker.FuelTrackerApp
import app.fueltracker.MainActivity
import app.fueltracker.core.tracking.LocationFix
import app.fueltracker.notify.Channels
import app.fueltracker.notify.NotificationIds
import app.fueltracker.notify.NotificationText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * Tracks one ride's GPS distance as a foreground service of type location (§7). START_AUTO and START_MANUAL begin
 * a ride, STOP ends it; it also ends by itself after 5 minutes without movement. Everything after the
 * foreground call runs on one background thread, so the ride state needs no locking.
 */
class RideTrackingService : Service() {
    private val container get() = (application as FuelTrackerApp).container

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    private var session: RideSession? = null
    private var source: LocationSource? = null
    private var ticker: Job? = null

    @Volatile private var latestStartId = 0
    @Volatile private var destroyed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (val action = intent?.action) {
            ACTION_START_AUTO, ACTION_START_MANUAL -> {
                // Must happen at once: the service was started with startForegroundService.
                if (enterForeground()) scope.launch { begin(auto = action == ACTION_START_AUTO) }
            }
            ACTION_STOP -> scope.launch { end() }
            else -> scope.launch { if (session == null) finish() }
        }
        return START_NOT_STICKY
    }

    private fun enterForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NotificationIds.TRACKING, trackingNotification(), type)
        true
    } catch (e: RuntimeException) {
        // ForegroundServiceStartNotAllowedException (an IllegalStateException) or a SecurityException when a
        // location permission is gone: fall back to estimating.
        Log.w(TAG, "Could not enter the foreground", e)
        scope.launch {
            container.tracking.onPermissionLost()
            finish()
        }
        false
    }

    private suspend fun begin(auto: Boolean) {
        if (session != null) return // already riding
        if (!container.permissions.trackingPermissionsGranted()) {
            container.tracking.onPermissionLost()
            finish()
            return
        }
        val clock = container.clock
        val s = RideSession(auto, clock.instant())
        session = s
        activeState.value = ActiveRide(auto, s.start)
        val src = container.locationSource
        source = src
        try {
            src.start { fix -> scope.launch { onFix(fix) } }
        } catch (e: SecurityException) {
            Log.w(TAG, "Location updates refused", e)
            session = null
            source = null
            activeState.value = null
            container.tracking.onPermissionLost()
            finish()
            return
        }
        // Fixes may stop coming altogether (no signal); this still ends the ride.
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                if (session?.stationary(clock.instant()) == true) end()
            }
        }
    }

    private suspend fun onFix(fix: LocationFix) {
        val s = session ?: return
        s.add(fix)
        if (s.stationary(fix.time)) end()
    }

    private suspend fun end() {
        val s = session
        if (s == null) {
            finish()
            return
        }
        session = null
        ticker?.cancel()
        ticker = null
        source?.stop()
        source = null
        activeState.value = null
        val endTime = container.clock.instant()
        withContext(NonCancellable) { save(s, endTime) }
        finish()
    }

    private suspend fun save(s: RideSession, endTime: Instant) {
        val c = container
        try {
            RideActions.record(c.repository, c.prefs, c.notifier, c.clock, s.auto, s.start, endTime, s.km)
        } catch (e: Exception) {
            Log.e(TAG, "Could not save the ride", e)
        }
    }

    private fun finish() {
        if (destroyed) return // a save that outlived the service: nothing left to stop
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(latestStartId)
    }

    override fun onDestroy() {
        destroyed = true
        // Stopped by the system mid-ride: keep the distance so far.
        val s = session
        session = null
        ticker?.cancel()
        source?.stop()
        source = null
        if (s != null) {
            activeState.value = null
            val endTime = container.clock.instant()
            (application as FuelTrackerApp).appScope.launch { save(s, endTime) }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun trackingNotification(): Notification {
        Channels.ensure(this)
        val stop = PendingIntent.getService(
            this, 0, intent(this, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, NotificationIds.TRACKING,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, Channels.TRACKING)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(NotificationText.TRACKING)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val TAG = "RideTrackingService"
        private const val TICK_MS = 30_000L

        const val ACTION_START_AUTO = "app.fueltracker.action.START_AUTO"
        const val ACTION_START_MANUAL = "app.fueltracker.action.START_MANUAL"
        const val ACTION_STOP = "app.fueltracker.action.STOP"

        internal val activeState = MutableStateFlow<ActiveRide?>(null)

        /** The ride being tracked in this process, or null. */
        val active: StateFlow<ActiveRide?> = activeState

        fun intent(context: Context, action: String): Intent =
            Intent(context, RideTrackingService::class.java).setAction(action)
    }
}
