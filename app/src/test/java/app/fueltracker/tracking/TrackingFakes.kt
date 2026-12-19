package app.fueltracker.tracking

import app.fueltracker.core.tracking.LocationFix
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand. */
class FakeClock(@Volatile var now: Instant, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = FakeClock(now, zone)
    override fun instant(): Instant = now
}

/** A [LocationSource] that emits only the fixes the test scripts. */
class FakeLocationSource : LocationSource {
    @Volatile private var listener: ((LocationFix) -> Unit)? = null
    @Volatile var startCount = 0
    @Volatile var stopCount = 0
    val running: Boolean get() = listener != null

    override fun start(onFix: (LocationFix) -> Unit) { startCount++; listener = onFix }
    override fun stop() { stopCount++; listener = null }

    /** Delivers [fix] if updates are running; after the ride has ended it is dropped, as the real source would. */
    fun emit(fix: LocationFix) { listener?.invoke(fix) }
}

class FakeTransitions : TransitionRegistration {
    @Volatile var registered = false
    @Volatile var registerCount = 0
    /** When set, the next registrations fail (reported through the failure callback, as Play Services does). */
    @Volatile var failRegistration = false
    override fun register(onFailure: () -> Unit) {
        registerCount++
        if (failRegistration) onFailure() else registered = true
    }
    override fun unregister() { registered = false }
}

/** Polls [condition] until it holds or [timeoutMs] passes; the service and receivers work off the test thread. */
fun await(timeoutMs: Long = 5_000, message: String = "condition", condition: () -> Boolean) {
    val until = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() > until) throw AssertionError("Timed out waiting for $message")
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        Thread.sleep(10)
    }
}
