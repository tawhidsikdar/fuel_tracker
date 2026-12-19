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
 * "No movement" for a given idle time means the ride is at least that old and every fix accepted within it lies
 * within [IDLE_RADIUS_M] of the latest accepted fix. With no accepted fix at all in that window (no usable GPS),
 * the ride also counts as stopped, so GPS never runs on indefinitely. The service picks the idle time:
 * [IDLE_DETECTED] while Activity Recognition still says we are riding (a traffic jam), else [IDLE].
 */
class RideSession(val auto: Boolean, val start: Instant) {
    private val distance = RideDistance(notBefore = start)
    private val recent = ArrayDeque<LocationFix>()

    val km: Double get() = distance.km

    fun add(fix: LocationFix) {
        if (distance.add(fix)) recent.addLast(fix)
    }

    fun stationary(now: Instant, idle: Duration = IDLE): Boolean {
        if (Duration.between(start, now) < idle) return false
        // Keep the longest window, so switching between idle times never loses a fix.
        val keepFrom = now.minus(maxOf(idle, IDLE_DETECTED))
        while (recent.isNotEmpty() && recent.first().time < keepFrom) recent.removeFirst()
        val from = now.minus(idle)
        val window = recent.filter { it.time >= from }
        val latest = window.lastOrNull() ?: return true
        return window.all { RideDistance.haversineKm(it.lat, it.lon, latest.lat, latest.lon) * 1000.0 <= IDLE_RADIUS_M }
    }

    companion object {
        val IDLE: Duration = Duration.ofMinutes(5)
        val IDLE_DETECTED: Duration = Duration.ofMinutes(10)
        const val IDLE_RADIUS_M = 50.0
    }
}
