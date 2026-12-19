package app.fueltracker

import android.content.Context
import android.util.Log
import androidx.work.Configuration
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.fueltracker.data.AppDatabase
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * The application for every Robolectric test (see robolectric.properties). Each test gets its own in-memory
 * database, a test WorkManager (the daily check is scheduled but its work does nothing), and at teardown the
 * startup work is awaited, the app scope cancelled and the database closed, so nothing leaks into the next test.
 */
class TestFuelTrackerApp : FuelTrackerApp() {
    override fun createContainer(): AppContainer = AppContainer(this) { AppDatabase.inMemory(it) }

    override fun scheduleDailyCheck() {
        // The test WorkManager runs the first period of the daily check at once, in the background, where it
        // would race the test (it re-registers tracking, sends alerts). Scheduling stays real; the work does nothing.
        // DailyCheckWorkerTest runs the real worker directly.
        val idle = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                object : Worker(appContext, workerParameters) {
                    override fun doWork() = Result.success()
                }
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            this,
            Configuration.Builder()
                .setMinimumLoggingLevel(Log.WARN)
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(idle)
                .build(),
        )
        super.scheduleDailyCheck()
    }

    override fun onTerminate() {
        runBlocking { startup.join() }
        appScope.cancel()
        container.closeDatabase()
        super.onTerminate()
    }
}
