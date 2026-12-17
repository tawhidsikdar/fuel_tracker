package app.fueltracker.data

import app.fueltracker.core.model.Vehicle

/** The vehicle the app is showing: the selected one if it is active, else the first active vehicle. */
fun activeVehicle(vehicles: List<Vehicle>, selectedId: Long?): Vehicle? {
    val active = vehicles.filter { !it.archived }
    return active.firstOrNull { it.id == selectedId } ?: active.firstOrNull()
}

/**
 * The vehicle rides and fuel alerts belong to: the tracked one if it is active, else the selected one,
 * else the first active vehicle.
 */
fun trackedVehicle(vehicles: List<Vehicle>, trackedId: Long?, selectedId: Long?): Vehicle? {
    val active = vehicles.filter { !it.archived }
    return active.firstOrNull { it.id == trackedId } ?: activeVehicle(vehicles, selectedId)
}
