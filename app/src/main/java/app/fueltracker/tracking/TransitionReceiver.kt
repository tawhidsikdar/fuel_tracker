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
        val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
            .filter { it.activityType == DetectedActivity.IN_VEHICLE || it.activityType == DetectedActivity.ON_BICYCLE }
        val last = events.maxByOrNull { it.elapsedRealTimeNanos } ?: return
        val enter = last.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
        val app = context.applicationContext as FuelTrackerApp
        goAsyncWork(app) { app.container.tracking.onTransition(enter) }
    }
}
