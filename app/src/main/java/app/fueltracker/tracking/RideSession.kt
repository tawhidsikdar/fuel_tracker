package app.fueltracker.tracking

import app.fueltracker.core.tracking.LocationFix
import app.fueltracker.core.tracking.RideDistance
import java.time.Duration
import java.time.Instant

/** A ride the service is currently tracking. GPS fixes live only here, in memory, and go when it ends. */
data class ActiveRide(val auto: Boolean, val start: Instant)

/**
 * Distance plus the no-movement rule for one ride. Not thread-safe: the service feeds it from one thread.
 *
 * "No movement" means the ride is at least [IDLE] old and every fix accepted in the last [IDLE] lies within
 * [IDLE_RADIUS_M] of the latest accepted fix. With no accepted fix at all in that window (no usable GPS), the
 * ride also counts as stopped, so GPS never runs on indefinitely.
 */
class RideSession(val auto: Boolean, val start: Instant) {
    private val distance = RideDistance()
    private val recent = ArrayDeque<LocationFix>()

    val km: Double get() = distance.km

    fun add(fix: LocationFix) {
        if (distance.add(fix)) recent.addLast(fix)
    }

    fun stationary(now: Instant): Boolean {
        if (Duration.between(start, now) < IDLE) return false
        val from = now.minus(IDLE)
        while (recent.isNotEmpty() && recent.first().time < from) recent.removeFirst()
        val latest = recent.lastOrNull() ?: return true
        return recent.all { RideDistance.haversineKm(it.lat, it.lon, latest.lat, latest.lon) * 1000.0 <= IDLE_RADIUS_M }
    }

    companion object {
        val IDLE: Duration = Duration.ofMinutes(5)
        const val IDLE_RADIUS_M = 50.0
    }
}
