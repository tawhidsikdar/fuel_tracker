package app.fueltracker.core.calc

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FillUpMathTest {
    @Test fun totalFromLitresAndPrice() {
        assertThat(FillUpMath.complete(2.0, 120.0, null)).isEqualTo(FuelAmounts(2.0, 120.0, 240.0))
    }

    @Test fun litresFromPriceAndTotal() {
        assertThat(FillUpMath.complete(null, 120.0, 240.0)!!.litres).isEqualTo(2.0)
    }

    @Test fun priceFromLitresAndTotal() {
        assertThat(FillUpMath.complete(2.0, null, 241.0)!!.pricePerLitre).isEqualTo(120.5)
    }

    @Test fun roundsLitresToThreeDecimals() {
        assertThat(FillUpMath.complete(null, 3.0, 10.0)!!.litres).isEqualTo(3.333)
    }

    @Test fun roundsMoneyToTwoDecimals() {
        assertThat(FillUpMath.complete(3.0, null, 10.0)!!.pricePerLitre).isEqualTo(3.33)
        assertThat(FillUpMath.complete(1.234, 1.11, null)!!.total).isEqualTo(1.37)
    }

    @Test fun fewerThanTwoValuesIsNull() {
        assertThat(FillUpMath.complete(null, null, null)).isNull()
        assertThat(FillUpMath.complete(2.0, null, null)).isNull()
        assertThat(FillUpMath.complete(null, 120.0, null)).isNull()
        assertThat(FillUpMath.complete(null, null, 240.0)).isNull()
    }

    @Test fun nonPositiveValueIsNull() {
        assertThat(FillUpMath.complete(0.0, 120.0, null)).isNull()
        assertThat(FillUpMath.complete(2.0, -1.0, null)).isNull()
        assertThat(FillUpMath.complete(null, 120.0, 0.0)).isNull()
        assertThat(FillUpMath.complete(2.0, 120.0, -5.0)).isNull()
        assertThat(FillUpMath.complete(-2.0, 120.0, 240.0)).isNull()
    }

    @Test fun allThreePresentReturnedUnchanged() {
        assertThat(FillUpMath.complete(2.0, 120.0, 250.0)).isEqualTo(FuelAmounts(2.0, 120.0, 250.0))
    }
}
