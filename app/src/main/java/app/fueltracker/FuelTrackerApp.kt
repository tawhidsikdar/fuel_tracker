package app.fueltracker

import android.app.Application
import androidx.work.Configuration
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.work.DailyCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the single database, settings store and repository. DataStore throws on a second instance. */
class AppContainer(app: Application) {
    val db: AppDatabase by lazy { AppDatabase.create(app) }
    val prefs: Prefs by lazy { Prefs(app, "settings") }
    val repository: Repository by lazy { Repository(db, prefs) }
}

class FuelTrackerApp : Application(), Configuration.Provider {
    val container: AppContainer by lazy { AppContainer(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Lets WorkManager initialise on first use, so it also works where no startup provider runs (unit tests).
    override val workManagerConfiguration: Configuration = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch { container.repository.seedDefaults() }
        DailyCheckWorker.schedule(this)
    }
}
