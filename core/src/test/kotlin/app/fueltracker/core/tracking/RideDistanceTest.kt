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
}
