package app.fueltracker.core.calc

import app.fueltracker.core.model.FillUp
import com.google.common.truth.Truth.assertThat
import java.time.LocalDateTime
import org.junit.Test

class FuelLevelTest {
    private var nextId = 1L

    private fun fill(odo: Double, litres: Double, full: Boolean, day: Long = 1) = FillUp(
        id = nextId++, vehicleId = 1, time = LocalDateTime.of(2026, 1, 1, 0, 0).plusDays(day),
        odometerKm = odo, litres = litres, pricePerLitre = 1.0, totalCost = litres,
        isFull = full, missedPrevious = false, station = null, note = null,
    )

    private val tol = 0.001

    @Test fun briefExample() {
        val r = FuelLevel.estimate(12.0, listOf(fill(17880.0, 8.0, true)), 18192.0, 42.6)!!
        assertThat(r.litres).isWithin(tol).of(4.676)
        assertThat(r.rangeKm).isWithin(0.1).of(199.2)
        assertThat(r.fraction).isWithin(tol).of(4.676 / 12.0)
    }

    @Test fun partialSinceAddsLitres() {
        val f = listOf(fill(17880.0, 8.0, true), fill(18000.0, 2.0, false))
        val r = FuelLevel.estimate(12.0, f, 18192.0, 42.6)!!
        assertThat(r.litres).isWithin(tol).of(6.676)
    }

    @Test fun partialBeforeFullIgnored() {
        val f = listOf(fill(17000.0, 2.0, false), fill(17880.0, 8.0, true))
        assertThat(FuelLevel.estimate(12.0, f, 18192.0, 42.6)!!.litres).isWithin(tol).of(4.676)
    }

    @Test fun cappedAtZeroAndCapacity() {
        val f = listOf(fill(1000.0, 8.0, true))
        val empty = FuelLevel.estimate(12.0, f, 5000.0, 42.6)!!
        assertThat(empty.litres).isEqualTo(0.0)
        assertThat(empty.rangeKm).isEqualTo(0.0)
        val withPartial = listOf(fill(1000.0, 8.0, true), fill(1010.0, 20.0, false))
        val full = FuelLevel.estimate(12.0, withPartial, 1010.0, 42.6)!!
        assertThat(full.litres).isEqualTo(12.0)
        assertThat(full.fraction).isEqualTo(1.0)
    }

    @Test fun odometerBelowFullGivesFullTank() {
        val r = FuelLevel.estimate(12.0, listOf(fill(1000.0, 8.0, true)), 900.0, 42.6)!!
        assertThat(r.litres).isEqualTo(12.0)
    }

    @Test fun lastFullByOdometerThenTime() {
        val f = listOf(fill(2000.0, 8.0, true, day = 1), fill(1000.0, 8.0, true, day = 5))
        assertThat(FuelLevel.estimate(12.0, f, 2100.0, 40.0)!!.litres).isWithin(tol).of(12.0 - 2.5)
    }

    @Test fun nullCases() {
        val f = listOf(fill(1000.0, 8.0, true))
        assertThat(FuelLevel.estimate(12.0, f, 1100.0, null)).isNull()
        assertThat(FuelLevel.estimate(12.0, f, 1100.0, 0.0)).isNull()
        assertThat(FuelLevel.estimate(0.0, f, 1100.0, 40.0)).isNull()
        assertThat(FuelLevel.estimate(12.0, listOf(fill(1000.0, 3.0, false)), 1100.0, 40.0)).isNull()
        assertThat(FuelLevel.estimate(12.0, emptyList(), 1100.0, 40.0)).isNull()
    }
}
