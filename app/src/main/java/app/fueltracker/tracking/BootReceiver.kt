package app.fueltracker.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.fueltracker.FuelTrackerApp

/** Transition registrations do not survive a reboot or an app update (§7): register again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as FuelTrackerApp
        goAsyncWork(app) { app.container.tracking.reconcile(freshRegistration = true) }
    }
}
