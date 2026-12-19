package app.fueltracker

import android.util.Log
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.fueltracker.data.AppDatabase
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * The application for every Robolectric test (see robolectric.properties). Each test gets its own in-memory
 * database, a test WorkManager (the daily check is scheduled but never runs by itself), and at teardown the
 * startup work is awaited, the app scope cancelled and the database closed, so nothing leaks into the next test.
 */
class TestFuelTrackerApp : FuelTrackerApp() {
    override fun createContainer(): AppContainer = AppContainer(this) { AppDatabase.inMemory(it) }

    override fun scheduleDailyCheck() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            this,
            Configuration.Builder().setMinimumLoggingLevel(Log.WARN).setExecutor(SynchronousExecutor()).build(),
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
