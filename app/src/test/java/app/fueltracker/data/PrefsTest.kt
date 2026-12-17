package app.fueltracker.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PrefsTest {
    private fun prefs() = Prefs(ApplicationProvider.getApplicationContext<Context>(), "p-${UUID.randomUUID()}")

    @Test
    fun defaults(): Unit = runBlocking {
        val d = prefs().data.first()
        assertThat(d).isEqualTo(PrefsData())
        assertThat(d.refuelAlertKm).isEqualTo(500.0)
        assertThat(d.refuelAlertOn).isTrue()
        assertThat(d.fuelLowOn).isFalse()
        assertThat(d.fuelLowFraction).isEqualTo(0.15)
        assertThat(d.units).isEqualTo(EconomyUnit.KM_L)
        assertThat(d.distanceUnit).isEqualTo(DistanceUnit.KM)
        assertThat(d.volumeUnit).isEqualTo(VolumeUnit.L)
        assertThat(d.currency).isEqualTo("")
        assertThat(d.onboardingDone).isFalse()
        assertThat(d.selectedVehicleId).isNull()
        assertThat(d.trackedVehicleId).isNull()
        assertThat(d.refuelAlertSentForFillUpId).isNull()
        assertThat(d.fuelLowSentForFillUpId).isNull()
    }

    @Test
    fun settersAndRoundTrip(): Unit = runBlocking {
        val p = prefs()
        p.setSelectedVehicleId(3); p.setTrackedVehicleId(4); p.setTrackingEnabled(true)
        p.setRefuelAlertKm(400.0); p.setRefuelAlertOn(false); p.setFuelLowOn(true); p.setFuelLowFraction(0.2)
        p.setRefuelAlertSentForFillUpId(9); p.setFuelLowSentForFillUpId(11)
        p.setUnits(EconomyUnit.L_100KM); p.setDistanceUnit(DistanceUnit.MI); p.setVolumeUnit(VolumeUnit.GAL)
        p.setCurrency("GBP"); p.setOnboardingDone(true)
        val d = p.data.first()
        assertThat(d.selectedVehicleId).isEqualTo(3L)
        assertThat(d.trackedVehicleId).isEqualTo(4L)
        assertThat(d.trackingEnabled).isTrue()
        assertThat(d.refuelAlertKm).isEqualTo(400.0)
        assertThat(d.refuelAlertOn).isFalse()
        assertThat(d.fuelLowOn).isTrue()
        assertThat(d.fuelLowFraction).isEqualTo(0.2)
        assertThat(d.refuelAlertSentForFillUpId).isEqualTo(9L)
        assertThat(d.fuelLowSentForFillUpId).isEqualTo(11L)
        assertThat(d.units).isEqualTo(EconomyUnit.L_100KM)
        assertThat(d.distanceUnit).isEqualTo(DistanceUnit.MI)
        assertThat(d.volumeUnit).isEqualTo(VolumeUnit.GAL)
        assertThat(d.currency).isEqualTo("GBP")
        assertThat(d.onboardingDone).isTrue()

        val map = p.asMap()
        val q = prefs()
        q.restore(map)
        assertThat(q.data.first()).isEqualTo(d)

        p.setSelectedVehicleId(null)
        assertThat(p.data.first().selectedVehicleId).isNull()
    }

    @Test
    fun restoreReplacesExistingAndIgnoresUnknownKeys(): Unit = runBlocking {
        val p = prefs()
        p.setCurrency("EUR"); p.setTrackingEnabled(true)
        p.restore(mapOf("currency" to "USD", "bogus" to "x", "refuelAlertKm" to "oops"))
        val d = p.data.first()
        assertThat(d.currency).isEqualTo("USD")
        assertThat(d.trackingEnabled).isFalse()
        assertThat(d.refuelAlertKm).isEqualTo(500.0)
    }
}
