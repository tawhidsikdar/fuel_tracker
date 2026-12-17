package app.fueltracker.core.tracking

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import org.junit.Test

class RideDistanceTest {
    private val t0 = Instant.parse("2026-03-01T10:00:00Z")

    // Degrees of latitude per 100 m along a meridian (R = 6371.0088 km).
    private val deg100m = 0.1 / (6371.0088 * Math.PI / 180.0)

    private fun fix(sec: Long, metres: Double, acc: Float = 5f, base: Instant = t0) =
        LocationFix(base.plusSeconds(sec), 12.0 + deg100m * metres / 100.0, 77.0, acc)

    @Test fun threeFixesAlongLineAddUpToTwoHundredMetres() {
        val r = RideDistance()
        assertThat(r.add(fix(0, 0.0))).isTrue()
        assertThat(r.add(fix(10, 100.0))).isTrue()
        assertThat(r.add(fix(20, 200.0))).isTrue()
        assertThat(r.km).isWithin(0.002).of(0.2)
    }

    @Test fun firstFixOnlySetsStartPoint() {
        val r = RideDistance()
        assertThat(r.lastFixTime).isNull()
        assertThat(r.add(fix(0, 0.0))).isTrue()
        assertThat(r.km).isEqualTo(0.0)
        assertThat(r.lastFixTime).isEqualTo(t0)
    }

    @Test fun poorAccuracyIsRejected() {
        val r = RideDistance()
        r.add(fix(0, 0.0))
        assertThat(r.add(fix(10, 100.0, acc = 50f))).isFalse()
        assertThat(r.km).isEqualTo(0.0)
        assertThat(r.lastFixTime).isEqualTo(t0)
    }

    @Test fun exactlyThirtyMetresAccuracyIsAccepted() {
        val r = RideDistance()
        assertThat(r.add(fix(0, 0.0, acc = 30f))).isTrue()
        assertThat(r.add(fix(10, 100.0, acc = 30f))).isTrue()
        assertThat(r.add(fix(20, 200.0, acc = 30.1f))).isFalse()
    }

    @Test fun poorAccuracyFirstFixDoesNotStartRide() {
        val r = RideDistance()
        assertThat(r.add(fix(0, 0.0, acc = 80f))).isFalse()
        assertThat(r.lastFixTime).isNull()
    }

    @Test fun twoKmJumpIsRejectedAndNextFixMeasuresFromLastAccepted() {
        val r = RideDistance()
        r.add(fix(0, 0.0))
        assertThat(r.add(fix(5, 2000.0))).isFalse()
        assertThat(r.km).isEqualTo(0.0)
        assertThat(r.lastFixTime).isEqualTo(t0)
        assertThat(r.add(fix(10, 100.0))).isTrue()
        assertThat(r.km).isWithin(0.001).of(0.1)
        assertThat(r.lastFixTime).isEqualTo(t0.plusSeconds(10))
    }

    @Test fun duplicateOrOutOfOrderFixIsRejected() {
        val r = RideDistance()
        r.add(fix(10, 0.0))
        assertThat(r.add(fix(10, 50.0))).isFalse()
        assertThat(r.add(fix(5, 50.0))).isFalse()
        assertThat(r.km).isEqualTo(0.0)
    }

    @Test fun rideAcrossMidnightAddsUpNormally() {
        val base = Instant.parse("2026-03-01T23:59:50Z")
        val r = RideDistance()
        r.add(fix(0, 0.0, base = base))
        r.add(fix(10, 100.0, base = base)) // 00:00:00 next day
        r.add(fix(20, 200.0, base = base))
        assertThat(r.km).isWithin(0.002).of(0.2)
    }

    // Degrees of longitude per metre at latitude 12.
    private val degLonPerM = deg100m / 100.0 / Math.cos(Math.toRadians(12.0))

    @Test fun standingStillWithFourteenMetreJitterAddsAlmostNothing() {
        val r = RideDistance()
        // Five minutes at 5 s, alternating 14 m east and back, 8 m accuracy: every fix passes the filters and stays
        // a recent position, but none moves further than 8 + 8 = 16 m from the anchor.
        for (i in 0..60) {
            val east = if (i % 2 == 0) 0.0 else 14.0
            assertThat(r.add(LocationFix(t0.plusSeconds(i * 5L), 12.0, 77.0 + east * degLonPerM, 8f))).isTrue()
        }
        assertThat(r.km).isLessThan(0.05)
    }

    @Test fun straightTwoKmRideAtFortyKmhMeasuresWithinTwoPercent() {
        val r = RideDistance()
        // 40 km/h = 55.6 m per 5 s fix; 36 fixes cover 2,000 m. Accuracy alternates 5 and 10 m.
        val step = 2000.0 / 36
        for (i in 0..36) r.add(fix(i * 5L, i * step, acc = if (i % 2 == 0) 5f else 10f))
        assertThat(r.km).isWithin(0.04).of(2.0)
    }

    @Test fun slowCreepIsCountedOnceItLeavesTheJitterRadius() {
        val r = RideDistance()
        // 4 m per fix stays inside the 15 m radius each time, but every 16 m is counted once reached:
        // 32 of the 40 m, the last 8 m still pending.
        for (i in 0..10) r.add(fix(i * 5L, i * 4.0))
        assertThat(r.km).isWithin(0.002).of(0.032)
    }
}
