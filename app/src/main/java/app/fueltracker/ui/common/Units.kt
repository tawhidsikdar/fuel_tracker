package app.fueltracker.ui.common

import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.VolumeUnit
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Conversions between what the owner types (in the chosen units) and what is stored (km and litres).
 * Field text in miles or gallons is rounded to 2 decimals so a round trip shows what was typed.
 */
object Units {
    const val KM_PER_MILE = 1.609344
    const val L_PER_GALLON = 3.785411784

    fun toKm(value: Double, unit: DistanceUnit): Double = if (unit == DistanceUnit.MI) value * KM_PER_MILE else value
    fun fromKm(km: Double, unit: DistanceUnit): Double = if (unit == DistanceUnit.MI) km / KM_PER_MILE else km

    fun toLitres(value: Double, unit: VolumeUnit): Double = if (unit == VolumeUnit.GAL) value * L_PER_GALLON else value
    fun fromLitres(litres: Double, unit: VolumeUnit): Double = if (unit == VolumeUnit.GAL) litres / L_PER_GALLON else litres

    /** A price per [unit] of fuel as a price per litre, and back. */
    fun toPricePerLitre(price: Double, unit: VolumeUnit): Double = if (unit == VolumeUnit.GAL) price / L_PER_GALLON else price
    fun fromPricePerLitre(price: Double, unit: VolumeUnit): Double = if (unit == VolumeUnit.GAL) price * L_PER_GALLON else price

    fun volumeLabel(unit: VolumeUnit): String = if (unit == VolumeUnit.GAL) "gal" else "L"

    /** Field text for a stored km value shown in [unit]. */
    fun distanceField(km: Double, unit: DistanceUnit): String = field(fromKm(km, unit), unit != DistanceUnit.KM)

    /** Field text for a stored litre value shown in [unit]. */
    fun volumeField(litres: Double, unit: VolumeUnit): String = field(fromLitres(litres, unit), unit != VolumeUnit.L)

    /** Field text for a stored price per litre shown per [unit]. */
    fun priceField(pricePerLitre: Double, unit: VolumeUnit): String =
        field(fromPricePerLitre(pricePerLitre, unit), unit != VolumeUnit.L)

    /** Plain text without exponent or trailing zeros; [converted] values are rounded to 2 decimals. */
    fun field(value: Double, converted: Boolean): String {
        var d = BigDecimal.valueOf(value)
        if (converted) d = d.setScale(2, RoundingMode.HALF_UP)
        return d.stripTrailingZeros().toPlainString()
    }
}
