package app.fueltracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.PrefsData
import app.fueltracker.data.VolumeUnit
import app.fueltracker.ui.common.Units
import app.fueltracker.ui.forms.toNumber
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/** Units, currency and refuel alert settings (§5.7). Stored values stay metric. */
class SettingsViewModel(private val prefs: Prefs) : ViewModel() {
    /** Null until the first read. */
    val ui: StateFlow<PrefsData?> = prefs.data.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun setDistanceUnit(u: DistanceUnit) = prefs.setDistanceUnit(u)
    suspend fun setVolumeUnit(u: VolumeUnit) = prefs.setVolumeUnit(u)
    suspend fun setEconomyUnit(u: EconomyUnit) = prefs.setUnits(u)

    /** A symbol or code shown next to amounts; empty means the phone region's currency. */
    suspend fun setCurrency(text: String) = prefs.setCurrency(text.trim())

    suspend fun setRefuelAlertOn(on: Boolean) = prefs.setRefuelAlertOn(on)
    suspend fun setFuelLowOn(on: Boolean) = prefs.setFuelLowOn(on)

    /** The refuel alert distance in the chosen unit. Returns false, saving nothing, unless it is a positive number. */
    suspend fun setRefuelAlertDistance(text: String): Boolean {
        val v = text.toNumber()?.takeIf { it > 0 } ?: return false
        prefs.setRefuelAlertKm(Units.toKm(v, prefs.data.first().distanceUnit))
        return true
    }

    /** The fuel-low threshold in percent. Returns false, saving nothing, unless it is above 0 and below 100. */
    suspend fun setFuelLowPercent(text: String): Boolean {
        val v = text.toNumber()?.takeIf { it > 0 && it < 100 } ?: return false
        prefs.setFuelLowFraction(v / 100.0)
        return true
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { SettingsViewModel((this[APPLICATION_KEY] as FuelTrackerApp).container.prefs) }
        }
    }
}
