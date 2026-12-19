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

    // --- "generated through" marker (final review I1) ---

    @Test fun markerAdvancesToLastGeneratedSlot() {
        val run = Repeats.due(listOf(insurance), LocalDate.of(2028, 1, 1))
        assertThat(run.copies.map { it.date }).containsExactly(LocalDate.of(2026, 12, 20), LocalDate.of(2027, 12, 20)).inOrder()
        assertThat(run.generatedThrough).containsExactly(5L, LocalDate.of(2027, 12, 20))
        assertThat(run.copies.all { it.repeatGeneratedThrough == null }).isTrue()
    }

    @Test fun deletedCopyIsNotRegenerated() {
        // The 2026 copy was generated (marker set) and then deleted by the owner.
        val origin = insurance.copy(repeatGeneratedThrough = LocalDate.of(2026, 12, 20))
        val run = Repeats.due(listOf(origin), LocalDate.of(2027, 6, 1))
        assertThat(run.copies).isEmpty()
        assertThat(run.generatedThrough).isEmpty()
    }

    @Test fun movedCopyDoesNotLeaveASlotToFill() {
        val origin = insurance.copy(repeatGeneratedThrough = LocalDate.of(2026, 12, 20))
        val moved = insurance.copy(id = 9, date = LocalDate.of(2026, 12, 28), repeatEveryMonths = null, repeatOriginId = 5)
        assertThat(Repeats.due(listOf(origin, moved), LocalDate.of(2027, 6, 1)).copies).isEmpty()
    }

    @Test fun editingOriginDateDoesNotStartANewSeries() {
        // Origin moved a year back after its 2026 copy was generated: no copies for the slots before the marker.
        val origin = insurance.copy(date = LocalDate.of(2024, 12, 20), repeatGeneratedThrough = LocalDate.of(2026, 12, 20))
        val copy = insurance.copy(id = 9, date = LocalDate.of(2026, 12, 20), repeatEveryMonths = null, repeatOriginId = 5)
        assertThat(Repeats.due(listOf(origin, copy), LocalDate.of(2027, 6, 1)).copies).isEmpty()
        assertThat(Repeats.due(listOf(origin, copy), LocalDate.of(2027, 12, 20)).copies.map { it.date })
            .containsExactly(LocalDate.of(2027, 12, 20))
    }

    @Test fun importedOriginWithMarkerOnImportDayDoesNotBackFill() {
        val imported = insurance.copy(date = LocalDate.of(2020, 3, 1), repeatGeneratedThrough = LocalDate.of(2026, 12, 19))
        val run = Repeats.due(listOf(imported), LocalDate.of(2026, 12, 19))
        assertThat(run.copies).isEmpty()
        assertThat(Repeats.due(listOf(imported), LocalDate.of(2027, 3, 1)).copies.map { it.date })
            .containsExactly(LocalDate.of(2027, 3, 1))
    }

    @Test fun legacyOriginWithoutMarkerGetsOneFromItsLatestCopy() {
        val copy = insurance.copy(id = 9, date = LocalDate.of(2026, 12, 20), repeatEveryMonths = null, repeatOriginId = 5)
        val run = Repeats.due(listOf(insurance, copy), LocalDate.of(2027, 6, 1))
        assertThat(run.copies).isEmpty()
        assertThat(run.generatedThrough).containsExactly(5L, LocalDate.of(2026, 12, 20))
    }

    @Test fun newOriginWithoutMarkerIsFrozenAtItsOwnDate() {
        val run = Repeats.due(listOf(insurance), LocalDate.of(2026, 1, 1))
        assertThat(run.copies).isEmpty()
        assertThat(run.generatedThrough).containsExactly(5L, LocalDate.of(2025, 12, 20))
    }

    @Test fun duplicateCopiesAreDetachedKeepingTheFirst() {
        val a = insurance.copy(id = 9, date = LocalDate.of(2026, 12, 20), repeatEveryMonths = null, repeatOriginId = 5)
        val b = a.copy(id = 11)
        val other = a.copy(id = 12, date = LocalDate.of(2027, 12, 20))
        val out = Repeats.detachDuplicateCopies(listOf(b, insurance, a, other))
        assertThat(out.map { it.id }).containsExactly(11L, 5L, 9L, 12L).inOrder()
        assertThat(out.first { it.id == 9L }.repeatOriginId).isEqualTo(5L)
        assertThat(out.first { it.id == 11L }.repeatOriginId).isNull()
        assertThat(out.first { it.id == 11L }.amount).isEqualTo(400.0)
        assertThat(out.first { it.id == 12L }.repeatOriginId).isEqualTo(5L)
    }
}
