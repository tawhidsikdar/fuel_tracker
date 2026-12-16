package app.fueltracker.core.calc

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import java.time.LocalDate

data class SpendBreakdown(val fuel: Double, val other: Double) {
    val total: Double get() = fuel + other
}

object Spending {
    /** Minimum distance for a meaningful cost per km. */
    private const val MIN_DISTANCE_KM = 100.0

    fun between(fillUps: List<FillUp>, costs: List<Cost>, from: LocalDate, toInclusive: LocalDate): SpendBreakdown =
        SpendBreakdown(
            fuel = fillUps.filter { it.time.toLocalDate() in from..toInclusive }.sumOf { it.totalCost },
            other = costs.filter { it.date in from..toInclusive }.sumOf { it.amount },
        )

    fun overall(fillUps: List<FillUp>, costs: List<Cost>): SpendBreakdown =
        SpendBreakdown(fillUps.sumOf { it.totalCost }, costs.sumOf { it.amount })

    fun firstLogDate(fillUps: List<FillUp>, costs: List<Cost>): LocalDate? =
        (fillUps.map { it.time.toLocalDate() } + costs.map { it.date }).minOrNull()

    fun costPerKm(fillUps: List<FillUp>, costs: List<Cost>, startOdometerKm: Double?): Double? {
        val readings = fillUps.map { it.odometerKm } + costs.mapNotNull { it.odometerKm }
        val highest = readings.maxOrNull() ?: return null
        val lowest = startOdometerKm ?: readings.min()
        val distance = highest - lowest
        if (distance < MIN_DISTANCE_KM) return null
        return overall(fillUps, costs).total / distance
    }
}
