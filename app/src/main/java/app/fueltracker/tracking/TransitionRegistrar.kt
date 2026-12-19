package app.fueltracker.tracking

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity

/** Registration for activity transitions, behind an interface so tests can fake it. */
interface TransitionRegistration {
    /** Asks for transition updates. [onFailure] runs if the request fails (now or later, on any thread). */
    fun register(onFailure: () -> Unit)
    fun unregister()
}

/** Activity Recognition Transition API: IN_VEHICLE and ON_BICYCLE, ENTER and EXIT (§7). */
object TransitionRegistrar {
    private const val TAG = "TransitionRegistrar"
    const val ACTION_TRANSITION = "app.fueltracker.action.ACTIVITY_TRANSITION"

    private val request: ActivityTransitionRequest
        get() = ActivityTransitionRequest(
            listOf(DetectedActivity.IN_VEHICLE, DetectedActivity.ON_BICYCLE).flatMap { activity ->
                listOf(ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT).map {
                    ActivityTransition.Builder().setActivityType(activity).setActivityTransition(it).build()
                }
            },
        )

    /** The API fills in the result, so the PendingIntent must be mutable on API 31+. */
    private fun pendingIntent(context: Context): PendingIntent {
        val mutability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context, 0,
            Intent(context, TransitionReceiver::class.java).setAction(ACTION_TRANSITION),
            PendingIntent.FLAG_UPDATE_CURRENT or mutability,
        )
    }

    @SuppressLint("MissingPermission") // callers check ACTIVITY_RECOGNITION first; a SecurityException is caught
    fun register(context: Context, onFailure: () -> Unit = {}) {
        try {
            ActivityRecognition.getClient(context)
                .requestActivityTransitionUpdates(request, pendingIntent(context))
                .addOnFailureListener {
                    Log.w(TAG, "Transition registration failed", it)
                    onFailure()
                }
        } catch (e: SecurityException) {
            Log.w(TAG, "No activity recognition permission", e)
            onFailure()
        }
    }

    @SuppressLint("MissingPermission")
    fun unregister(context: Context) {
        try {
            ActivityRecognition.getClient(context)
                .removeActivityTransitionUpdates(pendingIntent(context))
                .addOnFailureListener { Log.w(TAG, "Transition removal failed", it) }
        } catch (e: SecurityException) {
            Log.w(TAG, "No activity recognition permission", e)
        }
    }

    fun asRegistration(context: Context) = object : TransitionRegistration {
        override fun register(onFailure: () -> Unit) = register(context, onFailure)
        override fun unregister() = unregister(context)
    }
}
