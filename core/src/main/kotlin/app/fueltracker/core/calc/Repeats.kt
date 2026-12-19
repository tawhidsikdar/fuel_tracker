package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import java.time.LocalDate

/** What one repeat check produces: copies to insert and each origin's new "generated through" date. */
data class RepeatRun(val copies: List<Cost>, val generatedThrough: Map<Long, LocalDate>)

object Repeats {
    private fun isOrigin(c: Cost) = (c.repeatEveryMonths ?: 0) > 0 && c.repeatOriginId == null

    /**
     * The date through which [origin]'s occurrences have been generated: its stored marker, or for an origin
     * without one (stored before the marker existed) the latest of its own date and its copies' dates.
     */
    fun generatedThrough(origin: Cost, costs: List<Cost>): LocalDate =
        origin.repeatGeneratedThrough
            ?: (costs.filter { it.repeatOriginId == origin.id }.map { it.date } + origin.date).max()

    /**
     * Copies for every occurrence slot after each origin's "generated through" date, up to [today], and the
     * markers that change (advanced to the last generated slot, or set for the first time).
     */
    fun due(costs: List<Cost>, today: LocalDate): RepeatRun {
        val copies = mutableListOf<Cost>()
        val markers = LinkedHashMap<Long, LocalDate>()
        for (origin in costs.filter(::isOrigin)) {
            val every = origin.repeatEveryMonths!!.toLong()
            var through = generatedThrough(origin, costs)
            var k = 1L
            while (true) {
                val date = origin.date.plusMonths(k * every)
                if (date > today) break
                if (date > through) {
                    copies += origin.copy(
                        id = 0, date = date, repeatOriginId = origin.id,
                        repeatEveryMonths = null, odometerKm = null, repeatGeneratedThrough = null,
                    )
                    through = date
                }
                k++
            }
            if (through != origin.repeatGeneratedThrough) markers[origin.id] = through
        }
        return RepeatRun(copies.sortedBy { it.date }, markers)
    }

    /** Copies due up to [today]; see [due]. */
    fun dueCopies(costs: List<Cost>, today: LocalDate): List<Cost> = due(costs, today).copies

    /**
     * Keeps one copy per (origin, date), the lowest id; the others stay as ordinary costs (their link to the
     * origin is cleared) so no amount is lost. Needed before inserting rows under the unique (origin, date) index.
     */
    fun detachDuplicateCopies(costs: List<Cost>): List<Cost> {
        val keep = costs.filter { it.repeatOriginId != null }
            .groupBy { it.repeatOriginId to it.date }
            .values.mapTo(HashSet()) { group -> group.minOf { it.id } }
        return costs.map { if (it.repeatOriginId != null && it.id !in keep) it.copy(repeatOriginId = null) else it }
    }
}
