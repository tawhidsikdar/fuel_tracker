package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

data class OdometerReading(val time: Instant, val km: Double)

data class OdometerEstimate(
    val km: Double,
    val baselineKm: Double,
    val gpsKm: Double,
    val estimatedKm: Double,
    val calibration: Double,
    val avgDailyKm: Double?,
)

object OdometerEstimator {
    private const val WINDOW_DAYS = 90L
    private const val CALIBRATION_GAPS = 5
    private const val MIN_FACTOR = 0.85
    private const val MAX_FACTOR = 1.15
    private const val SECONDS_PER_DAY = 86_400.0

    /** Fill-ups and costs that carry an odometer, as readings sorted by time then km. Costs are read at noon. */
    fun readings(fillUps: List<FillUp>, costs: List<Cost>, zone: ZoneId): List<OdometerReading> {
        val fromFillUps = fillUps.map { OdometerReading(it.time.atZone(zone).toInstant(), it.odometerKm) }
        val fromCosts = costs.mapNotNull { c ->
            c.odometerKm?.let { OdometerReading(c.date.atTime(LocalTime.NOON).atZone(zone).toInstant(), it) }
        }
        return (fromFillUps + fromCosts).sortedWith(compareBy<OdometerReading> { it.time }.thenBy { it.km })
    }

    /** Average km per day over the last 90 days, or null with fewer than 2 readings or a span under one day. */
    fun avgDailyKm(readings: List<OdometerReading>, now: Instant): Double? {
        val cutoff = now.minus(Duration.ofDays(WINDOW_DAYS))
        val recent = readings.filter { !it.time.isBefore(cutoff) }
        if (recent.size < 2) return null
        val first = recent.minOf { it.time }
        val last = recent.maxOf { it.time }
        val spanDays = Duration.between(first, last).seconds / SECONDS_PER_DAY
        if (spanDays < 1.0) return null
        return (recent.maxOf { it.km } - recent.minOf { it.km }) / spanDays
    }

    /**
     * Ratio of real odometer distance to GPS distance over the last 5 fully tracked gaps, clamped to 0.85..1.15.
     * A ride crossing a gap edge counts for its share of time inside the gap.
     */
    fun calibration(readings: List<OdometerReading>, rides: List<Ride>, periods: List<TrackingPeriod>): Double {
        val counted = rides.filter { it.counted }
        val gaps = readings.sortedWith(compareBy<OdometerReading> { it.time }.thenBy { it.km })
            .zipWithNext()
            .mapNotNull { (a, b) ->
                val actual = b.km - a.km
                if (actual <= 0.0 || !covered(a.time, b.time, periods)) return@mapNotNull null
                val gps = counted.sumOf { it.km * fractionWithin(it, a.time, b.time) }
                if (gps <= 0.0) null else actual to gps
            }
            .takeLast(CALIBRATION_GAPS)
        if (gaps.isEmpty()) return 1.0
        return (gaps.sumOf { it.first } / gaps.sumOf { it.second }).coerceIn(MIN_FACTOR, MAX_FACTOR)
    }

    fun estimate(
        readings: List<OdometerReading>,
        rides: List<Ride>,
        periods: List<TrackingPeriod>,
        now: Instant,
        zone: ZoneId,
    ): OdometerEstimate? {
        val baseline = readings.maxWithOrNull(compareBy<OdometerReading> { it.time }.thenBy { it.km }) ?: return null
        val factor = calibration(readings, rides, periods)
        // A ride that was running when the baseline reading was taken counts only for its part after it.
        val gpsKm = factor * rides
            .filter { it.counted && it.start <= now }
            .sumOf { it.km * fractionWithin(it, baseline.time, Instant.MAX) }
        val avg = avgDailyKm(readings, now)

        val today = now.atZone(zone).toLocalDate()
        var day = baseline.time.atZone(zone).toLocalDate().plusDays(1)
        var offDays = 0
        while (day < today) {
            val dayStart = day.atStartOfDay(zone).toInstant()
            val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
            if (periods.none { it.start < dayEnd && (it.end == null || it.end > dayStart) }) offDays++
            day = day.plusDays(1)
        }
        val estimatedKm = offDays * (avg ?: 0.0)
        return OdometerEstimate(
            km = baseline.km + gpsKm + estimatedKm,
            baselineKm = baseline.km,
            gpsKm = gpsKm,
            estimatedKm = estimatedKm,
            calibration = factor,
            avgDailyKm = avg,
        )
    }

    /** Km ridden since the fill-up with the highest odometer; null without fill-ups. Never negative. */
    fun drivenSinceRefuel(estimateKm: Double, fillUps: List<FillUp>): Double? {
        val ref = fillUps.maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time }) ?: return null
        return maxOf(0.0, estimateKm - ref.odometerKm)
    }

    /**
     * The share of [ride] that falls within [from]..[to], assuming an even speed: 1 when it lies wholly inside,
     * 0 when wholly outside. A ride without duration counts wholly if it starts inside, else not at all.
     */
    internal fun fractionWithin(ride: Ride, from: Instant, to: Instant): Double {
        val total = Duration.between(ride.start, ride.end).toMillis()
        if (total <= 0) return if (ride.start >= from && ride.start <= to) 1.0 else 0.0
        val start = maxOf(ride.start, from)
        val end = minOf(ride.end, to)
        if (end <= start) return 0.0
        return Duration.between(start, end).toMillis().toDouble() / total
    }

    private fun covered(from: Instant, to: Instant, periods: List<TrackingPeriod>): Boolean {
        var reach = from
        val sorted = periods.sortedBy { it.start }
        for (p in sorted) {
            if (p.start > reach) break
            val end = p.end ?: Instant.MAX
            if (end > reach) reach = end
            if (reach >= to) return true
        }
        return reach >= to
    }
}
