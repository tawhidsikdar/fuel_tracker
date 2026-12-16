package app.fueltracker.core.io

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class BackupData(
    val version: Int = 1,
    val exportedAt: String,
    val vehicles: List<Vehicle>,
    val fillUps: List<FillUp>,
    val costs: List<Cost>,
    val categories: List<CostCategory>,
    val reminders: List<Reminder>,
    val rides: List<Ride>,
    val trackingPeriods: List<TrackingPeriod>,
    val settings: Map<String, String>,
)

object Backup {
    private const val CURRENT_VERSION = 1
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(d: BackupData): String = json.encodeToString(d)

    fun decode(json: String): BackupData {
        // Check the version first: a newer file may not match this schema at all.
        val version = this.json.parseToJsonElement(json).jsonObject["version"]?.jsonPrimitive?.intOrNull ?: CURRENT_VERSION
        require(version <= CURRENT_VERSION) { "Backup is from a newer app version" }
        return this.json.decodeFromString<BackupData>(json)
    }
}
