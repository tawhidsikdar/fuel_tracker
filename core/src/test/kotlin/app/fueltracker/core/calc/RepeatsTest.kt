package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class RepeatsTest {
    private val insurance = Cost(
        id = 5, vehicleId = 1, date = LocalDate.of(2025, 12, 20), categoryId = 3, title = "Insurance",
        amount = 400.0, odometerKm = 17000.0, note = "yearly", repeatEveryMonths = 12, repeatOriginId = null,
    )

    @Test fun oneCopyWhenDue() {
        val c = Repeats.dueCopies(listOf(insurance), LocalDate.of(2026, 12, 20))
        assertThat(c).hasSize(1)
        with(c[0]) {
            assertThat(id).isEqualTo(0L)
            assertThat(date).isEqualTo(LocalDate.of(2026, 12, 20))
            assertThat(repeatOriginId).isEqualTo(5L)
            assertThat(repeatEveryMonths).isNull()
            assertThat(odometerKm).isNull()
            assertThat(categoryId).isEqualTo(3L)
            assertThat(title).isEqualTo("Insurance")
            assertThat(amount).isEqualTo(400.0)
            assertThat(note).isEqualTo("yearly")
        }
    }

    @Test fun noDuplicateWhenCopyExists() {
        val first = Repeats.dueCopies(listOf(insurance), LocalDate.of(2026, 12, 20))
        assertThat(Repeats.dueCopies(listOf(insurance) + first.map { it.copy(id = 9) }, LocalDate.of(2026, 12, 20)))
            .isEmpty()
    }

    @Test fun nothingBeforeDueDate() {
        assertThat(Repeats.dueCopies(listOf(insurance), LocalDate.of(2026, 12, 19))).isEmpty()
    }

    @Test fun missedPeriodsGetOneCopyEach() {
        val c = Repeats.dueCopies(listOf(insurance), LocalDate.of(2028, 12, 21))
        assertThat(c.map { it.date }).containsExactly(
            LocalDate.of(2026, 12, 20), LocalDate.of(2027, 12, 20), LocalDate.of(2028, 12, 20),
        ).inOrder()
    }

    @Test fun onlyMissingOccurrencesAreFilled() {
        val existing = insurance.copy(id = 9, date = LocalDate.of(2026, 12, 20), repeatEveryMonths = null, repeatOriginId = 5)
        val c = Repeats.dueCopies(listOf(insurance, existing), LocalDate.of(2027, 12, 20))
        assertThat(c.map { it.date }).containsExactly(LocalDate.of(2027, 12, 20))
    }

    @Test fun copiesAndNonRepeatingAreNotOriginals() {
        val plain = insurance.copy(id = 6, repeatEveryMonths = null)
        val zero = insurance.copy(id = 7, repeatEveryMonths = 0)
        val copy = insurance.copy(id = 8, repeatOriginId = 5)
        assertThat(Repeats.dueCopies(listOf(plain, zero, copy), LocalDate.of(2030, 1, 1))).isEmpty()
    }

    @Test fun sortedByDateAcrossOriginals() {
        val monthly = insurance.copy(id = 10, date = LocalDate.of(2026, 10, 1), repeatEveryMonths = 1)
        val c = Repeats.dueCopies(listOf(insurance, monthly), LocalDate.of(2026, 12, 20))
        assertThat(c.map { it.date }).isInOrder()
        assertThat(c).hasSize(3)
    }
}
