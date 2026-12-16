package app.fueltracker.ui.common

import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.VolumeUnit
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

class FormatTest {
    private var saved: Locale = Locale.getDefault()

    @Before fun pinLocale() { saved = Locale.getDefault(); Locale.setDefault(Locale.US) }
    @After fun restoreLocale() = Locale.setDefault(saved)

    @Test fun economyLitresPer100Km() = assertThat(Format.economy(42.6, EconomyUnit.L_100KM)).isEqualTo("2.35")
    @Test fun economyKmPerLitre() = assertThat(Format.economy(42.6, EconomyUnit.KM_L)).isEqualTo("42.6")

    @Test fun orDashHandlesMissing() {
        assertThat(Format.orDash(null)).isEqualTo("—")
        assertThat(Format.orDash(Double.NaN)).isEqualTo("—")
        assertThat(Format.orDash(Double.POSITIVE_INFINITY)).isEqualTo("—")
        assertThat(Format.orDash(Double.NEGATIVE_INFINITY)).isEqualTo("—")
    }

    @Test fun orDashFormatsNumbers() {
        assertThat(Format.orDash(1234.567)).isEqualTo("1,234.57")
        assertThat(Format.orDash(12.0)).isEqualTo("12")
        assertThat(Format.orDash(0.5)).isEqualTo("0.5")
    }

    @Test fun distanceMilesAndGrouping() {
        assertThat(Format.distance(160.934, DistanceUnit.MI)).isEqualTo("100")
        assertThat(Format.distance(18645.2, DistanceUnit.KM)).isEqualTo("18,645")
    }

    @Test fun volumeTwoDecimals() {
        assertThat(Format.volume(10.0, VolumeUnit.L)).isEqualTo("10.00")
        assertThat(Format.volume(3.78541, VolumeUnit.GAL)).isEqualTo("1.00")
    }

    @Test fun moneyWithExplicitSymbol() {
        assertThat(Format.money(12.0, "€")).isEqualTo("€ 12")
        assertThat(Format.money(12.5, "THB")).isEqualTo("THB 12.50")
        assertThat(Format.money(1234.0, "$")).isEqualTo("$ 1,234")
    }

    @Test fun moneyWithEmptyCurrencyUsesLocaleSymbol() {
        assertThat(Format.money(12.0, "")).isEqualTo("$ 12")
        assertThat(Format.money(3.456, "")).isEqualTo("$ 3.46")
    }
}
