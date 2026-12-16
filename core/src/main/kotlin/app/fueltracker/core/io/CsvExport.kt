package app.fueltracker.core.io

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import java.math.BigDecimal
import java.time.format.DateTimeFormatter

object CsvExport {
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun fillUps(list: List<FillUp>): String = buildString {
        append("date,odometer_km,litres,price_per_litre,total,full,missed_previous,station,note\n")
        for (f in list) {
            row(
                f.time.format(DATE_TIME), num(f.odometerKm), num(f.litres), num(f.pricePerLitre), num(f.totalCost),
                f.isFull.toString(), f.missedPrevious.toString(), f.station, f.note,
            )
        }
    }

    fun costs(list: List<Cost>, categories: List<CostCategory>): String = buildString {
        val names = categories.associate { it.id to it.name }
        append("date,category,amount,odometer_km,note,repeat_every_months\n")
        for (c in list) {
            row(
                c.date.toString(), names[c.categoryId], num(c.amount), c.odometerKm?.let(::num), c.note,
                c.repeatEveryMonths?.toString(),
            )
        }
    }

    private fun num(x: Double): String = BigDecimal.valueOf(x).stripTrailingZeros().toPlainString()

    private fun StringBuilder.row(vararg fields: String?) {
        append(fields.joinToString(",") { escape(it) }).append('\n')
    }

    private fun escape(v: String?): String = when {
        v == null -> ""
        v.any { it == ',' || it == '"' || it == '\r' || it == '\n' } -> "\"" + v.replace("\"", "\"\"") + "\""
        else -> v
    }
}
