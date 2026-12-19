package app.fueltracker.tracking

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import app.fueltracker.AppContainer
import app.fueltracker.core.model.TrackingPeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the tracking state consistent (§7): while tracking is on and permitted, transitions are registered
 * and one [TrackingPeriod] is open. When it is switched off, or a permission is missing, the period is closed
 * and the app estimates instead. Reads its collaborators from [c] on each call, so tests can swap them.
 */
class TrackingController(private val context: Context, private val c: AppContainer) {
    private val lock = Mutex()

    /** Seam for tests: how the ride service is started. */
    internal var startForegroundService: (Context, Intent) -> Unit = { ctx, i -> ContextCompat.startForegroundService(ctx, i) }

    private fun now() = c.clock.instant()

    /** On app start, after boot or an update, after onboarding and in the daily check. */
    /**
     * [freshRegistration] after a reboot, an app update or switching tracking on: the old registration is gone,
     * so the stored entered types are stale; Activity Recognition reports the current state again.
     */
    suspend fun reconcile(freshRegistration: Boolean = false) = lock.withLock { reconcileLocked(freshRegistration) }

    private suspend fun reconcileLocked(freshRegistration: Boolean) {
        val p = c.prefs.data.first()
        if (!p.trackingEnabled) return
        if (!c.permissions.trackingPermissionsGranted()) {
            permissionLostLocked()
            return
        }
        if (freshRegistration) forgetEnteredActivities()
        c.transitions.register(onFailure = ::registrationFailed)
        if (c.repository.trackingPeriods().first().none { it.end == null }) {
            c.repository.saveTrackingPeriod(TrackingPeriod(now(), null))
        }
        if (p.permissionLostNotified) c.prefs.setPermissionLostNotified(false)
    }

    /** Work started by a failure callback; it outlives the caller. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Activity Recognition refused the registration: no rides will be detected, so the open tracking period is
     * closed and the days ahead are estimated from the average (§6.4) instead of counted as tracked with no rides.
     * Waits for [lock], so a period opened by the reconcile that asked is closed after it. The next reconcile
     * (app start, daily check) tries again and opens a new period.
     */
    private fun registrationFailed() {
        scope.launch {
            lock.withLock {
                if (c.prefs.data.first().trackingEnabled) c.repository.closeOpenTrackingPeriod(now())
            }
        }
    }

    /** The Settings switch. Returns false, changing nothing, when switching on without the permissions. */
    suspend fun setEnabled(on: Boolean): Boolean = lock.withLock {
        if (on) {
            if (!c.permissions.trackingPermissionsGranted()) return@withLock false
            c.prefs.setTrackingEnabled(true)
            reconcileLocked(freshRegistration = true)
        } else {
            c.prefs.setTrackingEnabled(false)
            c.transitions.unregister()
            forgetEnteredActivities()
            stopRide()
            c.repository.closeOpenTrackingPeriod(now())
        }
        true
    }

    /** Falls back to estimating, and says so once until the permissions are granted again. */
    suspend fun onPermissionLost() = lock.withLock { permissionLostLocked() }

    private suspend fun permissionLostLocked() {
        c.repository.closeOpenTrackingPeriod(now())
        forgetEnteredActivities() // transitions no longer arrive

        val p = c.prefs.data.first()
        if (p.trackingEnabled && !p.permissionLostNotified) {
            c.notifier.permissionLost()
            c.prefs.setPermissionLostNotified(true)
        }
    }

    private val transitionLock = Mutex()

    /** A start sent to the service that it has not yet turned into a ride (null when none is pending). */
    @Volatile private var requested: ActiveRide? = null

    /** Whether Activity Recognition still says we are in a vehicle or on a (motor)bike. */
    /** Whether Activity Recognition still says we are in a vehicle or on a (motor)bike (stored, see Prefs). */
    suspend fun ridingDetected(): Boolean = c.prefs.data.first().enteredActivities.isNotEmpty()

    private suspend fun forgetEnteredActivities() { c.prefs.updateEnteredActivities { emptySet() } }

    /**
     * One activity transition (§7). Motorbikes flip between IN_VEHICLE and ON_BICYCLE, so the entered types are
     * tracked: ENTER of either starts an automatic ride unless one is running or starting, and an automatic ride
     * ends only when neither type is still entered. Events are applied in the order given.
     */
    suspend fun onTransition(kind: ActivityKind, enter: Boolean) = transitionLock.withLock {
        val entered = c.prefs.updateEnteredActivities { if (enter) it + kind.name else it - kind.name }
        if (!c.prefs.data.first().trackingEnabled) return@withLock
        val ride = RideTrackingService.active.value ?: requested
        if (enter) {
            if (ride == null) startRide(auto = true)
        } else if (entered.isEmpty() && ride?.auto == true) {
            stopRide()
        }
    }

    /** "Start ride now". Only while tracking is on, so the ride falls inside a tracking period. */
    suspend fun startManualRide(): Boolean {
        if (!c.prefs.data.first().trackingEnabled) return false
        if (RideTrackingService.active.value != null || requested != null) return true
        return startRide(auto = false)
    }

    private suspend fun startRide(auto: Boolean): Boolean {
        if (!c.permissions.trackingPermissionsGranted()) {
            onPermissionLost()
            return false
        }
        val action = if (auto) RideTrackingService.ACTION_START_AUTO else RideTrackingService.ACTION_START_MANUAL
        return try {
            requested = ActiveRide(auto, now())
            startForegroundService(context, RideTrackingService.intent(context, action))
            true
        } catch (e: SecurityException) {
            // A permission the location service type needs is gone: estimate instead, and say so.
            requested = null
            Log.w(TAG, "Ride tracking not permitted", e)
            onPermissionLost()
            false
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException is one: the system refused this start, nothing is revoked.
            // Tracking stays on; this ride is missed and the next transition tries again.
            requested = null
            Log.w(TAG, "Ride tracking start refused", e)
            false
        }
    }

    /** The service took over a requested start, or gave it up. */
    internal fun startHandled() { requested = null }

    /**
     * Ends the running ride, if any; the service saves it. Also sent when a start was requested but the service
     * has not begun the ride yet: the service handles a STOP without a ride by just stopping.
     */
    fun stopRide() {
        if (RideTrackingService.active.value == null && requested == null) return
        requested = null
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

/** The Activity Recognition types that count as riding. */
enum class ActivityKind { VEHICLE, BICYCLE }
