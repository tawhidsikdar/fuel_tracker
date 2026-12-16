package app.fueltracker.core.calc

import app.fueltracker.core.model.FillUp

/** One full-to-full span. [valid] is false when any fill-up in it follows a missed one. */
data class MileageInterval(
    val closingFillUpId: Long,
    val distanceKm: Double,
    val litres: Double,
    val valid: Boolean,
) {
    val kmPerLitre: Double? get() = if (valid && litres > 0.0) distanceKm / litres else null
}

object Mileage {
    /** Full-to-full intervals, in odometer order. Partials before the first full fill-up are ignored. */
    fun intervals(fillUps: List<FillUp>): List<MileageInterval> {
        val sorted = fillUps.sortedWith(compareBy<FillUp> { it.odometerKm }.thenBy { it.time })
        val result = mutableListOf<MileageInterval>()
        var opening: FillUp? = null
        var litres = 0.0
        var valid = true
        for (f in sorted) {
            val start = opening
            if (start == null) {
                if (f.isFull) opening = f
                continue
            }
            litres += f.litres
            if (f.missedPrevious) valid = false
            if (f.isFull) {
                result += MileageInterval(f.id, f.odometerKm - start.odometerKm, litres, valid)
                opening = f
                litres = 0.0
                valid = true
            }
        }
        return result
    }

    /** Total km / total litres over valid intervals; null when there are none. */
    fun average(fillUps: List<FillUp>): Double? {
        val valid = intervals(fillUps).filter { it.valid }
        val litres = valid.sumOf { it.litres }
        if (valid.isEmpty() || litres <= 0.0) return null
        return valid.sumOf { it.distanceKm } / litres
    }
}
