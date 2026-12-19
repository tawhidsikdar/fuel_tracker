package app.fueltracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Ride
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.trackedVehicle
import app.fueltracker.notify.Notifier
import app.fueltracker.tracking.RideActions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration

/** The tracked vehicle's rides of the last 30 days, each switchable between counted and "Not on bike" (§7). */
class RidesViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val notifier: Notifier,
    private val clock: Clock,
    /** Outlives the screen (the app scope): a switch the owner made must finish even if they leave at once. */
    private val work: CoroutineScope,
) : ViewModel() {
    private val vehicleId = combine(prefs.data, repo.vehicles()) { p, vehicles ->
        trackedVehicle(vehicles, p.trackedVehicleId, p.selectedVehicleId)?.id
    }.distinctUntilChanged()

    /** Newest first; null until the first load. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val rides: StateFlow<List<Ride>?> = vehicleId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repo.rides(id).map { all ->
                val from = clock.instant().minus(Duration.ofDays(30))
                all.filter { it.start >= from }.sortedByDescending { it.start }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setCounted(rideId: Long, counted: Boolean): Job = work.launch { setCountedNow(rideId, counted) }

    /** The same withdraw logic as the notification's "Not on bike" action. */
    suspend fun setCountedNow(rideId: Long, counted: Boolean) =
        RideActions.setCounted(repo, prefs, notifier, clock, rideId, counted)

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FuelTrackerApp
                val c = app.container
                RidesViewModel(c.repository, c.prefs, c.notifier, c.clock, app.appScope)
            }
        }
    }
}
