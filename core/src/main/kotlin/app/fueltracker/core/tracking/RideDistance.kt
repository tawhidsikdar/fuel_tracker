package app.fueltracker.core.tracking

import java.time.Duration
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class LocationFix(val time: Instant, val lat: Double, val lon: Double, val accuracyM: Float)

/**
 * Accumulates ride distance from GPS fixes, dropping glitches (§7).
 * A fix is rejected when its accuracy is worse than [maxAccuracyM], when it is not later than the
 * last accepted fix, or when reaching it from the last accepted fix would need more than [maxSpeedKmh].
 *
 * Standing still, GPS wanders within its accuracy. So distance is only counted from an "anchor" fix: an
 * accepted fix further from the anchor than max(the sum of both accuracies, [minStepM]) adds that distance and becomes the
 * new anchor; a nearer one is accepted (it still counts as a recent position) but adds nothing.
 *
 * A fix timestamped before [notBefore] (less [START_GRACE] for clock skew) is a cached position from before the
 * ride and is rejected. If the last accepted fix was itself wrong (stale or far off), every real fix after it
 * fails the speed rule; so after [RESEED_AFTER] consecutive speed-rejected fixes that agree with each other, they
 * replace it: tracking restarts from the first of them, the jump to them is not counted.
 */
class RideDistance(
    private val maxAccuracyM: Float = 30f,
    private val maxSpeedKmh: Double = 180.0,
    private val minStepM: Double = 15.0,
    notBefore: Instant? = null,
) {
    private val earliest: Instant? = notBefore?.minus(START_GRACE)
    private var last: LocationFix? = null
    private var anchor: LocationFix? = null
    /** Consecutive speed-rejected fixes that agree with each other, oldest first. */
    private val rejected = ArrayList<LocationFix>()

    var km: Double = 0.0
        private set

    val lastFixTime: Instant? get() = last?.time

    /** Returns true if the fix was accepted. */
    fun add(fix: LocationFix): Boolean {
        if (fix.accuracyM > maxAccuracyM) return false
        if (earliest != null && fix.time < earliest) return false
        val prev = last
        if (prev == null) {
            last = fix
            anchor = fix
            return true
        }
        if (!fix.time.isAfter(prev.time)) return false
        if (!plausible(prev, fix)) {
            val previous = rejected.lastOrNull()
            if (previous != null && (!fix.time.isAfter(previous.time) || !plausible(previous, fix))) rejected.clear()
            rejected += fix
            if (rejected.size < RESEED_AFTER) return false
            val run = rejected.toList()
            rejected.clear()
            last = run.first()
            anchor = run.first()
            run.drop(1).forEach(::advance)
            return true
        }
        rejected.clear()
        advance(fix)
        return true
    }

    /** Whether going from [a] to [b] stays within [maxSpeedKmh]; [b] is later than [a]. */
    private fun plausible(a: LocationFix, b: LocationFix): Boolean {
        val seconds = Duration.between(a.time, b.time).toMillis() / 1000.0
        return haversineKm(a.lat, a.lon, b.lat, b.lon) / (seconds / 3600.0) <= maxSpeedKmh
    }

    private fun advance(fix: LocationFix) {
        last = fix
        val a = anchor ?: fix
        val fromAnchorKm = haversineKm(a.lat, a.lon, fix.lat, fix.lon)
        if (fromAnchorKm * 1000.0 > maxOf(a.accuracyM.toDouble() + fix.accuracyM, minStepM)) {
            km += fromAnchorKm
            anchor = fix
        }
    }

    companion object {
        /** Tolerated clock difference between a fix's time and the ride start. */
        val START_GRACE: Duration = Duration.ofSeconds(30)

        /** Agreeing speed-rejected fixes in a row that replace the last accepted fix. */
        const val RESEED_AFTER = 3

        private const val EARTH_RADIUS_KM = 6371.0088

        /** Great-circle distance between two points, in km. */
        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val p1 = Math.toRadians(lat1)
            val p2 = Math.toRadians(lat2)
            val dp = p2 - p1
            val dl = Math.toRadians(lon2 - lon1)
            val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
            return 2 * EARTH_RADIUS_KM * asin(min(1.0, sqrt(a)))
        }
    }
}
