package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import java.time.LocalDate

object Repeats {
    /** Copies of repeating costs for every occurrence up to [today] that has no copy yet. */
    fun dueCopies(costs: List<Cost>, today: LocalDate): List<Cost> {
        val existing = costs.filter { it.repeatOriginId != null }.map { it.repeatOriginId to it.date }.toSet()
        val copies = mutableListOf<Cost>()
        for (original in costs) {
            val every = original.repeatEveryMonths
            if (every == null || every <= 0 || original.repeatOriginId != null) continue
            var k = 1L
            while (true) {
                val date = original.date.plusMonths(k * every)
                if (date > today) break
                if ((original.id to date) !in existing) {
                    copies += original.copy(
                        id = 0, date = date, repeatOriginId = original.id,
                        repeatEveryMonths = null, odometerKm = null,
                    )
                }
                k++
            }
        }
        return copies.sortedBy { it.date }
    }
}
