package app.fueltracker.ui.forms

import java.math.BigDecimal

/** Parses a typed number, accepting a decimal comma. Null when blank, not a number, or negative. */
internal fun String.toNumber(): Double? =
    trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

/** Plain text for a number: no exponent and no trailing zeros ("240", "2.5"). */
internal fun Double.toFieldText(): String = BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()

private val PLAIN_NUMBER = Regex("""\d+(\.\d+)?""")

/**
 * Parses an odometer reading. Commas, spaces and thin spaces are grouping separators ("17,880" is 17880),
 * so the text must be a plain number once they are removed; otherwise null.
 */
internal fun String.toOdometer(): Double? =
    filterNot { it == ',' || it.isWhitespace() || it == '\u2009' || it == '\u202F' || it == '\u00A0' }
        .takeIf { PLAIN_NUMBER.matches(it) }?.toDoubleOrNull()?.takeIf { it.isFinite() }
