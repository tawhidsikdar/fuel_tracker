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
import java.time.Duration
import java.time.Instant

/**
 * Tracks one ride's GPS distance as a foreground service of type location (§7). START_AUTO and START_MANUAL begin
 * a ride, STOP ends it; it also ends by itself after a stretch without movement.
 *
 * Every state change (commands, fixes, the idle ticker, saving, onDestroy) runs on the main thread, so the ride
 * state is single-threaded and a command can never interleave with teardown. Saving suspends on Room's threads.
 */
class RideTrackingService : Service() {
    private val container get() = (application as FuelTrackerApp).container

    /** Parent of all the service's work; tests wait for it to have no children before the next test. */
    internal val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main)

    private var session: RideSession? = null
    private var source: LocationSource? = null
    private var ticker: Job? = null

    /** The newest command's id (main thread only). The service stops only on behalf of the newest command. */
    private var latestStartId = 0
    private var destroyed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (val action = intent?.action) {
            ACTION_START_AUTO, ACTION_START_MANUAL -> {
                // Must happen at once: the service was started with startForegroundService.
                if (enterForeground(startId)) scope.launch { begin(auto = action == ACTION_START_AUTO, startId) }
            }
            ACTION_STOP -> scope.launch { end(startId) }
            else -> finish(startId)
        }
        return START_NOT_STICKY
    }

    /**
     * Enters the foreground, or stops at once. If startForeground throws, ActivityManager has already cleared the
     * "must call startForeground" requirement for this start (it does so before checking the type and the
     * background-start rules), so stopping here does not trigger the "did not call startForeground" crash.
     * Only a SecurityException means a permission is gone; any other refusal is logged and the ride is missed.
     */
    private fun enterForeground(startId: Int): Boolean = try {
        startForeground(this, trackingNotification())
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "Location foreground service not permitted", e)
        container.tracking.startHandled()
        // On the app scope: finish() leads to onDestroy, which cancels this service's scope.
        (application as FuelTrackerApp).appScope.launch { container.tracking.onPermissionLost() }
        finish(startId)
        false
    } catch (e: RuntimeException) { // ForegroundServiceStartNotAllowedException and other refusals
        Log.w(TAG, "Could not enter the foreground", e)
        container.tracking.startHandled()
        finish(startId)
        false
    }

    private suspend fun begin(auto: Boolean, startId: Int) {
        container.tracking.startHandled()
        if (session != null) return // already riding
        if (!container.permissions.trackingPermissionsGranted()) {
            container.tracking.onPermissionLost()
            finish(startId)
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
            finish(startId)
            return
        }
        // Fixes may stop coming altogether (no signal); this still ends the ride.
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val current = session ?: break
                if (current.stationary(clock.instant(), idleFor(current))) end(latestStartId)
            }
        }
    }

    /** 10 minutes for an automatic ride the detector still reports (a traffic jam), else 5. */
    private suspend fun idleFor(s: RideSession): Duration =
        if (s.auto && container.tracking.ridingDetected()) RideSession.IDLE_DETECTED else RideSession.IDLE

    private suspend fun onFix(fix: LocationFix) {
        val s = session ?: return
        s.add(fix)
        if (s.stationary(fix.time, idleFor(s))) end(latestStartId)
    }

    /** Ends the ride (if any) on behalf of command [startId], saves it, then stops unless something newer came in. */
    private suspend fun end(startId: Int) {
        val s = session
        if (s == null) {
            finish(startId)
            return
        }
        session = null
        ticker?.cancel()
        ticker = null
        source?.stop()
        source = null
        activeState.value = null
        val endTime = container.clock.instant()
        // Also when the idle ticker ends the ride: it cancels itself above, so finish inside the same block.
        withContext(NonCancellable) {
            save(s, endTime)
            finish(startId)
        }
    }

    private suspend fun save(s: RideSession, endTime: Instant) {
        val c = container
        try {
            RideActions.record(c.repository, c.prefs, c.notifier, c.clock, s.auto, s.start, endTime, s.km)
        } catch (e: Exception) {
            Log.e(TAG, "Could not save the ride", e)
        }
    }

    /**
     * Leaves the foreground and stops, but only if command [startId] is still the newest and no ride is running:
     * a START that arrived while a ride was being saved keeps the service (and its new ride) alive.
     */
    private fun finish(startId: Int) {
        if (destroyed || session != null || startId != latestStartId) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(startId)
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

        internal val defaultStartForeground: (Service, Notification) -> Unit = { service, n ->
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(service, NotificationIds.TRACKING, n, type)
        }

        /** Seam for tests: how the service enters the foreground. */
        internal var startForeground: (Service, Notification) -> Unit = defaultStartForeground

        /** The ride being tracked in this process, or null. */
        val active: StateFlow<ActiveRide?> = activeState

        fun intent(context: Context, action: String): Intent =
            Intent(context, RideTrackingService::class.java).setAction(action)
    }
}
