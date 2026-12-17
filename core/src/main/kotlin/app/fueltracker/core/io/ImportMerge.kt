package app.fueltracker.core.io

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import java.time.LocalDate

data class ImportSummary(
    val fillUps: Int,
    val costs: Int,
    val categories: Int,
    val duplicatesSkipped: Int,
    val totalKm: Double,
    val from: LocalDate?,
    val to: LocalDate?,
    val warnings: List<String>,
)

data class OdometerOnDate(val km: Double, val date: LocalDate)

data class ImportPlan(
    val vehicle: ImportedVehicle,
    val newFillUps: List<FillUp>,
    val newCosts: List<Cost>,
    val newCategories: List<CostCategory>,
    val categoryIdMap: Map<Long, Long?>,
    val summary: ImportSummary,
    val lastOilChange: OdometerOnDate?,
)

object ImportMerge {
    private data class FillUpKey(val date: LocalDate, val odometerTenths: Long, val totalCents: Long)
    private data class CostKey(val date: LocalDate, val amountCents: Long, val category: String)

    /** The category the repository files costs under when their own category is unknown. */
    const val FALLBACK_CATEGORY = "Other"

    private fun normalise(name: String?): String = name?.trim()?.lowercase() ?: ""

    private fun key(f: FillUp) =
        FillUpKey(f.time.toLocalDate(), Math.round(f.odometerKm * 10), Math.round(f.totalCost * 100))

    private fun key(c: Cost, categoryName: String?) =
        CostKey(c.date, Math.round(c.amount * 100), normalise(categoryName))

    fun plan(
        imported: ImportedVehicle,
        existingFillUps: List<FillUp>,
        existingCosts: List<Cost>,
        existingCategories: List<CostCategory>,
        warnings: List<String>,
    ): ImportPlan {
        // Categories: match by trimmed, case-insensitive name; source ids are kept on the new ones.
        val existingByName = LinkedHashMap<String, Long>()
        existingCategories.forEach { existingByName.putIfAbsent(normalise(it.name), it.id) }
        val categoryIdMap = LinkedHashMap<Long, Long?>()
        val newCategories = mutableListOf<CostCategory>()
        for (c in imported.categories) {
            val match = existingByName[normalise(c.name)]
            categoryIdMap[c.id] = match
            if (match == null) newCategories += c
        }

        // Fill-ups
        val seenFillUps = existingFillUps.mapTo(HashSet()) { key(it) }
        val newFillUps = imported.fillUps.filter { seenFillUps.add(key(it)) }
        var duplicates = imported.fillUps.size - newFillUps.size

        // Costs
        val mergeWarnings = mutableListOf<String>()
        val existingNames = existingCategories.associate { it.id to it.name }
        val seenCosts = existingCosts.mapTo(HashSet()) { key(it, existingNames[it.categoryId]) }
        val knownSourceIds = categoryIdMap.keys + imported.sourceCategoryIds.keys
        val newCosts = mutableListOf<Cost>()
        for (c in imported.costs) {
            val known = c.categoryId in knownSourceIds
            // A cost with an unknown category is stored under "Other" (Repository.applyImport), so it is keyed
            // that way too; otherwise importing the same file again would duplicate it.
            val categoryName = imported.sourceCategoryIds[c.categoryId] ?: FALLBACK_CATEGORY.takeUnless { known }
            if (seenCosts.add(key(c, categoryName))) {
                newCosts += c
                if (!known) {
                    categoryIdMap.putIfAbsent(c.categoryId, null)
                    mergeWarnings += "Cost \"${c.title}\" on ${c.date} has unknown category ${c.categoryId}"
                }
            } else {
                duplicates++
            }
        }

        val odometers = imported.fillUps.map { it.odometerKm }
        val dates = imported.fillUps.map { it.time.toLocalDate() } + imported.costs.map { it.date }
        val summary = ImportSummary(
            fillUps = newFillUps.size,
            costs = newCosts.size,
            categories = newCategories.size,
            duplicatesSkipped = duplicates,
            totalKm = if (odometers.size >= 2) odometers.max() - odometers.min() else 0.0,
            from = dates.minOrNull(),
            to = dates.maxOrNull(),
            warnings = warnings + mergeWarnings,
        )

        val lastOilChange = imported.costs
            .filter { it.odometerKm != null && it.title?.contains("oil change", ignoreCase = true) == true }
            .maxWithOrNull(compareBy<Cost>({ it.date }, { it.odometerKm }))
            ?.let { OdometerOnDate(it.odometerKm!!, it.date) }

        return ImportPlan(imported, newFillUps, newCosts, newCategories, categoryIdMap, summary, lastOilChange)
    }
}
