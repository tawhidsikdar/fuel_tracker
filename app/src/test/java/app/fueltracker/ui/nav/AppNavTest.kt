package app.fueltracker.ui.nav

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelTrackerApp
import app.fueltracker.TestFuelTrackerApp
import app.fueltracker.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestFuelTrackerApp::class)
class AppNavTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** Seeding and tracking reconcile run at app start: let them finish before the test acts. */
    @Before
    fun awaitStartup() = runBlocking { ApplicationProvider.getApplicationContext<FuelTrackerApp>().startup.join() }

    @Test
    fun freshInstallShowsWelcome() {
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Start fresh") > 0 }
        rule.onNodeWithText("Start fresh").assertIsDisplayed()
    }

    @Test
    fun onboardingDoneShowsHomeTab() {
        val app = ApplicationProvider.getApplicationContext<FuelTrackerApp>()
        runBlocking { app.container.prefs.setOnboardingDone(true) }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-Home").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("screen-Home").assertIsDisplayed()
        rule.onNodeWithText("Reminders").assertIsDisplayed() // bottom tabs are shown
    }

    @Test
    fun onboardingImportOpensImportScreen() {
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Import from Fuelio") > 0 }
        rule.onNodeWithText("Import from Fuelio").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-Import").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Choose Fuelio CSV files").assertIsDisplayed()
    }

    @Test
    fun settingsShowsEverySection() {
        val app = ApplicationProvider.getApplicationContext<FuelTrackerApp>()
        runBlocking { app.container.prefs.setOnboardingDone(true) }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-Home").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-Settings").fetchSemanticsNodes().isNotEmpty() }
        listOf(
            "Vehicles", "Units", "Currency", "Refuel alert", "Distance tracking", "Import from Fuelio", "Export CSV",
            "Back up", "Restore", "About",
        ).forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        rule.onNodeWithText("Vehicles").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-Vehicles").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun startingFreshOffersLastDoneOdometerAndDateForOilAndService() {
        val app = ApplicationProvider.getApplicationContext<FuelTrackerApp>()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Start fresh") > 0 }
        rule.onNodeWithText("Start fresh").performClick()
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Honda")
        rule.onNode(hasSetTextAction() and hasText("Tank size (litres)")).performTextInput("12")
        rule.onNode(hasSetTextAction() and hasText("Current odometer (km)")).performTextInput("18645")
        rule.onNodeWithText("Next").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Reminders") > 0 }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("18645").fetchSemanticsNodes().size == 2 }
        val today = java.time.LocalDate.now(app.container.clock)
        rule.onAllNodesWithText("Date: $today").assertCountEquals(2)
        rule.onAllNodesWithText("Last done at (km)").assertCountEquals(2)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(t: String): Int =
    onAllNodesWithText(t).fetchSemanticsNodes().size
