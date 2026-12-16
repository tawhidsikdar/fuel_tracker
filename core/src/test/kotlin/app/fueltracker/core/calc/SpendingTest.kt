package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Test

class SpendingTest {
    private var nextId = 1L

    private fun fill(odo: Double, total: Double, date: LocalDate = LocalDate.of(2026, 3, 10)) = FillUp(
        id = nextId++, vehicleId = 1, time = date.atTime(12, 0),
        odometerKm = odo, litres = 10.0, pricePerLitre = total / 10.0, totalCost = total,
        isFull = true, missedPrevious = false, station = null, note = null,
    )

    private fun cost(amount: Double, odo: Double? = null, date: LocalDate = LocalDate.of(2026, 3, 10)) = Cost(
        id = nextId++, vehicleId = 1, date = date, categoryId = 1, title = null, amount = amount,
        odometerKm = odo, note = null, repeatEveryMonths = null, repeatOriginId = null,
    )

    @Test fun betweenIsInclusiveOfBothEnds() {
        val f = listOf(
            fill(100.0, 10.0, LocalDate.of(2026, 2, 28)),
            fill(200.0, 20.0, LocalDate.of(2026, 3, 1)),
            fill(300.0, 30.0, LocalDate.of(2026, 3, 31)),
            fill(400.0, 40.0, LocalDate.of(2026, 4, 1)),
        )
        val c = listOf(cost(5.0, date = LocalDate.of(2026, 3, 1)), cost(7.0, date = LocalDate.of(2026, 4, 1)))
        val s = Spending.between(f, c, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31))
        assertThat(s.fuel).isWithin(1e-9).of(50.0)
        assertThat(s.other).isWithin(1e-9).of(5.0)
        assertThat(s.total).isWithin(1e-9).of(55.0)
    }

    @Test fun overallAndFirstLogDate() {
        val f = listOf(fill(100.0, 10.0, LocalDate.of(2026, 2, 5)))
        val c = listOf(cost(5.0, date = LocalDate.of(2026, 1, 20)))
        assertThat(Spending.overall(f, c).total).isWithin(1e-9).of(15.0)
        assertThat(Spending.firstLogDate(f, c)).isEqualTo(LocalDate.of(2026, 1, 20))
        assertThat(Spending.firstLogDate(emptyList(), emptyList())).isNull()
    }

    @Test fun costPerKmUsesLowestOdometer() {
        val f = listOf(fill(10000.0, 1000.0))
        val c = listOf(cost(500.0, odo = 10500.0))
        assertThat(Spending.costPerKm(f, c, null)).isWithin(1e-9).of(3.0)
    }

    @Test fun startOdometerReplacesLowestReading() {
        val f = listOf(fill(10000.0, 1000.0))
        val c = listOf(cost(500.0, odo = 10500.0))
        assertThat(Spending.costPerKm(f, c, 0.0)).isWithin(1e-4).of(1500.0 / 10500.0)
    }

    @Test fun shortDistanceOrNoDataIsNull() {
        assertThat(Spending.costPerKm(listOf(fill(1000.0, 50.0), fill(1099.0, 50.0)), emptyList(), null)).isNull()
        assertThat(Spending.costPerKm(emptyList(), emptyList(), null)).isNull()
        assertThat(Spending.costPerKm(emptyList(), listOf(cost(10.0)), null)).isNull()
    }

    @Test fun costOdometersCountAndNullIgnored() {
        val f = listOf(fill(1000.0, 100.0))
        val c = listOf(cost(100.0, odo = 500.0), cost(100.0, odo = null), cost(100.0, odo = 1500.0))
        // range 500..1500 = 1000 km, total 300
        assertThat(Spending.costPerKm(f, c, null)).isWithin(1e-9).of(0.3)
    }
}
