package app.fueltracker.ui.nav

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.fueltracker.FuelTrackerApp
import app.fueltracker.TestFuelTrackerApp
import app.fueltracker.MainActivity
import org.junit.Before
import kotlinx.coroutines.runBlocking
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestFuelTrackerApp::class)
class AppNavTrackingTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** Seeding and tracking reconcile run at app start: let them finish before the test acts. */
    @Before
    fun awaitStartup() = runBlocking { ApplicationProvider.getApplicationContext<FuelTrackerApp>().startup.join() }

    private fun waitFor(tag: String) =
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun settingsLinksToDistanceTrackingAndRides() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<FuelTrackerApp>()
        kotlinx.coroutines.runBlocking { app.container.prefs.setOnboardingDone(true) }
        waitFor("screen-Home")
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Settings")).performClick()
        waitFor("screen-Settings")
        rule.onNodeWithText("Distance tracking").performScrollTo().performClick()
        waitFor("screen-TrackingSettings")
        rule.onNodeWithText("Track rides automatically").assertExists()
        rule.onNodeWithText("Location").assertExists()
        rule.onNodeWithText("Background location").assertExists()
        rule.onNodeWithText("Physical activity").assertExists()
        rule.onNodeWithText("Notifications").assertExists()
        rule.onNodeWithText("Start ride now").performScrollTo().assertExists()
        rule.onNodeWithText("Rides (last 30 days)").performScrollTo().performClick()
        waitFor("screen-Rides")
    }
}
