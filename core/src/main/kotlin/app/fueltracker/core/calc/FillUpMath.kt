package app.fueltracker.core.calc

import kotlin.math.round

data class FuelAmounts(val litres: Double, val pricePerLitre: Double, val total: Double)

object FillUpMath {
    /**
     * Fills in the missing one of litres / price per litre / total from the other two.
     * Returns null if fewer than two are given or any given value is <= 0.
     * With all three given they are returned unchanged.
     */
    fun complete(litres: Double?, pricePerLitre: Double?, total: Double?): FuelAmounts? {
        if (listOfNotNull(litres, pricePerLitre, total).size < 2) return null
        if (litres != null && litres <= 0.0) return null
        if (pricePerLitre != null && pricePerLitre <= 0.0) return null
        if (total != null && total <= 0.0) return null
        return when {
            litres != null && pricePerLitre != null && total != null ->
                FuelAmounts(litres, pricePerLitre, total)
            total == null -> FuelAmounts(litres!!, pricePerLitre!!, round(litres * pricePerLitre, 2))
            pricePerLitre == null -> FuelAmounts(litres!!, round(total / litres, 2), total)
            else -> FuelAmounts(round(total / pricePerLitre, 3), pricePerLitre, total)
        }
    }

    private fun round(value: Double, decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10 }
        return round(value * factor) / factor
    }
}
