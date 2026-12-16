package app.fueltracker

import android.app.Application
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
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

class FuelTrackerApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch { container.repository.seedDefaults() }
    }
}
