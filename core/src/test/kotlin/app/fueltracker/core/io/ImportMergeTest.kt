package app.fueltracker.core.io

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ImportMergeTest {
    private val vehicle = Vehicle(0, "Bike", VehicleType.OTHER, 12.0, null)

    private fun fill(day: Int, odo: Double, total: Double, id: Long = 0, hour: Int = 10) = FillUp(
        id, 0, LocalDateTime.of(2026, 1, day, hour, 0), odo, 5.0, total / 5.0, total, true, false, null, null,
    )

    private fun cost(day: Int, catId: Long, amount: Double, title: String? = "t", odo: Double? = null, id: Long = 0) =
        Cost(id, 0, LocalDate.of(2026, 2, day), catId, title, amount, odo, null, null, null)

    private fun imported(
        fillUps: List<FillUp> = emptyList(),
        costs: List<Cost> = emptyList(),
        cats: Map<Long, String> = emptyMap(),
    ) = ImportedVehicle(vehicle, fillUps, cats.map { CostCategory(it.key, it.value) }, costs, cats)

    private fun plan(
        i: ImportedVehicle,
        ef: List<FillUp> = emptyList(),
        ec: List<Cost> = emptyList(),
        ecat: List<CostCategory> = emptyList(),
        w: List<String> = emptyList(),
    ) = ImportMerge.plan(i, ef, ec, ecat, w)

    @Test fun emptyImportAgainstEmpty() {
        val p = plan(imported())
        assertThat(p.summary).isEqualTo(ImportSummary(0, 0, 0, 0, 0.0, null, null, emptyList()))
        assertThat(p.lastOilChange).isNull()
        assertThat(p.categoryIdMap).isEmpty()
    }

    @Test fun summaryTotalsAndDates() {
        val i = imported(
            fillUps = listOf(fill(5, 1000.0, 500.0), fill(9, 1400.0, 600.0), fill(7, 1200.0, 550.0)),
            costs = listOf(cost(1, 1, 10.0), cost(20, 1, 20.0)),
            cats = mapOf(1L to "Service"),
        )
        val p = plan(i, w = listOf("w1"))
        assertThat(p.newFillUps).hasSize(3)
        assertThat(p.newCosts).hasSize(2)
        assertThat(p.newCategories.map { it.name }).containsExactly("Service")
        assertThat(p.summary.fillUps).isEqualTo(3)
        assertThat(p.summary.costs).isEqualTo(2)
        assertThat(p.summary.categories).isEqualTo(1)
        assertThat(p.summary.duplicatesSkipped).isEqualTo(0)
        assertThat(p.summary.totalKm).isEqualTo(400.0)
        assertThat(p.summary.from).isEqualTo(LocalDate.of(2026, 1, 5))
        assertThat(p.summary.to).isEqualTo(LocalDate.of(2026, 2, 20))
        assertThat(p.summary.warnings).containsExactly("w1")
    }

    @Test fun totalKmIsZeroWithFewerThanTwoFillUps() {
        assertThat(plan(imported(fillUps = listOf(fill(5, 1000.0, 500.0)))).summary.totalKm).isEqualTo(0.0)
    }

    @Test fun duplicateFillUpsAgainstExistingAreSkippedAndLocalKept() {
        val existing = listOf(fill(5, 1000.04, 500.004, id = 1, hour = 22), fill(30, 5000.0, 100.0, id = 2))
        val p = plan(imported(fillUps = listOf(fill(5, 1000.0, 500.0), fill(6, 1100.0, 50.0))), ef = existing)
        assertThat(p.newFillUps.map { it.odometerKm }).containsExactly(1100.0)
        assertThat(p.summary.fillUps).isEqualTo(1)
        assertThat(p.summary.duplicatesSkipped).isEqualTo(1)
        // totals still cover all imported fill-ups
        assertThat(p.summary.totalKm).isEqualTo(100.0)
    }

    @Test fun duplicatesWithinTheImportAreSkipped() {
        val p = plan(
            imported(
                fillUps = listOf(fill(5, 1000.0, 500.0), fill(5, 1000.0, 500.0, hour = 18)),
                costs = listOf(cost(1, 1, 10.0), cost(1, 1, 10.0)),
                cats = mapOf(1L to "Service"),
            ),
        )
        assertThat(p.newFillUps).hasSize(1)
        assertThat(p.newCosts).hasSize(1)
        assertThat(p.summary.duplicatesSkipped).isEqualTo(2)
    }

    @Test fun costDuplicateUsesCategoryNameCaseInsensitiveAcrossIds() {
        val ecat = listOf(CostCategory(7, "service"))
        val ec = listOf(cost(3, 7, 99.999, id = 1))
        val i = imported(
            costs = listOf(cost(3, 1, 100.0), cost(3, 2, 100.0)),
            cats = mapOf(1L to "  Service ", 2L to "Tax"),
        )
        val p = plan(i, ec = ec, ecat = ecat)
        assertThat(p.newCosts.map { it.categoryId }).containsExactly(2L)
        assertThat(p.summary.duplicatesSkipped).isEqualTo(1)
    }

    @Test fun categoriesMatchByNameIgnoringCaseAndWhitespace() {
        val ecat = listOf(CostCategory(7, "Service"))
        val i = imported(cats = mapOf(1L to " service", 2L to "Tax"))
        val p = plan(i, ecat = ecat)
        assertThat(p.categoryIdMap).containsExactly(1L, 7L, 2L, null)
        assertThat(p.newCategories).containsExactly(CostCategory(2, "Tax"))
        assertThat(p.summary.categories).isEqualTo(1)
    }

    @Test fun newCostsKeepSourceCategoryId() {
        val i = imported(costs = listOf(cost(1, 2, 10.0)), cats = mapOf(2L to "Tax"))
        assertThat(plan(i).newCosts.single().categoryId).isEqualTo(2L)
    }

    @Test fun unknownCategoryMapsToNullWithWarning() {
        val i = imported(costs = listOf(cost(4, 42, 10.0, title = "Mystery")))
        val p = plan(i, w = listOf("w"))
        assertThat(p.categoryIdMap[42L]).isNull()
        assertThat(p.categoryIdMap.containsKey(42L)).isTrue()
        assertThat(p.newCosts).hasSize(1)
        assertThat(p.summary.warnings).containsExactly("w", "Cost \"Mystery\" on 2026-02-04 has unknown category 42").inOrder()
    }

    @Test fun unknownCategoryReimportIsDuplicateOnceStoredAsOther() {
        // The repository stores a cost with an unknown category under "Other"; importing again must match it.
        val i = imported(costs = listOf(cost(4, 42, 10.0, title = "Mystery")))
        val stored = plan(i).newCosts.map { it.copy(id = 1, categoryId = 7) }
        val again = plan(i, ec = stored, ecat = listOf(CostCategory(7, "Other")))
        assertThat(again.newCosts).isEmpty()
        assertThat(again.summary.duplicatesSkipped).isEqualTo(1)
    }

    @Test fun lastOilChangePicksLatestThenHigherOdometer() {
        val i = imported(
            costs = listOf(
                cost(1, 1, 10.0, "Full OIL CHANGE kit", 500.0),
                cost(10, 1, 11.0, "oil change", 900.0),
                cost(10, 1, 12.0, "Oil Change + filter", 950.0),
                cost(15, 1, 13.0, "Oil change", null),
                cost(20, 1, 14.0, "Tyres", 2000.0),
            ),
            cats = mapOf(1L to "Service"),
        )
        assertThat(plan(i).lastOilChange).isEqualTo(OdometerOnDate(950.0, LocalDate.of(2026, 2, 10)))
    }

    @Test fun lastOilChangeConsidersDuplicatesToo() {
        val ec = listOf(cost(10, 1, 11.0, "oil change", 900.0, id = 1))
        val ecat = listOf(CostCategory(1, "Service"))
        val i = imported(costs = listOf(cost(10, 1, 11.0, "oil change", 900.0)), cats = mapOf(1L to "Service"))
        val p = plan(i, ec = ec, ecat = ecat)
        assertThat(p.newCosts).isEmpty()
        assertThat(p.lastOilChange).isEqualTo(OdometerOnDate(900.0, LocalDate.of(2026, 2, 10)))
    }

    // ---- owner.csv ---------------------------------------------------------------------

    private fun owner(): FuelioParseResult? =
        ImportMergeTest::class.java.getResourceAsStream("/fuelio/owner.csv")
            ?.bufferedReader(Charsets.UTF_8)?.use { FuelioCsv.parse(it.readText()) }

    @Test fun ownerPlanAgainstEmpty() {
        val parsed = owner()
        assumeTrue(parsed != null)
        val p = plan(parsed!!.vehicles.single(), w = parsed.warnings)
        assertThat(p.summary.fillUps).isEqualTo(48)
        assertThat(p.summary.costs).isEqualTo(12)
        assertThat(p.summary.categories).isEqualTo(9)
        assertThat(p.summary.duplicatesSkipped).isEqualTo(0)
        assertThat(p.summary.totalKm).isEqualTo(16115.0)
        assertThat(p.summary.from).isEqualTo(LocalDate.of(2024, 8, 9))
        assertThat(p.summary.to).isEqualTo(LocalDate.of(2026, 12, 16))
        assertThat(p.lastOilChange).isEqualTo(OdometerOnDate(16700.0, LocalDate.of(2026, 10, 17)))
    }

    @Test fun ownerReimportIsAllDuplicates() {
        val parsed = owner()
        assumeTrue(parsed != null)
        val v = parsed!!.vehicles.single()
        val first = plan(v)
        // Simulate the repository: insert categories with fresh ids and remap the costs.
        val inserted = first.newCategories.mapIndexed { n, c -> c.copy(id = 100L + n) }
        val remap = first.newCategories.zip(inserted).associate { (src, ins) -> src.id to ins.id }
        val storedCosts = first.newCosts.map { it.copy(categoryId = remap.getValue(it.categoryId)) }
        val second = plan(v, first.newFillUps, storedCosts, inserted)
        assertThat(second.newFillUps).isEmpty()
        assertThat(second.newCosts).isEmpty()
        assertThat(second.newCategories).isEmpty()
        assertThat(second.summary.duplicatesSkipped).isEqualTo(60)
        assertThat(second.categoryIdMap.values.filterNotNull()).hasSize(9)
    }
}
