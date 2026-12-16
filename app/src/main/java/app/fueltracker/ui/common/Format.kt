package app.fueltracker.ui.common

import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.VolumeUnit
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Currency
import java.util.Locale

/** Display formatting. Pure Kotlin; grouping and decimal marks are always US style. */
object Format {
    private const val KM_PER_MILE = 1.609344
    private const val L_PER_GALLON = 3.785411784
    const val DASH = "—"

    private fun fmt(pattern: String, v: Double): String =
        DecimalFormat(pattern, DecimalFormatSymbols(Locale.US)).apply { roundingMode = RoundingMode.HALF_UP }.format(v)

    fun distance(km: Double, unit: DistanceUnit): String {
        if (!km.isFinite()) return DASH
        val v = if (unit == DistanceUnit.MI) km / KM_PER_MILE else km
        return fmt("#,##0", v)
    }

    fun distanceLabel(unit: DistanceUnit): String = if (unit == DistanceUnit.MI) "mi" else "km"

    fun volume(litres: Double, unit: VolumeUnit): String {
        if (!litres.isFinite()) return DASH
        val v = if (unit == VolumeUnit.GAL) litres / L_PER_GALLON else litres
        return fmt("#,##0.00", v)
    }

    /** [kmPerL] is always the stored km/L figure; L/100 km is 100 / km/L. */
    fun economy(kmPerL: Double, mode: EconomyUnit): String {
        if (!kmPerL.isFinite() || kmPerL <= 0.0) return DASH
        return when (mode) {
            EconomyUnit.KM_L -> fmt("#,##0.0", kmPerL)
            EconomyUnit.L_100KM -> fmt("#,##0.00", 100.0 / kmPerL)
        }
    }

    fun money(amount: Double, currency: String): String {
        if (!amount.isFinite()) return DASH
        val symbol = currency.ifBlank { localeSymbol() }
        val rounded = Math.round(amount * 100.0) / 100.0
        val number = if (rounded % 1.0 == 0.0) fmt("#,##0", rounded) else fmt("#,##0.00", rounded)
        return if (symbol.isEmpty()) number else "$symbol $number"
    }

    fun orDash(x: Double?): String =
        if (x == null || !x.isFinite()) DASH else fmt("#,##0.##", x)

    private fun localeSymbol(): String = try {
        Currency.getInstance(Locale.getDefault()).getSymbol(Locale.getDefault())
    } catch (_: IllegalArgumentException) {
        "" // a locale with no region has no currency
    }
}
