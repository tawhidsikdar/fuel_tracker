package app.fueltracker.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.fueltracker.FuelTrackerApp
import kotlinx.coroutines.launch

/** The "Not on bike" action of the ride confirmation: the ride stops counting (§7). */
class RideConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_NOT_ON_BIKE) return
        val rideId = intent.getLongExtra(EXTRA_RIDE_ID, -1L)
        if (rideId <= 0L) return
        val app = context.applicationContext as FuelTrackerApp
        goAsyncWork(app) {
            val c = app.container
            RideActions.setCounted(c.repository, c.prefs, c.notifier, c.clock, rideId, counted = false)
            c.notifier.cancelRideConfirm()
        }
    }

    companion object {
        const val ACTION_NOT_ON_BIKE = "app.fueltracker.action.NOT_ON_BIKE"
        const val EXTRA_RIDE_ID = "rideId"
    }
}

/** Runs [work] off the main thread and keeps the broadcast alive until it is done. */
internal fun BroadcastReceiver.goAsyncWork(app: FuelTrackerApp, work: suspend () -> Unit) {
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    app.appScope.launch {
        try {
            work()
        } catch (e: Exception) {
            Log.e("FuelTracker", "Broadcast work failed", e)
        } finally {
            pending?.finish()
        }
    }
}
