package app.fueltracker.ui.home

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.Lead
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.core.calc.SpendBreakdown
import app.fueltracker.data.DistanceUnit
import app.fueltracker.ui.theme.FuelTrackerTheme
import androidx.compose.material3.Text
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class HomeScreenTest {
    @get:Rule val rule = createComposeRule()

    private val tileLabels = listOf("Mileage", "Cost per km", "Spent this month", "Spent overall", "Oil change", "Next service")

    private fun show(
        ui: HomeUi,
        stats: () -> Unit = {},
        reminder: (Long) -> Unit = {},
        fillUp: () -> Unit = {},
        cost: () -> Unit = {},
    ) = rule.setContent {
        FuelTrackerTheme(dark = false) {
            HomeContent(ui, { Text("My bike") }, stats, reminder, fillUp, cost)
        }
    }

    private val mockupUi = HomeUi(
        vehicleName = "My bike", odometerKm = 18192.0, drivenSinceRefuel = 312.0, rangeKm = 199.0,
        trackingStatus = TrackingStatus.ON, mileage = 42.6, costPerKm = 3.1,
        spentMonth = SpendBreakdown(2640.0, 600.0), spentOverall = 86450.0, since = LocalDate.of(2024, 3, 12),
        oil = ReminderState(620.0, null, Lead.KM, DueState.OK), oilIntervalText = "Every 1,500 km",
        service = ReminderState(1180.0, 41, Lead.KM, DueState.OK), oilId = 7, serviceId = 8,
    )

    @Test
    fun emptyDataShowsEveryTileLabelAndDashes() {
        show(HomeUi(vehicleName = "Empty"))
        rule.onNodeWithText("Estimated · tracking off").assertIsDisplayed()
        tileLabels.forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        // Odometer, gauge number and the five tiles with a number all read as a dash; no "NaN" anywhere.
        rule.onNodeWithTag("tile-Mileage").assertTextContainsAll("—")
        rule.onNodeWithTag("tile-Cost per km").assertTextContainsAll("—")
        rule.onNodeWithTag("tile-Spent this month").assertTextContainsAll("—")
        rule.onNodeWithTag("tile-Spent overall").assertTextContainsAll("—")
        rule.onNodeWithTag("tile-Oil change").assertTextContainsAll("—")
        rule.onNodeWithTag("tile-Next service").assertTextContainsAll("—")
    }

    @Test
    fun mockupValuesAreShown() {
        show(mockupUi)
        rule.onNodeWithText("312").assertIsDisplayed()
        rule.onNodeWithText("188 km to refuel alert").assertIsDisplayed()
        rule.onNodeWithText("GPS tracking on · about 199 km of fuel left").assertIsDisplayed()
        rule.onNodeWithText("18,192 km").assertIsDisplayed()
        rule.onNodeWithTag("tile-Mileage").assertTextContainsAll("42.6", "km/L")
        rule.onNodeWithTag("tile-Spent this month").assertTextContainsAll("Fuel", "other")
        rule.onNodeWithTag("tile-Spent overall").assertTextContainsAll("Since 12 Mar 2024")
        rule.onNodeWithTag("tile-Oil change").assertTextContainsAll("620", "km to go", "Every 1,500 km")
        rule.onNodeWithTag("tile-Next service").assertTextContainsAll("1,180", "km to go", "or in 41 days")
        rule.onNodeWithTag("refuel-banner").assertDoesNotExist()
    }

    @Test
    fun alertFiredShowsBannerAndSentText() {
        show(mockupUi.copy(drivenSinceRefuel = 512.0, alertFired = true))
        rule.onNodeWithText("512 km since you refuelled. Time to fill up?").assertIsDisplayed()
        rule.onNodeWithText("Refuel alert sent").assertIsDisplayed()
    }

    @Test
    fun alertOffHidesBannerAndCountdownButKeepsNumberAndStatus() {
        show(mockupUi.copy(refuelAlertOn = false, alertFired = false, drivenSinceRefuel = 612.0))
        rule.onNodeWithText("612").assertIsDisplayed()
        rule.onNodeWithText("GPS tracking on · about 199 km of fuel left").assertIsDisplayed()
        rule.onNodeWithTag("refuel-banner").assertDoesNotExist()
        rule.onNodeWithText("Refuel alert sent").assertDoesNotExist()
        rule.onNodeWithText("0 km to refuel alert").assertDoesNotExist()
        rule.onNodeWithText("km to refuel alert", substring = true).assertDoesNotExist()
    }

    @Test
    fun tappingTilesAndButtonNavigates() {
        var stats = 0
        val reminders = mutableListOf<Long>()
        var fillUps = 0
        var costs = 0
        show(mockupUi, { stats++ }, { reminders += it }, { fillUps++ }, { costs++ })
        listOf("Mileage", "Cost per km", "Spent this month", "Spent overall").forEach {
            rule.onNodeWithTag("tile-$it").performScrollTo().performClick()
        }
        rule.onNodeWithTag("tile-Oil change").performScrollTo().performClick()
        rule.onNodeWithTag("tile-Next service").performScrollTo().performClick()
        rule.onNodeWithTag("fab-fillup").performClick()
        assertThat(stats).isEqualTo(4)
        assertThat(reminders).containsExactly(7L, 8L).inOrder()
        assertThat(fillUps).isEqualTo(1)
        assertThat(costs).isEqualTo(0)
        rule.onNodeWithTag("fab-fillup").performTouchInput { longClick() }
        assertThat(costs).isEqualTo(1)
        assertThat(fillUps).isEqualTo(1)
    }

    @Test
    fun warningTileShowsDueNowWhenOverdue() {
        val text = reminderTileText(ReminderState(-20.0, null, Lead.KM, DueState.DUE), "Every 1,500 km", DistanceUnit.KM)
        assertThat(text.value).isEqualTo("Due now")
        assertThat(text.warn).isTrue()
        val soon = reminderTileText(ReminderState(250.0, 90, Lead.KM, DueState.SOON), null, DistanceUnit.KM)
        assertThat(soon.warn).isTrue()
        assertThat(soon.value).isEqualTo("250")
        assertThat(soon.note).isEqualTo("or in 90 days")
        val days = reminderTileText(ReminderState(900.0, 10, Lead.DAYS, DueState.SOON), null, DistanceUnit.KM)
        assertThat(days.value).isEqualTo("10")
        assertThat(days.unit).isEqualTo("days to go")
        assertThat(days.note).isEqualTo("or in 900 km")
    }

    @Test
    fun costPerTileFollowsDistanceUnit() {
        show(mockupUi.copy(distanceUnit = DistanceUnit.MI))
        rule.onNodeWithText("Cost per mi").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun gearOpensSettingsWithLargeTarget() {
        var opened = 0
        rule.setContent {
            FuelTrackerTheme(dark = false) {
                HomeContent(mockupUi, { Text("My bike") }, {}, {}, {}, {}, onOpenSettings = { opened++ })
            }
        }
        val node = rule.onNodeWithContentDescription("Settings")
        node.assertIsDisplayed()
        val size = node.fetchSemanticsNode().size
        val density = rule.density.density
        assertThat((size.width / density).toDouble()).isAtLeast(47.9)
        assertThat((size.height / density).toDouble()).isAtLeast(47.9)
        node.performClick()
        assertThat(opened).isEqualTo(1)
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertTextContainsAll(vararg parts: String) {
    val texts = fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)
        ?.joinToString(" ") { it.text }.orEmpty()
    parts.forEach { assertThat(texts).contains(it) }
}
