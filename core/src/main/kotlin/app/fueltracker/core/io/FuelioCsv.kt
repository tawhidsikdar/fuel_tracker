package app.fueltracker.core.io

import app.fueltracker.core.calc.FillUpMath
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

data class ImportedVehicle(
    val vehicle: Vehicle,
    val fillUps: List<FillUp>,
    val categories: List<CostCategory>,
    val costs: List<Cost>,
    /** Fuelio's own category id to its name; ids in [costs] are these source ids until remapped. */
    val sourceCategoryIds: Map<Long, String>,
)

data class FuelioParseResult(val vehicles: List<ImportedVehicle>, val warnings: List<String>)

/** Parser for the CSV export Fuelio writes for one vehicle (§8). Columns are found by header name. */
object FuelioCsv {
    private const val NOT_FUELIO = "Not a Fuelio CSV export"
    private const val DEFAULT_VEHICLE_NAME = "Imported vehicle"
    private val NOON: LocalTime = LocalTime.NOON

    private val KNOWN_COLUMNS: Map<String, Set<String>> = mapOf(
        "Vehicle" to setOf(
            "name", "description", "distunit", "fuelunit", "consumptionunit", "importcsvdateformat", "vin",
            "insurance", "plate", "make", "model", "year", "tankcount", "tank1type", "tank2type", "active",
            "tankcapacity", "tank1capacity", "tank2capacity", "fuelunittank2", "fuelconsumptiontank2",
            "guid", "lastupdated",
        ),
        "Log" to setOf(
            "data", "odo", "fuel", "full", "price", "km/l", "latitude", "longitude", "city", "notes", "missed",
            "tanknumber", "fueltype", "volumeprice", "stationid", "excludedistance", "uniqueid", "tankcalc",
            "weather", "guid", "lastupdated",
        ),
        "CostCategories" to setOf("costtypeid", "name", "priority", "color", "guid", "lastupdated"),
        "Costs" to setOf(
            "costtitle", "date", "odo", "costtypeid", "notes", "cost", "flag", "idr", "read", "remindodo",
            "reminddate", "istemplate", "repeatodo", "repeatmonths", "isincome", "uniqueid", "guid", "lastupdated",
        ),
    )

    /** Known to Fuelio but deliberately not imported, and not worth a warning. */
    private val IGNORED_SECTIONS = setOf("Category")

    private class Record(val line: Int, val fields: List<String>)

    private class Section(val name: String, val headerLine: Int, val header: List<String>, val rows: List<Record>) {
        private val index: Map<String, Int> = buildMap {
            header.forEachIndexed { i, h -> putIfAbsent(normalise(h), i) }
        }

        fun rawName(column: String): String = index[column]?.let { header[it].trim() } ?: column

        fun get(row: Record, column: String): String? {
            val i = index[column] ?: return null
            return row.fields.getOrNull(i)
        }
    }

    /** A row that can't be imported; the message ends up in a warning. */
    private class RowError(message: String) : Exception(message)

    fun parse(text: String): FuelioParseResult {
        val warnings = mutableListOf<String>()
        val sections = splitSections(readRecords(text, warnings), warnings)
        val vehicleSection = sections.firstOrNull { it.name == "Vehicle" }
        val logSection = sections.firstOrNull { it.name == "Log" }
        if (vehicleSection == null && logSection == null) {
            return FuelioParseResult(emptyList(), listOf(NOT_FUELIO))
        }

        val vehicle = vehicleSection?.let { parseVehicle(it, warnings) } ?: run {
            warnings += "No Vehicle section found; using the name \"$DEFAULT_VEHICLE_NAME\""
            newVehicle(DEFAULT_VEHICLE_NAME, 0.0)
        }
        val fillUps = logSection?.let { parseLog(it, warnings) } ?: emptyList()
        val categorySection = sections.firstOrNull { it.name == "CostCategories" }
        val categories = categorySection?.let { parseCategories(it, warnings) } ?: emptyList()
        val costs = sections.firstOrNull { it.name == "Costs" }?.let { parseCosts(it, warnings) } ?: emptyList()

        return FuelioParseResult(
            vehicles = listOf(
                ImportedVehicle(
                    vehicle = vehicle,
                    fillUps = fillUps,
                    categories = categories,
                    costs = costs,
                    sourceCategoryIds = categories.associate { it.id to it.name },
                ),
            ),
            warnings = warnings,
        )
    }

    // ---- sections -------------------------------------------------------------------------

    private fun splitSections(records: List<Record>, warnings: MutableList<String>): List<Section> {
        val result = mutableListOf<Section>()
        val seen = mutableSetOf<String>()
        var i = 0
        var stray = false
        while (i < records.size) {
            val first = records[i].fields.firstOrNull().orEmpty()
            if (!first.startsWith("## ")) {
                if (!stray) {
                    warnings += "Ignored line ${records[i].line} outside any section"
                    stray = true
                }
                i++
                continue
            }
            stray = false
            val name = first.removePrefix("## ").trim()
            val start = records[i]
            i++
            val header = records.getOrNull(i)?.takeUnless { it.fields.first().startsWith("## ") }
            if (header != null) i++
            val rows = mutableListOf<Record>()
            while (i < records.size && !records[i].fields.first().startsWith("## ")) {
                rows += records[i]
                i++
            }
            val known = name in KNOWN_COLUMNS
            when {
                name in IGNORED_SECTIONS -> Unit
                !known -> warnings += "Skipped unknown section \"$name\""
                !seen.add(name) -> warnings += "Skipped repeated section \"$name\" at line ${start.line}"
                header == null -> warnings += "Section \"$name\" at line ${start.line} has no header row"
                else -> {
                    val section = Section(name, header.line, header.fields, rows)
                    val knownColumns = KNOWN_COLUMNS.getValue(name)
                    val warned = mutableSetOf<String>()
                    val names = mutableSetOf<String>()
                    for (raw in section.header) {
                        if (!names.add(normalise(raw))) {
                            warnings += "Duplicate column \"$raw\" in $name ignored"
                        } else if (normalise(raw) !in knownColumns && warned.add(raw)) {
                            warnings += "Ignored unknown column \"$raw\" in $name"
                        }
                    }
                    result += section
                }
            }
        }
        return result
    }

    private fun normalise(header: String): String =
        header.trim().lowercase().replace(Regex("\\s*\\([^)]*\\)$"), "").trim()

    // ---- Vehicle --------------------------------------------------------------------------

    private fun newVehicle(name: String, tank: Double) = Vehicle(
        id = 0, name = name, type = VehicleType.OTHER, tankCapacityL = tank, startOdometerKm = null,
    )

    private fun parseVehicle(section: Section, warnings: MutableList<String>): Vehicle {
        val row = section.rows.firstOrNull() ?: run {
            warnings += "Vehicle section has no data row; using the name \"$DEFAULT_VEHICLE_NAME\""
            return newVehicle(DEFAULT_VEHICLE_NAME, 0.0)
        }
        if (section.rows.size > 1) {
            warnings += "Vehicle section has ${section.rows.size} rows; only the first (line ${row.line}) was imported"
        }
        val name = section.get(row, "name")?.trim().orEmpty().ifEmpty {
            warnings += "Vehicle at line ${row.line} has no name; using \"$DEFAULT_VEHICLE_NAME\""
            DEFAULT_VEHICLE_NAME
        }
        val tank = try {
            number(section.get(row, "tank1capacity")) ?: number(section.get(row, "tankcapacity")) ?: 0.0
        } catch (e: RowError) {
            warnings += "Vehicle tank capacity at line ${row.line}: ${e.message}; using 0.0"
            0.0
        }
        fun unitIsNotDefault(column: String) = section.get(row, column)?.trim().orEmpty().let { it.isNotEmpty() && it != "0" }
        if (unitIsNotDefault("distunit") || unitIsNotDefault("fuelunit")) {
            warnings += "Vehicle units are not km/litres; values are imported as-is without conversion"
        }
        return newVehicle(name, tank)
    }

    // ---- Log ------------------------------------------------------------------------------

    private fun parseLog(section: Section, warnings: MutableList<String>): List<FillUp> {
        val result = mutableListOf<FillUp>()
        for (row in section.rows) {
            try {
                result += logRow(section, row, warnings)
            } catch (e: RowError) {
                warnings += "Skipped Log row at line ${row.line}: ${e.message}"
            }
        }
        return result
    }

    private fun logRow(section: Section, row: Record, warnings: MutableList<String>): FillUp {
        val time = dateTime(section.get(row, "data")) ?: throw RowError("missing or unreadable date")
        val odo = number(section.get(row, "odo")) ?: throw RowError("missing odometer")
        val litres = number(section.get(row, "fuel")) ?: throw RowError("missing litres")
        if (litres <= 0.0) throw RowError("litres must be above zero")
        val total = optional(section, row, "price", warnings, allowNegative = false)?.takeIf { it > 0.0 }
        val perLitre = optional(section, row, "volumeprice", warnings, allowNegative = false)?.takeIf { it > 0.0 }

        val amounts = when {
            total != null && perLitre != null -> Pair(perLitre, total)
            total == null && perLitre == null -> {
                warnings += "Log row at line ${row.line} has no price and no price per litre; both set to 0.0"
                Pair(0.0, 0.0)
            }
            else -> FillUpMath.complete(litres, perLitre, total)?.let { Pair(it.pricePerLitre, it.total) }
                ?: throw RowError("could not work out the price")
        }
        return FillUp(
            id = 0,
            vehicleId = 0,
            time = time,
            odometerKm = odo,
            litres = litres,
            pricePerLitre = amounts.first,
            totalCost = amounts.second,
            isFull = section.get(row, "full")?.trim() == "1",
            missedPrevious = section.get(row, "missed")?.trim() == "1",
            station = text(section.get(row, "city")),
            note = text(section.get(row, "notes")),
        )
    }

    // ---- CostCategories -------------------------------------------------------------------

    private fun parseCategories(section: Section, warnings: MutableList<String>): List<CostCategory> {
        val result = mutableListOf<CostCategory>()
        for (row in section.rows) {
            try {
                val id = number(section.get(row, "costtypeid"))?.toLong() ?: throw RowError("missing category id")
                val name = text(section.get(row, "name")) ?: throw RowError("missing category name")
                result += CostCategory(id = id, name = name)
            } catch (e: RowError) {
                warnings += "Skipped CostCategories row at line ${row.line}: ${e.message}"
            }
        }
        return result
    }

    // ---- Costs ----------------------------------------------------------------------------

    private fun parseCosts(section: Section, warnings: MutableList<String>): List<Cost> {
        val result = mutableListOf<Cost>()
        for (row in section.rows) {
            try {
                val title = text(section.get(row, "costtitle"))
                val label = title ?: ""
                if (section.get(row, "isincome")?.trim() == "1") {
                    warnings += "Skipped income entry \"$label\" on line ${row.line} (income is not supported)"
                    continue
                }
                if (section.get(row, "istemplate")?.trim() == "1") {
                    warnings += "Skipped template entry \"$label\" on line ${row.line}"
                    continue
                }
                val date = dateTime(section.get(row, "date"))?.toLocalDate() ?: throw RowError("missing or unreadable date")
                val categoryId = number(section.get(row, "costtypeid"))?.toLong() ?: throw RowError("missing category id")
                val amount = number(section.get(row, "cost")) ?: throw RowError("missing cost")
                val repeat = optional(section, row, "repeatmonths", warnings)?.toInt()?.takeIf { it > 0 }
                val repeatKm = optional(section, row, "repeatodo", warnings)?.takeIf { it > 0.0 }
                if (repeatKm != null) {
                    val km = if (repeatKm == Math.rint(repeatKm)) repeatKm.toLong().toString() else repeatKm.toString()
                    warnings += "Cost \"$label\" on line ${row.line} repeats every $km km; " +
                        "distance-based repeats are not supported, so it was imported once"
                }
                result += Cost(
                    id = 0,
                    vehicleId = 0,
                    date = date,
                    categoryId = categoryId,
                    title = title,
                    amount = amount,
                    odometerKm = optional(section, row, "odo", warnings)?.takeIf { it > 0.0 },
                    note = text(section.get(row, "notes")),
                    repeatEveryMonths = repeat,
                    repeatOriginId = null,
                )
            } catch (e: RowError) {
                warnings += "Skipped Costs row at line ${row.line}: ${e.message}"
            }
        }
        return result
    }

    // ---- values ---------------------------------------------------------------------------

    /** An optional numeric column: empty is missing; invalid text is ignored with a warning and the row is kept. */
    private fun optional(
        section: Section, row: Record, column: String, warnings: MutableList<String>, allowNegative: Boolean = true,
    ): Double? {
        val raw = section.get(row, column)
        val value = try {
            number(raw)
        } catch (_: RowError) {
            null.also { invalid(section, row, column, raw, warnings) }
        } ?: return null
        if (!allowNegative && value < 0.0) {
            invalid(section, row, column, raw, warnings)
            return null
        }
        return value
    }

    private fun invalid(section: Section, row: Record, column: String, raw: String?, warnings: MutableList<String>) {
        warnings += "Ignored invalid ${section.rawName(column)} value \"${raw?.trim()}\" on line ${row.line}"
    }

    private fun text(value: String?): String? = value?.takeIf { it.isNotBlank() }

    /** Null when empty; throws [RowError] when there is text that is not a number. */
    private fun number(value: String?): Double? {
        var s = value?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (',' in s && '.' !in s) s = s.replace(',', '.')
        val d = s.toDoubleOrNull()
        if (d == null || d.isNaN() || d.isInfinite()) throw RowError("unreadable number \"${value!!.trim()}\"")
        return d
    }

    private val DATE_TIME_FORMATS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
    )
    private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun dateTime(value: String?): LocalDateTime? {
        val s = value?.trim().orEmpty()
        if (s.isEmpty()) return null
        for (f in DATE_TIME_FORMATS) {
            try {
                return LocalDateTime.parse(s, f)
            } catch (_: DateTimeParseException) {
            }
        }
        return try {
            LocalDate.parse(s, DATE_FORMAT).atTime(NOON)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    // ---- RFC 4180 reader ------------------------------------------------------------------

    /** Records with the 1-based physical line each one starts on. Blank lines are dropped. */
    private fun readRecords(input: String, warnings: MutableList<String>): List<Record> {
        val text = input.removePrefix("\uFEFF")
        val records = mutableListOf<Record>()
        var fields = mutableListOf<String>()
        val field = StringBuilder()
        var line = 1
        var recordLine = 1
        var inQuotes = false
        var fieldWasQuoted = false
        var i = 0

        fun endRecord() {
            fields += field.toString()
            field.setLength(0)
            val blank = fields.size == 1 && fields[0].isEmpty()
            if (!blank) records += Record(recordLine, fields)
            fields = mutableListOf()
            fieldWasQuoted = false
        }

        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                when {
                    c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                    c == '"' -> inQuotes = false
                    else -> {
                        if (c == '\n') line++
                        field.append(c)
                    }
                }
            } else {
                when {
                    c == '"' && field.isEmpty() && !fieldWasQuoted -> { inQuotes = true; fieldWasQuoted = true }
                    c == ',' -> { fields += field.toString(); field.setLength(0); fieldWasQuoted = false }
                    c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit
                    c == '\n' || c == '\r' -> { endRecord(); line++; recordLine = line }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (inQuotes) {
            warnings += "Unterminated quoted field starting at line $recordLine; the rest of the file could not be read"
        } else if (field.isNotEmpty() || fields.isNotEmpty() || fieldWasQuoted) {
            endRecord()
        }
        return records
    }
}
