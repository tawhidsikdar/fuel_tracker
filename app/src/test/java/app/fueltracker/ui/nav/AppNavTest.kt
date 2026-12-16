package app.fueltracker.ui.nav

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelTrackerApp
import app.fueltracker.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = FuelTrackerApp::class)
class AppNavTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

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
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(t: String): Int =
    onAllNodesWithText(t).fetchSemanticsNodes().size
