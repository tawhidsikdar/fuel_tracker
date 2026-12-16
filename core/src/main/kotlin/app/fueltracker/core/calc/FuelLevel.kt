package app.fueltracker.core.calc

import app.fueltracker.core.model.FillUp

data class FuelLeft(val litres: Double, val rangeKm: Double, val fraction: Double)

object FuelLevel {
    /** Estimated fuel in the tank, from the last full fill-up (highest odometer, then latest time). */
    fun estimate(
        tankCapacityL: Double,
        fillUps: List<FillUp>,
        estimatedOdoKm: Double,
        avgKmPerL: Double?,
    ): FuelLeft? {
        if (avgKmPerL == null || avgKmPerL <= 0.0 || tankCapacityL <= 0.0) return null
        val lastFull = fillUps.filter { it.isFull }
            .maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time }) ?: return null
        val kmSince = maxOf(0.0, estimatedOdoKm - lastFull.odometerKm)
        val partialLitres = fillUps.filter { !it.isFull && it.odometerKm > lastFull.odometerKm }.sumOf { it.litres }
        val litres = (tankCapacityL - kmSince / avgKmPerL + partialLitres).coerceIn(0.0, tankCapacityL)
        return FuelLeft(litres = litres, rangeKm = litres * avgKmPerL, fraction = litres / tankCapacityL)
    }
}
