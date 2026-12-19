package app.fueltracker.core.io

import app.fueltracker.core.calc.Mileage
import app.fueltracker.core.model.VehicleType
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class FuelioCsvTest {
    private fun resource(path: String): String? =
        FuelioCsvTest::class.java.getResourceAsStream(path)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }

    private fun sample(): FuelioParseResult = FuelioCsv.parse(resource("/fuelio/sample.csv")!!)

    private val vehicleBlock = "\"## Vehicle\"\n\"Name\",\"DistUnit\",\"FuelUnit\",\"Tank1Capacity\"\n\"Bike\",\"0\",\"0\",\"10.0\"\n"
    private val logHeader = "\"## Log\"\n"

    // ---- sample.csv ---------------------------------------------------------------------

    @Test fun sampleVehicle() {
        val r = sample()
        assertThat(r.warnings).isEmpty()
        assertThat(r.vehicles).hasSize(1)
        val v = r.vehicles[0].vehicle
        assertThat(v.name).isEqualTo("Sample bike")
        assertThat(v.tankCapacityL).isEqualTo(12.0)
        assertThat(v.type).isEqualTo(VehicleType.OTHER)
        assertThat(v.startOdometerKm).isNull()
        assertThat(v.id).isEqualTo(0)
    }

    @Test fun sampleFillUps() {
        val f = sample().vehicles[0].fillUps.sortedBy { it.odometerKm }
        assertThat(f.map { it.odometerKm }).containsExactly(1000.0, 1300.0, 1500.0, 1900.0, 2250.0, 2600.0).inOrder()
        assertThat(f.map { it.litres }).containsExactly(10.0, 4.0, 6.0, 8.0, 7.0, 7.5).inOrder()
        assertThat(f.map { it.totalCost }).containsExactly(1200.0, 480.0, 720.0, 976.0, 861.0, 922.5).inOrder()
        assertThat(f.map { it.pricePerLitre }).containsExactly(120.0, 120.0, 120.0, 122.0, 123.0, 123.0).inOrder()
        assertThat(f.map { it.isFull }).containsExactly(true, false, true, true, true, true).inOrder()
        assertThat(f.map { it.missedPrevious }).containsExactly(false, false, false, true, false, false).inOrder()
        assertThat(f[0].time).isEqualTo(LocalDateTime.of(2026, 1, 5, 8, 0))
        assertThat(f[1].station).isEqualTo("Quick Stop")
        assertThat(f[0].station).isNull()
        assertThat(f[0].note).isNull()
        assertThat(f[4].station).isEqualTo("Shell")
        assertThat(f[4].note).isEqualTo("Rain, \"heavy\"")
        assertThat(f.all { it.id == 0L && it.vehicleId == 0L }).isTrue()
    }

    @Test fun sampleCategoriesAndCosts() {
        val iv = sample().vehicles[0]
        assertThat(iv.categories.map { it.id to it.name })
            .containsExactly(1L to "Service", 2L to "Maintenance", 6L to "Wash")
        assertThat(iv.sourceCategoryIds).containsExactly(1L, "Service", 2L, "Maintenance", 6L, "Wash")
        assertThat(iv.costs).hasSize(4)
        val byTitle = iv.costs.associateBy { it.title }
        assertThat(byTitle.getValue("Oil change").categoryId).isEqualTo(2L)
        assertThat(byTitle.getValue("Oil change").odometerKm).isEqualTo(1100.0)
        assertThat(byTitle.getValue("Oil change").date).isEqualTo(LocalDate.of(2026, 1, 10))
        assertThat(byTitle.getValue("Oil change").repeatEveryMonths).isNull()
        assertThat(byTitle.getValue("Wash").categoryId).isEqualTo(6L)
        assertThat(byTitle.getValue("Wash").odometerKm).isNull()
        assertThat(byTitle.getValue("Wash").note).isEqualTo("Foam, \"deluxe\"\nsecond line")
        assertThat(byTitle.getValue("Misc").odometerKm).isNull()
        assertThat(byTitle.getValue("Service").repeatEveryMonths).isEqualTo(12)
        assertThat(byTitle.getValue("Service").repeatOriginId).isNull()
        assertThat(iv.costs.sumOf { it.amount }).isWithin(0.001).of(3650.0)
    }

    @Test fun sampleMileage() {
        val fillUps = sample().vehicles[0].fillUps.mapIndexed { i, f -> f.copy(id = i + 1L) }
        // 500/10, 350/7 and 350/7.5; the interval after the missed fill-up is excluded.
        assertThat(Mileage.average(fillUps)).isWithin(0.001).of(1200.0 / 24.5)
    }

    // ---- owner.csv ----------------------------------------------------------------------

    private fun ownerText(): String {
        val text = resource("/fuelio/owner.csv")
        assumeTrue("owner.csv not present", text != null)
        return text!!
    }

    @Test fun ownerExport() {
        val r = FuelioCsv.parse(ownerText())
        assertThat(r.warnings).isEmpty()
        val iv = r.vehicles.single()
        assertThat(iv.vehicle.name).isEqualTo("Pulsar n160 FI Abs")
        assertThat(iv.vehicle.tankCapacityL).isEqualTo(14.0)
        assertThat(iv.fillUps).hasSize(48)
        val sorted = iv.fillUps.sortedBy { it.time }
        assertThat(sorted.first().time).isEqualTo(LocalDateTime.of(2024, 8, 9, 17, 19))
        assertThat(sorted.first().odometerKm).isEqualTo(2530.0)
        assertThat(sorted.last().time).isEqualTo(LocalDateTime.of(2026, 12, 16, 15, 46))
        assertThat(sorted.last().odometerKm).isEqualTo(18645.0)
        assertThat(iv.costs).hasSize(12)
        assertThat(iv.categories).hasSize(9)
        assertThat(iv.fillUps.sumOf { it.totalCost }).isWithin(0.01).of(53105.74)
        assertThat(iv.costs.sumOf { it.amount }).isWithin(0.01).of(49660.00)
        assertThat(Mileage.average(iv.fillUps)).isWithin(0.01).of(41.44)
    }

    @Test fun ownerKmPerLitreMatchesFuelio() {
        val iv = FuelioCsv.parse(ownerText()).vehicles.single()
        val fillUps = iv.fillUps.mapIndexed { i, f -> f.copy(id = i + 1L) }
        val odoById = fillUps.associate { it.id to it.odometerKm }
        val computed = Mileage.intervals(fillUps).associate { odoById.getValue(it.closingFillUpId) to it.kmPerLitre }

        val expected = fuelioKmPerLitreByOdo(ownerText())
        assertThat(expected).isNotEmpty()
        for ((odo, kmpl) in expected) {
            assertThat(computed[odo]).isNotNull()
            assertThat(computed[odo]!!).isWithin(0.01).of(kmpl)
        }
    }

    /** Second, independent pass over the raw file: odometer to the `km/l` column, for full rows where it is > 0. */
    private fun fuelioKmPerLitreByOdo(text: String): Map<Double, Double> {
        val rows = text.lines().dropWhile { it != "\"## Log\"" }.drop(1).takeWhile { !it.startsWith("\"## ") }
            .filter { it.isNotBlank() }
            .map { line -> line.split(',').map { it.trim('"') } }
        val header = rows.first()
        val odo = header.indexOf("Odo (km)")
        val full = header.indexOf("Full")
        val kmpl = header.indexOf("km/l (optional)")
        return rows.drop(1)
            .filter { it[full] == "1" && (it[kmpl].toDoubleOrNull() ?: 0.0) > 0.0 }
            .associate { it[odo].toDouble() to it[kmpl].toDouble() }
    }

    @Test fun ownerCosts() {
        val costs = FuelioCsv.parse(ownerText()).vehicles.single().costs
        assertThat(costs.count { it.odometerKm == null }).isEqualTo(7)
        // Looked up by date and numbers only: the owner's free text stays out of tracked files.
        val oil = costs.single { it.date == LocalDate.of(2026, 10, 17) && it.odometerKm == 16700.0 }
        assertThat(oil.title.orEmpty().lowercase()).contains("oil change")
        assertThat(oil.amount).isEqualTo(1200.0)
        // Odometer 0 in Fuelio means "not recorded".
        assertThat(costs.single { it.date == LocalDate.of(2024, 12, 5) && it.amount == 7000.0 }.odometerKm).isNull()
        assertThat(costs.all { it.repeatEveryMonths == null }).isTrue()
    }

    // ---- variants -----------------------------------------------------------------------

    @Test fun reorderedColumnsGiveSameResult() {
        val normal = vehicleBlock + logHeader +
            "\"Data\",\"Odo (km)\",\"Fuel (litres)\",\"Full\",\"Price (optional)\",\"VolumePrice\",\"Missed\",\"City (optional)\"\n" +
            "\"2026-01-02 10:30\",\"500.0\",\"5.0\",\"1\",\"600.0\",\"120.0\",\"1\",\"Town\"\n"
        val reordered = vehicleBlock + logHeader +
            "\"City (optional)\",\"Missed\",\"VolumePrice\",\"Price (optional)\",\"Full\",\"Fuel (litres)\",\"Odo (km)\",\"Data\"\n" +
            "\"Town\",\"1\",\"120.0\",\"600.0\",\"1\",\"5.0\",\"500.0\",\"2026-01-02 10:30\"\n"
        val a = FuelioCsv.parse(normal)
        val b = FuelioCsv.parse(reordered)
        assertThat(b).isEqualTo(a)
        assertThat(a.warnings).isEmpty()
        assertThat(a.vehicles[0].fillUps.single().missedPrevious).isTrue()
    }

    @Test fun dateFormats() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional)\n" +
            "2026-01-02 10:30,1,1,10\n2026-01-03 10:30:45,2,1,10\n2026-01-04,3,1,10\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).isEmpty()
        assertThat(r.vehicles[0].fillUps.map { it.time }).containsExactly(
            LocalDateTime.of(2026, 1, 2, 10, 30),
            LocalDateTime.of(2026, 1, 3, 10, 30, 45),
            LocalDateTime.of(2026, 1, 4, 12, 0),
        ).inOrder()
    }

    @Test fun decimalCommaInQuotes() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional),VolumePrice\n" +
            "2026-01-02,\"1500,5\",\"5,25\",\"630,0\",\"120,0\"\n"
        val f = FuelioCsv.parse(text).vehicles[0].fillUps.single()
        assertThat(f.litres).isEqualTo(5.25)
        assertThat(f.odometerKm).isEqualTo(1500.5)
        assertThat(f.totalCost).isEqualTo(630.0)
        assertThat(f.pricePerLitre).isEqualTo(120.0)
    }

    @Test fun missingPricePerLitreIsCalculated() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional),VolumePrice\n" +
            "2026-01-02,100,5.0,600.0,\n"
        val f = FuelioCsv.parse(text).vehicles[0].fillUps.single()
        assertThat(f.pricePerLitre).isEqualTo(120.0)
        assertThat(f.totalCost).isEqualTo(600.0)
    }

    @Test fun missingTotalIsCalculatedAndZeroCountsAsMissing() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional),VolumePrice\n" +
            "2026-01-02,100,5.0,0.0,120.0\n"
        val f = FuelioCsv.parse(text).vehicles[0].fillUps.single()
        assertThat(f.totalCost).isEqualTo(600.0)
    }

    @Test fun missingBothPricesWarnsWithLineNumber() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional),VolumePrice\n" +
            "2026-01-02,100,5.0,,\n"
        val r = FuelioCsv.parse(text)
        val f = r.vehicles[0].fillUps.single()
        assertThat(f.totalCost).isEqualTo(0.0)
        assertThat(f.pricePerLitre).isEqualTo(0.0)
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("line 6")
    }

    @Test fun unknownSectionWarnsOnce() {
        val text = vehicleBlock + "\"## TripLog\"\n\"a\",\"b\"\n\"1\",\"2\"\n\"3\",\"4\"\n" + logHeader +
            "Data,Odo (km),Fuel (litres),Price (optional)\n2026-01-02,100,5.0,600\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).containsExactly("Skipped unknown section \"TripLog\"")
        assertThat(r.vehicles[0].fillUps).hasSize(1)
    }

    @Test fun categorySectionIsIgnoredSilently() {
        val text = vehicleBlock + "\"## Category\"\n\"IdCategory\",\"Whatever\"\n\"1\",\"Private\"\n"
        assertThat(FuelioCsv.parse(text).warnings).isEmpty()
    }

    @Test fun unknownColumnWarnsOncePerSection() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional),Mood (happy)\n" +
            "2026-01-02,100,5.0,600,good\n2026-01-03,200,5.0,600,bad\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).containsExactly("Ignored unknown column \"Mood (happy)\" in Log")
        assertThat(r.vehicles[0].fillUps).hasSize(2)
    }

    @Test fun badRowsAreSkippedWithLineNumbers() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional)\n" +
            "2026-01-02,100,5.0,600\n" + // line 6, fine
            "2026-01-03,,5.0,600\n" + // line 7, no odometer
            "not a date,100,5.0,600\n" + // line 8
            "2026-01-05,300,,600\n" + // line 9, no litres
            "2026-01-06,abc,5.0,600\n" + // line 10
            "2026-01-07,400,5.0,600\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles[0].fillUps.map { it.odometerKm }).containsExactly(100.0, 400.0).inOrder()
        assertThat(r.warnings).hasSize(4)
        assertThat(r.warnings.map { Regex("line (\\d+)").find(it)!!.groupValues[1].toInt() })
            .containsExactly(7, 8, 9, 10).inOrder()
    }

    @Test fun lineNumbersCountPhysicalLinesInsideQuotedFields() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price (optional),Notes (optional)\n" +
            "2026-01-02,100,5.0,600,\"two\nlines\"\n" + // lines 6-7
            "2026-01-03,,5.0,600,x\n" // line 8
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("line 8")
        assertThat(r.vehicles[0].fillUps.single().note).isEqualTo("two\nlines")
    }

    @Test fun crlfAndBlankLinesAndBom() {
        val text = ("\uFEFF" + vehicleBlock + "\n" + logHeader + "Data,Odo (km),Fuel (litres),Price (optional)\n\n" +
            "2026-01-02,100,5.0,600\n").replace("\n", "\r\n")
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).isEmpty()
        assertThat(r.vehicles[0].vehicle.name).isEqualTo("Bike")
        assertThat(r.vehicles[0].fillUps).hasSize(1)
    }

    @Test fun notAFuelioFile() {
        val r = FuelioCsv.parse("a,b,c\n1,2,3\n")
        assertThat(r).isEqualTo(FuelioParseResult(vehicles = emptyList(), warnings = listOf("Not a Fuelio CSV export")))
        assertThat(FuelioCsv.parse("").warnings).containsExactly("Not a Fuelio CSV export")
    }

    @Test fun missingVehicleSectionUsesDefaultNameWithWarning() {
        val text = logHeader + "Data,Odo (km),Fuel (litres),Price (optional)\n2026-01-02,100,5.0,600\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles.single().vehicle.name).isEqualTo("Imported vehicle")
        assertThat(r.vehicles.single().vehicle.tankCapacityL).isEqualTo(0.0)
        assertThat(r.warnings).hasSize(1)
    }

    @Test fun otherUnitsWarn() {
        val text = "\"## Vehicle\"\nName,DistUnit,FuelUnit,TankCapacity\nBike,1,0,8.5\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles[0].vehicle.tankCapacityL).isEqualTo(8.5)
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("not km/litres")
    }

    @Test fun costRules() {
        val text = vehicleBlock + "\"## CostCategories\"\nCostTypeID,Name\n2,Maintenance\n" +
            "\"## Costs\"\nCostTitle,Date,Odo,CostTypeID,Notes,Cost,RepeatMonths,RemindDate,RemindOdo\n" +
            "Oil,2026-01-10 09:00,\"1,5\",2,,\"900,5\",6,2011-01-01,0\n" +
            "Misc,2026-01-11,-3,2,n,10,0,2011-01-01,0\n" +
            "Broken,2026-01-12,5,2,,,0,2011-01-01,0\n"
        val r = FuelioCsv.parse(text)
        val costs = r.vehicles[0].costs
        assertThat(costs).hasSize(2)
        assertThat(costs[0].amount).isEqualTo(900.5)
        assertThat(costs[0].odometerKm).isEqualTo(1.5)
        assertThat(costs[0].repeatEveryMonths).isEqualTo(6)
        assertThat(costs[0].title).isEqualTo("Oil")
        assertThat(costs[0].note).isNull()
        assertThat(costs[1].odometerKm).isNull()
        assertThat(costs[1].repeatEveryMonths).isNull()
        assertThat(costs[1].date).isEqualTo(LocalDate.of(2026, 1, 11))
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("line 11")
    }

    // ---- hardening ----------------------------------------------------------------------

    private val logCols = "Data,Odo (km),Fuel (litres),Price (optional),VolumePrice,Notes (optional)\n"
    private val costCols = "\"## Costs\"\nCostTitle,Date,Odo,CostTypeID,Notes,Cost,RepeatMonths,RepeatOdo,isIncome,isTemplate\n"

    @Test fun unterminatedQuoteIsReportedAndRowSkipped() {
        val text = vehicleBlock + logHeader + logCols +
            "2026-01-02,100,5.0,600,120,fine\n" + // line 6
            "2026-01-03,200,5.0,600,120,\"never closed\n" + // line 7
            "2026-01-04,300,5.0,600,120,later\n" +
            costCols.replace("\"## Costs\"", "## Costs") + "Oil,2026-01-10,0,2,,900,0,0,0,0\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).contains("Unterminated quoted field starting at line 7; the rest of the file could not be read")
        assertThat(r.vehicles[0].fillUps.map { it.odometerKm }).containsExactly(100.0)
        assertThat(r.vehicles[0].fillUps.none { it.note?.contains("never closed") == true }).isTrue()
    }

    @Test fun incomeTemplateAndRepeatOdoCosts() {
        val text = vehicleBlock + costCols +
            "Salary,2026-01-10,0,2,,900,0,0,1,0\n" + // line 6
            "Tmpl,2026-01-11,0,2,,10,0,0,0,1\n" + // line 6
            "Belt,2026-01-12,0,2,,50,0,5000,0,0\n" // line 7
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles[0].costs.map { it.title }).containsExactly("Belt")
        assertThat(r.warnings).containsExactly(
            "Skipped income entry \"Salary\" on line 6 (income is not supported)",
            "Skipped template entry \"Tmpl\" on line 7",
            "Cost \"Belt\" on line 8 repeats every 5000 km; distance-based repeats are not supported, so it was imported once",
        ).inOrder()
    }

    @Test fun invalidOptionalNumbersKeepTheRow() {
        val text = vehicleBlock + logHeader + logCols +
            "2026-01-02,100,5.0,abc,120,\n" + // line 6: price invalid, recalculated
            "2026-01-03,200,5.0,600,-1,\n" + // line 7: negative price per litre
            costCols + "Oil,2026-01-10,xyz,2,,900,soon,0,0,0\n" // line 10
        val r = FuelioCsv.parse(text)
        val f = r.vehicles[0].fillUps
        assertThat(f).hasSize(2)
        assertThat(f[0].totalCost).isEqualTo(600.0.let { 120.0 * 5.0 })
        assertThat(f[1].totalCost).isEqualTo(600.0)
        assertThat(f[1].pricePerLitre).isEqualTo(120.0)
        val c = r.vehicles[0].costs.single()
        assertThat(c.odometerKm).isNull()
        assertThat(c.repeatEveryMonths).isNull()
        assertThat(r.warnings).containsAtLeast(
            "Ignored invalid Price (optional) value \"abc\" on line 6",
            "Ignored invalid VolumePrice value \"-1\" on line 7",
            "Ignored invalid Odo value \"xyz\" on line 10",
            "Ignored invalid RepeatMonths value \"soon\" on line 10",
        )
    }

    @Test fun repeatedSectionIsSkippedWithWarning() {
        val text = vehicleBlock + "\"## Vehicle\"\nName\nOther\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles[0].vehicle.name).isEqualTo("Bike")
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("repeated section \"Vehicle\"")
    }

    @Test fun lineBeforeAnySectionWarns() {
        val r = FuelioCsv.parse("stray,line\n" + vehicleBlock)
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("line 1")
        assertThat(r.vehicles).hasSize(1)
    }

    @Test fun litresAtOrBelowZeroSkipsRow() {
        val text = vehicleBlock + logHeader + logCols + "2026-01-02,100,0,600,120,\n2026-01-03,200,5,600,120,\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles[0].fillUps.map { it.odometerKm }).containsExactly(200.0)
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("line 6")
    }

    @Test fun vehicleSectionWithSeveralRows() {
        val text = "\"## Vehicle\"\nName,Tank1Capacity\nFirst,9\nSecond,8\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.vehicles.single().vehicle.name).isEqualTo("First")
        assertThat(r.warnings).hasSize(1)
        assertThat(r.warnings[0]).contains("2 rows")
    }

    @Test fun sectionWithNoHeaderRow() {
        val r = FuelioCsv.parse(vehicleBlock + "\"## Log\"\n")
        assertThat(r.vehicles.single().fillUps).isEmpty()
        assertThat(r.warnings).containsExactly("Section \"Log\" at line 4 has no header row")
    }

    @Test fun duplicateNormalisedHeadersWarn() {
        val text = vehicleBlock + logHeader + "Data,Odo (km),Fuel (litres),Price,Price (optional)\n2026-01-02,100,5,600,700\n"
        val r = FuelioCsv.parse(text)
        assertThat(r.warnings).containsExactly("Duplicate column \"Price (optional)\" in Log ignored")
        assertThat(r.vehicles[0].fillUps.single().totalCost).isEqualTo(600.0)
    }
}

