package app.fueltracker

import android.app.Application
import androidx.work.Configuration
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.notify.AndroidNotifier
import app.fueltracker.notify.Notifier
import app.fueltracker.tracking.FusedLocationSource
import app.fueltracker.tracking.LocationSource
import app.fueltracker.tracking.TrackingController
import app.fueltracker.tracking.TransitionRegistrar
import app.fueltracker.tracking.TransitionRegistration
import app.fueltracker.ui.home.AndroidPermissionChecker
import app.fueltracker.ui.home.PermissionChecker
import app.fueltracker.work.DailyCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * Holds the single database, settings store and repository. DataStore throws on a second instance.
 * The tracking collaborators are `var` so tests can replace them with fakes; they are read at each use.
 */
class AppContainer(app: Application, openDatabase: (Application) -> AppDatabase = AppDatabase::create) {
    private val database = lazy { openDatabase(app) }
    val db: AppDatabase by database
    val prefs: Prefs by lazy { Prefs(app, "settings") }
    val repository: Repository by lazy { Repository(db, prefs) }

    var notifier: Notifier = AndroidNotifier(app)
    var permissions: PermissionChecker = AndroidPermissionChecker(app)
    var locationSource: LocationSource = FusedLocationSource(app)
    var transitions: TransitionRegistration = TransitionRegistrar.asRegistration(app)
    var clock: Clock = Clock.systemDefaultZone()
    val tracking: TrackingController by lazy { TrackingController(app, this) }

    /** Closes the database if it was opened (tests; the app process never closes it). */
    fun closeDatabase() {
        if (database.isInitialized()) db.close()
    }
}

open class FuelTrackerApp : Application(), Configuration.Provider {
    val container: AppContainer by lazy { createContainer() }

    /** Seam for tests (e.g. an in-memory database). */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    /** Outlives any screen, service or receiver: used for work that must finish (saving a ride, receivers). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Seeding, then re-checking tracking permissions and registrations. Tests wait on it. */
    lateinit var startup: Job
        private set

    // Lets WorkManager initialise on first use, so it also works where no startup provider runs (unit tests).
    override val workManagerConfiguration: Configuration = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        startup = appScope.launch {
            container.repository.seedDefaults()
            container.tracking.reconcile()
        }
        scheduleDailyCheck()
    }

    /** Seam for tests, which must not have a real daily check running in the background. */
    protected open fun scheduleDailyCheck() = DailyCheckWorker.schedule(this)
}
