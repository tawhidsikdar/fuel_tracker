package app.fueltracker.tracking

import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import app.fueltracker.AppContainer
import app.fueltracker.core.model.TrackingPeriod
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the tracking state consistent (§7): while tracking is on and permitted, transitions are registered
 * and one [TrackingPeriod] is open. When it is switched off, or a permission is missing, the period is closed
 * and the app estimates instead. Reads its collaborators from [c] on each call, so tests can swap them.
 */
class TrackingController(private val context: Context, private val c: AppContainer) {
    private val lock = Mutex()

    private fun now() = c.clock.instant()

    /** On app start, after boot or an update, after onboarding and in the daily check. */
    suspend fun reconcile() = lock.withLock { reconcileLocked() }

    private suspend fun reconcileLocked() {
        val p = c.prefs.data.first()
        if (!p.trackingEnabled) return
        if (!c.permissions.trackingPermissionsGranted()) {
            permissionLostLocked()
            return
        }
        c.transitions.register()
        if (c.repository.trackingPeriods().first().none { it.end == null }) {
            c.repository.saveTrackingPeriod(TrackingPeriod(now(), null))
        }
        if (p.permissionLostNotified) c.prefs.setPermissionLostNotified(false)
    }

    /** The Settings switch. Returns false, changing nothing, when switching on without the permissions. */
    suspend fun setEnabled(on: Boolean): Boolean = lock.withLock {
        if (on) {
            if (!c.permissions.trackingPermissionsGranted()) return@withLock false
            c.prefs.setTrackingEnabled(true)
            reconcileLocked()
        } else {
            c.prefs.setTrackingEnabled(false)
            c.transitions.unregister()
            stopRide()
            c.repository.closeOpenTrackingPeriod(now())
        }
        true
    }

    /** Falls back to estimating, and says so once until the permissions are granted again. */
    suspend fun onPermissionLost() = lock.withLock { permissionLostLocked() }

    private suspend fun permissionLostLocked() {
        c.repository.closeOpenTrackingPeriod(now())
        val p = c.prefs.data.first()
        if (p.trackingEnabled && !p.permissionLostNotified) {
            c.notifier.permissionLost()
            c.prefs.setPermissionLostNotified(true)
        }
    }

    /** An activity transition: ENTER starts an automatic ride unless one is running; EXIT ends only an automatic one. */
    suspend fun onTransition(enter: Boolean) {
        if (!c.prefs.data.first().trackingEnabled) return
        val active = RideTrackingService.active.value
        if (enter) {
            if (active == null) startRide(auto = true)
        } else if (active?.auto == true) {
            stopRide()
        }
    }

    /** "Start ride now". Only while tracking is on, so the ride falls inside a tracking period. */
    suspend fun startManualRide(): Boolean {
        if (!c.prefs.data.first().trackingEnabled) return false
        if (RideTrackingService.active.value != null) return true
        return startRide(auto = false)
    }

    private suspend fun startRide(auto: Boolean): Boolean {
        if (!c.permissions.trackingPermissionsGranted()) {
            onPermissionLost()
            return false
        }
        val action = if (auto) RideTrackingService.ACTION_START_AUTO else RideTrackingService.ACTION_START_MANUAL
        return try {
            ContextCompat.startForegroundService(context, RideTrackingService.intent(context, action))
            true
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException is one
            Log.w(TAG, "Could not start ride tracking", e)
            onPermissionLost()
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not start ride tracking", e)
            onPermissionLost()
            false
        }
    }

    /** Ends the running ride, if any; the service saves it. */
    fun stopRide() {
        if (RideTrackingService.active.value == null) return
        try {
            context.startService(RideTrackingService.intent(context, RideTrackingService.ACTION_STOP))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Could not stop ride tracking", e)
        }
    }

    private companion object {
        const val TAG = "TrackingController"
    }
}
