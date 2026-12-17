package app.fueltracker.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class EconomyUnit { KM_L, L_100KM }
enum class DistanceUnit { KM, MI }
enum class VolumeUnit { L, GAL }

data class PrefsData(
    val selectedVehicleId: Long? = null,
    val trackedVehicleId: Long? = null,
    val trackingEnabled: Boolean = false,
    val refuelAlertKm: Double = 500.0,
    val refuelAlertOn: Boolean = true,
    val fuelLowOn: Boolean = false,
    val fuelLowFraction: Double = 0.15,
    val refuelAlertSentForFillUpId: Long? = null,
    val fuelLowSentForFillUpId: Long? = null,
    val units: EconomyUnit = EconomyUnit.KM_L,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val volumeUnit: VolumeUnit = VolumeUnit.L,
    /** Empty means use the phone region's currency. */
    val currency: String = "",
    val onboardingDone: Boolean = false,
    /** Set once the "tracking paused" notice is sent; cleared when the permissions are granted again. */
    val permissionLostNotified: Boolean = false,
    /**
     * Activity Recognition types (IN_VEHICLE, ON_BICYCLE as ActivityKind names) currently entered. Stored, because
     * each transition broadcast may arrive in a new process. Not part of backups.
     */
    val enteredActivities: Set<String> = emptySet(),
)

class Prefs(context: Context, fileName: String = "settings") {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        produceFile = { context.applicationContext.preferencesDataStoreFile(fileName) },
    )

    private object K {
        val selectedVehicleId = longPreferencesKey("selectedVehicleId")
        val trackedVehicleId = longPreferencesKey("trackedVehicleId")
        val trackingEnabled = booleanPreferencesKey("trackingEnabled")
        val refuelAlertKm = doublePreferencesKey("refuelAlertKm")
        val refuelAlertOn = booleanPreferencesKey("refuelAlertOn")
        val fuelLowOn = booleanPreferencesKey("fuelLowOn")
        val fuelLowFraction = doublePreferencesKey("fuelLowFraction")
        val refuelAlertSentForFillUpId = longPreferencesKey("refuelAlertSentForFillUpId")
        val fuelLowSentForFillUpId = longPreferencesKey("fuelLowSentForFillUpId")
        val units = stringPreferencesKey("units")
        val distanceUnit = stringPreferencesKey("distanceUnit")
        val volumeUnit = stringPreferencesKey("volumeUnit")
        val currency = stringPreferencesKey("currency")
        val onboardingDone = booleanPreferencesKey("onboardingDone")
        val permissionLostNotified = booleanPreferencesKey("permissionLostNotified")
        val enteredActivities = stringSetPreferencesKey("enteredActivities")
    }

    private inline fun <reified E : Enum<E>> Preferences.enumOr(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default

    val data: Flow<PrefsData> = store.data.map { p ->
        val d = PrefsData()
        PrefsData(
            selectedVehicleId = p[K.selectedVehicleId],
            trackedVehicleId = p[K.trackedVehicleId],
            trackingEnabled = p[K.trackingEnabled] ?: d.trackingEnabled,
            refuelAlertKm = p[K.refuelAlertKm] ?: d.refuelAlertKm,
            refuelAlertOn = p[K.refuelAlertOn] ?: d.refuelAlertOn,
            fuelLowOn = p[K.fuelLowOn] ?: d.fuelLowOn,
            fuelLowFraction = p[K.fuelLowFraction] ?: d.fuelLowFraction,
            refuelAlertSentForFillUpId = p[K.refuelAlertSentForFillUpId],
            fuelLowSentForFillUpId = p[K.fuelLowSentForFillUpId],
            units = p.enumOr(K.units, d.units),
            distanceUnit = p.enumOr(K.distanceUnit, d.distanceUnit),
            volumeUnit = p.enumOr(K.volumeUnit, d.volumeUnit),
            currency = p[K.currency] ?: d.currency,
            onboardingDone = p[K.onboardingDone] ?: d.onboardingDone,
            permissionLostNotified = p[K.permissionLostNotified] ?: d.permissionLostNotified,
            enteredActivities = p[K.enteredActivities] ?: d.enteredActivities,
        )
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T?) {
        store.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    suspend fun setSelectedVehicleId(v: Long?) = set(K.selectedVehicleId, v)
    suspend fun setTrackedVehicleId(v: Long?) = set(K.trackedVehicleId, v)
    suspend fun setTrackingEnabled(v: Boolean) = set(K.trackingEnabled, v)
    suspend fun setRefuelAlertKm(v: Double) = set(K.refuelAlertKm, v)
    suspend fun setRefuelAlertOn(v: Boolean) = set(K.refuelAlertOn, v)
    suspend fun setFuelLowOn(v: Boolean) = set(K.fuelLowOn, v)
    suspend fun setFuelLowFraction(v: Double) = set(K.fuelLowFraction, v)
    suspend fun setRefuelAlertSentForFillUpId(v: Long?) = set(K.refuelAlertSentForFillUpId, v)
    suspend fun setFuelLowSentForFillUpId(v: Long?) = set(K.fuelLowSentForFillUpId, v)
    suspend fun setUnits(v: EconomyUnit) = set(K.units, v.name)
    suspend fun setDistanceUnit(v: DistanceUnit) = set(K.distanceUnit, v.name)
    suspend fun setVolumeUnit(v: VolumeUnit) = set(K.volumeUnit, v.name)
    suspend fun setCurrency(v: String) = set(K.currency, v)
    suspend fun setOnboardingDone(v: Boolean) = set(K.onboardingDone, v)
    suspend fun setPermissionLostNotified(v: Boolean) = set(K.permissionLostNotified, v)

    /** Applies [change] to the stored entered set atomically and returns the new set. */
    suspend fun updateEnteredActivities(change: (Set<String>) -> Set<String>): Set<String> {
        var result = emptySet<String>()
        store.edit { p ->
            result = change(p[K.enteredActivities] ?: emptySet())
            if (result.isEmpty()) p.remove(K.enteredActivities) else p[K.enteredActivities] = result
        }
        return result
    }

    /** Every stored key as a string; keys that were never set (null ids) are omitted. */
    suspend fun asMap(): Map<String, String> =
        store.data.first().asMap().entries
            .filter { (k, _) -> k.name != K.enteredActivities.name } // device state, not a setting
            .associate { (k, v) -> k.name to v.toString() }

    /** Replaces all settings with [map]. Unknown keys and unparseable values are ignored. */
    suspend fun restore(map: Map<String, String>) {
        store.edit { p ->
            p.clear()
            fun <T> put(key: Preferences.Key<T>, parse: (String) -> T?) {
                map[key.name]?.let { raw -> runCatching { parse(raw) }.getOrNull()?.let { p[key] = it } }
            }
            put(K.selectedVehicleId) { it.toLongOrNull() }
            put(K.trackedVehicleId) { it.toLongOrNull() }
            put(K.trackingEnabled) { it.toBooleanStrictOrNull() }
            put(K.refuelAlertKm) { it.toDoubleOrNull() }
            put(K.refuelAlertOn) { it.toBooleanStrictOrNull() }
            put(K.fuelLowOn) { it.toBooleanStrictOrNull() }
            put(K.fuelLowFraction) { it.toDoubleOrNull() }
            put(K.refuelAlertSentForFillUpId) { it.toLongOrNull() }
            put(K.fuelLowSentForFillUpId) { it.toLongOrNull() }
            put(K.units) { s -> EconomyUnit.entries.firstOrNull { it.name == s }?.name }
            put(K.distanceUnit) { s -> DistanceUnit.entries.firstOrNull { it.name == s }?.name }
            put(K.volumeUnit) { s -> VolumeUnit.entries.firstOrNull { it.name == s }?.name }
            put(K.currency) { it }
            put(K.onboardingDone) { it.toBooleanStrictOrNull() }
            put(K.permissionLostNotified) { it.toBooleanStrictOrNull() }
        }
    }
}
