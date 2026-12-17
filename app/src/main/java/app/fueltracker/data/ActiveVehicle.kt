package app.fueltracker.data

import app.fueltracker.core.model.Vehicle

/** The vehicle the app is showing: the selected one if it is active, else the first active vehicle. */
fun activeVehicle(vehicles: List<Vehicle>, selectedId: Long?): Vehicle? {
    val active = vehicles.filter { !it.archived }
    return active.firstOrNull { it.id == selectedId } ?: active.firstOrNull()
}
