package app.fueltracker.core.calc

import app.fueltracker.core.model.FillUp
import com.google.common.truth.Truth.assertThat
import java.time.LocalDateTime
import org.junit.Test

class MileageTest {
    private var nextId = 1L

    private fun fill(odo: Double, litres: Double, full: Boolean, missed: Boolean = false, day: Int = 1) = FillUp(
        id = nextId++, vehicleId = 1, time = LocalDateTime.of(2026, 1, 1, 0, 0).plusDays(day.toLong()),
        odometerKm = odo, litres = litres, pricePerLitre = 1.0, totalCost = litres,
        isFull = full, missedPrevious = missed, station = null, note = null,
    )

    @Test fun simpleFullToFull() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1200.0, 4.0, true))
        val i = Mileage.intervals(f)
        assertThat(i).hasSize(1)
        assertThat(i[0].distanceKm).isEqualTo(200.0)
        assertThat(i[0].litres).isEqualTo(4.0)
        assertThat(i[0].kmPerLitre).isEqualTo(50.0)
        assertThat(i[0].closingFillUpId).isEqualTo(f[1].id)
        assertThat(Mileage.average(f)).isEqualTo(50.0)
    }

    @Test fun partialInsideIntervalCountsLitres() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1100.0, 2.0, false), fill(1300.0, 3.0, true))
        val i = Mileage.intervals(f)
        assertThat(i).hasSize(1)
        assertThat(i[0].distanceKm).isEqualTo(300.0)
        assertThat(i[0].litres).isEqualTo(5.0)
        assertThat(i[0].kmPerLitre).isEqualTo(60.0)
    }

    @Test fun missedPreviousInvalidatesInterval() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1200.0, 4.0, true, missed = true))
        val i = Mileage.intervals(f)
        assertThat(i).hasSize(1)
        assertThat(i[0].valid).isFalse()
        assertThat(i[0].kmPerLitre).isNull()
        assertThat(Mileage.average(f)).isNull()
    }

    @Test fun missedOnPartialInsideIntervalInvalidates() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1100.0, 2.0, false, missed = true), fill(1300.0, 3.0, true))
        assertThat(Mileage.intervals(f)[0].valid).isFalse()
    }

    @Test fun missedOnOpeningFillUpDoesNotInvalidate() {
        val f = listOf(fill(1000.0, 5.0, true, missed = true), fill(1200.0, 4.0, true))
        assertThat(Mileage.average(f)).isEqualTo(50.0)
    }

    @Test fun averageIsTotalKmOverTotalLitres() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1200.0, 4.0, true), fill(1500.0, 5.0, true))
        val i = Mileage.intervals(f)
        assertThat(i.map { it.kmPerLitre }).containsExactly(50.0, 60.0).inOrder()
        assertThat(Mileage.average(f)!!).isWithin(1e-9).of(500.0 / 9.0)
    }

    @Test fun invalidIntervalExcludedFromAverage() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1200.0, 4.0, true), fill(1500.0, 5.0, true, missed = true))
        assertThat(Mileage.average(f)).isEqualTo(50.0)
    }

    @Test fun unsortedInputGivesSameResult() {
        val sorted = listOf(fill(1000.0, 5.0, true, day = 1), fill(1100.0, 2.0, false, day = 2), fill(1300.0, 3.0, true, day = 3))
        val shuffled = listOf(sorted[2], sorted[0], sorted[1])
        assertThat(Mileage.intervals(shuffled)).isEqualTo(Mileage.intervals(sorted))
        assertThat(Mileage.average(shuffled)).isEqualTo(Mileage.average(sorted))
    }

    @Test fun sameOdometerTiesBrokenByTime() {
        val a = fill(1000.0, 5.0, true, day = 1)
        val b = fill(1000.0, 1.0, false, day = 2)
        val c = fill(1200.0, 4.0, true, day = 3)
        val i = Mileage.intervals(listOf(c, b, a))
        assertThat(i).hasSize(1)
        assertThat(i[0].litres).isEqualTo(5.0)
    }

    @Test fun emptySingleOrOnlyPartialsGiveNothing() {
        assertThat(Mileage.intervals(emptyList())).isEmpty()
        assertThat(Mileage.average(emptyList())).isNull()
        val one = listOf(fill(1000.0, 5.0, true))
        assertThat(Mileage.intervals(one)).isEmpty()
        assertThat(Mileage.average(one)).isNull()
        val partials = listOf(fill(1000.0, 5.0, false), fill(1100.0, 3.0, false))
        assertThat(Mileage.intervals(partials)).isEmpty()
        assertThat(Mileage.average(partials)).isNull()
    }

    @Test fun partialsBeforeFirstFullAreIgnored() {
        val f = listOf(fill(800.0, 9.0, false), fill(900.0, 9.0, false), fill(1000.0, 5.0, true), fill(1200.0, 4.0, true))
        val i = Mileage.intervals(f)
        assertThat(i).hasSize(1)
        assertThat(i[0].litres).isEqualTo(4.0)
        assertThat(Mileage.average(f)).isEqualTo(50.0)
    }

    @Test fun trailingPartialsAfterLastFullAreIgnored() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1200.0, 4.0, true), fill(1250.0, 2.0, false))
        assertThat(Mileage.intervals(f)).hasSize(1)
    }

    @Test fun zeroLitresGivesNullKmPerLitreAndNoAverage() {
        val f = listOf(fill(1000.0, 5.0, true), fill(1200.0, 0.0, true))
        assertThat(Mileage.intervals(f)[0].kmPerLitre).isNull()
        assertThat(Mileage.average(f)).isNull()
    }
}
