package app.fueltracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.trackedVehicle
import app.fueltracker.tracking.ActiveRide
import app.fueltracker.tracking.RideTrackingService
import app.fueltracker.tracking.TrackingController
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

data class TrackingSettingsUi(
    val enabled: Boolean,
    val vehicles: List<Vehicle>,
    /** The vehicle rides are saved for (tracked, else selected, else first active). */
    val trackedVehicleId: Long?,
    val riding: ActiveRide?,
)

class TrackingSettingsViewModel(
    repo: Repository,
    private val prefs: Prefs,
    private val controller: TrackingController,
    /** Outlives the screen (the app scope), like the receivers: switching tracking must not stop half way. */
    private val work: CoroutineScope,
) : ViewModel() {
    /** Null until the first load. */
    val ui: StateFlow<TrackingSettingsUi?> = combine(prefs.data, repo.vehicles(), RideTrackingService.active) { p, vehicles, riding ->
        TrackingSettingsUi(
            enabled = p.trackingEnabled,
            vehicles = vehicles.filter { !it.archived },
            trackedVehicleId = trackedVehicle(vehicles, p.trackedVehicleId, p.selectedVehicleId)?.id,
            riding = riding,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Completes with false when switching on is refused for missing permissions. Runs in the app scope. */
    fun setEnabled(on: Boolean): Deferred<Boolean> = work.async { controller.setEnabled(on) }

    /** On return to the screen: a permission granted or revoked in the system settings takes effect. */
    fun refresh() { viewModelScope.launch { controller.reconcile() } }

    fun setTrackedVehicle(id: Long) { viewModelScope.launch { prefs.setTrackedVehicleId(id) } }

    fun startRide() { viewModelScope.launch { controller.startManualRide() } }

    fun stopRide() = controller.stopRide()

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FuelTrackerApp
                val c = app.container
                TrackingSettingsViewModel(c.repository, c.prefs, c.tracking, app.appScope)
            }
        }
    }
}
