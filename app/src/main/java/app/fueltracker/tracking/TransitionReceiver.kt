package app.fueltracker.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.fueltracker.FuelTrackerApp
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/**
 * Activity transitions from Play Services. Activity-recognition transition broadcasts let the app start a
 * foreground service from the background (an Android 12+ exemption), and background location is granted.
 */
class TransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        // Every event, oldest first: a motorbike can flip between IN_VEHICLE and ON_BICYCLE within one result.
        val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
            .sortedBy { it.elapsedRealTimeNanos }
            .mapNotNull { e ->
                val kind = when (e.activityType) {
                    DetectedActivity.IN_VEHICLE -> ActivityKind.VEHICLE
                    DetectedActivity.ON_BICYCLE -> ActivityKind.BICYCLE
                    else -> return@mapNotNull null
                }
                kind to (e.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER)
            }
        if (events.isEmpty()) return
        val app = context.applicationContext as FuelTrackerApp
        goAsyncWork(app) { events.forEach { (kind, enter) -> app.container.tracking.onTransition(kind, enter) } }
    }
}
