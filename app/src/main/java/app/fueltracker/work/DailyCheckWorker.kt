package app.fueltracker.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.fueltracker.FuelTrackerApp
import app.fueltracker.notify.Checks
import java.util.concurrent.TimeUnit

class DailyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as FuelTrackerApp).container
        Checks.runAll(container.repository, container.prefs, container.notifier, container.clock)
        // A revoked permission closes the tracking period (estimate mode). Outside runAll: its lock is not re-entrant.
        container.tracking.reconcile()
        return Result.success()
    }

    companion object {
        const val NAME = "daily-check"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<DailyCheckWorker>(24, TimeUnit.HOURS).build(),
            )
        }
    }
}
