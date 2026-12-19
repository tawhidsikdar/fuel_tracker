package app.fueltracker.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.VolumeUnit
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    private val vms = TestViewModels()

    @After fun clearViewModels() = vms.clear()
    private lateinit var prefs: Prefs

    @Before
    fun setUp() {
        prefs = Prefs(ApplicationProvider.getApplicationContext<Context>(), "prefs-${UUID.randomUUID()}")
    }

    private fun vm() = vms.own(SettingsViewModel(prefs))

    @Test
    fun unitsAndCurrencyAreSaved(): Unit = runBlocking {
        val vm = vm()
        vm.setDistanceUnit(DistanceUnit.MI)
        vm.setVolumeUnit(VolumeUnit.GAL)
        vm.setEconomyUnit(EconomyUnit.L_100KM)
        vm.setCurrency("  Rs ")
        val p = prefs.data.first()
        assertThat(p.distanceUnit).isEqualTo(DistanceUnit.MI)
        assertThat(p.volumeUnit).isEqualTo(VolumeUnit.GAL)
        assertThat(p.units).isEqualTo(EconomyUnit.L_100KM)
        assertThat(p.currency).isEqualTo("Rs")
        vm.setCurrency("")
        assertThat(prefs.data.first().currency).isEmpty()
    }

    @Test
    fun refuelAlertDistanceMustBePositive(): Unit = runBlocking {
        val vm = vm()
        assertThat(vm.setRefuelAlertDistance("0")).isFalse()
        assertThat(vm.setRefuelAlertDistance("-3")).isFalse()
        assertThat(vm.setRefuelAlertDistance("abc")).isFalse()
        assertThat(prefs.data.first().refuelAlertKm).isEqualTo(500.0)
        assertThat(vm.setRefuelAlertDistance("450")).isTrue()
        assertThat(prefs.data.first().refuelAlertKm).isEqualTo(450.0)
    }

    @Test
    fun refuelAlertDistanceInMilesIsStoredInKm(): Unit = runBlocking {
        prefs.setDistanceUnit(DistanceUnit.MI)
        assertThat(vm().setRefuelAlertDistance("100")).isTrue()
        assertThat(prefs.data.first().refuelAlertKm).isWithin(0.001).of(160.934)
    }

    @Test
    fun fuelLowPercentMustBeBetweenZeroAndHundred(): Unit = runBlocking {
        val vm = vm()
        assertThat(vm.setFuelLowPercent("0")).isFalse()
        assertThat(vm.setFuelLowPercent("100")).isFalse()
        assertThat(vm.setFuelLowPercent("x")).isFalse()
        assertThat(prefs.data.first().fuelLowFraction).isEqualTo(0.15)
        assertThat(vm.setFuelLowPercent("20")).isTrue()
        assertThat(prefs.data.first().fuelLowFraction).isWithin(1e-9).of(0.20)
    }

    @Test
    fun switchesAreSaved(): Unit = runBlocking {
        val vm = vm()
        vm.setRefuelAlertOn(false)
        vm.setFuelLowOn(true)
        val p = prefs.data.first()
        assertThat(p.refuelAlertOn).isFalse()
        assertThat(p.fuelLowOn).isTrue()
    }
}
