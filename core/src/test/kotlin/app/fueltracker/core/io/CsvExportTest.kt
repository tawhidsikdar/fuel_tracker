package app.fueltracker.core.io

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CsvExportTest {
    private fun fill(station: String? = "Shell", note: String? = null, full: Boolean = true) = FillUp(
        1, 1, LocalDateTime.of(2026, 3, 5, 14, 7), 1234.5, 8.0, 100.0, 800.0, full, false, station, note,
    )

    @Test fun fillUpHeaderAndRow() {
        val out = CsvExport.fillUps(listOf(fill()))
        assertThat(out).isEqualTo(
            "date,odometer_km,litres,price_per_litre,total,full,missed_previous,station,note\n" +
                "2026-03-05 14:07,1234.5,8,100,800,true,false,Shell,\n",
        )
    }

    @Test fun emptyListsGiveHeaderOnly() {
        assertThat(CsvExport.fillUps(emptyList())).isEqualTo(
            "date,odometer_km,litres,price_per_litre,total,full,missed_previous,station,note\n",
        )
        assertThat(CsvExport.costs(emptyList(), emptyList())).isEqualTo(
            "date,category,amount,odometer_km,note,repeat_every_months\n",
        )
    }

    @Test fun nullFieldsAreEmpty() {
        val out = CsvExport.fillUps(listOf(fill(station = null, note = null)))
        assertThat(out.lines()[1]).endsWith(",false,,")
    }

    @Test fun numbersHaveNoExponentOrTrailingZeros() {
        val f = fill().copy(litres = 0.00001, totalCost = 12345678.5, pricePerLitre = 1e10)
        val row = CsvExport.fillUps(listOf(f)).lines()[1]
        assertThat(row).contains(",0.00001,10000000000,12345678.5,")
    }

    @Test fun notesWithCommasQuotesAndNewlinesAreQuoted() {
        val note = "he said \"hi\", twice\nline2"
        val out = CsvExport.fillUps(listOf(fill(note = note)))
        assertThat(out).endsWith(",Shell,\"he said \"\"hi\"\", twice\nline2\"\n")
        val back = parseCsv(out)
        assertThat(back[1][8]).isEqualTo(note)
    }

    @Test fun costsWriteCategoryNameAndUnknownIdIsEmpty() {
        val cats = listOf(CostCategory(5, "Oil, filter"))
        val c = Cost(1, 1, LocalDate.of(2026, 1, 2), 5, "t", 55.5, 1000.0, "n", 6, null)
        val out = CsvExport.costs(listOf(c, c.copy(categoryId = 99, odometerKm = null, note = null, repeatEveryMonths = null)), cats)
        assertThat(out).isEqualTo(
            "date,category,amount,odometer_km,note,repeat_every_months\n" +
                "2026-01-02,\"Oil, filter\",55.5,1000,n,6\n" +
                "2026-01-02,,55.5,,,\n",
        )
    }

    /** Minimal RFC 4180 reader used only to verify round-tripping. */
    private fun parseCsv(s: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val sb = StringBuilder()
        var q = false
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            when {
                q && ch == '"' && i + 1 < s.length && s[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> q = !q
                !q && ch == ',' -> { row.add(sb.toString()); sb.clear() }
                !q && ch == '\n' -> { row.add(sb.toString()); sb.clear(); rows.add(row); row = mutableListOf() }
                else -> sb.append(ch)
            }
            i++
        }
        return rows
    }
}
