package app.fueltracker.ui.forms

import java.math.BigDecimal

/** Parses a typed number, accepting a decimal comma. Null when blank, not a number, or negative. */
internal fun String.toNumber(): Double? =
    trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

/** Plain text for a number: no exponent and no trailing zeros ("240", "2.5"). */
internal fun Double.toFieldText(): String = BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()
