package app.fueltracker.ui.nav

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelTrackerApp
import app.fueltracker.TestFuelTrackerApp
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestFuelTrackerApp::class)
class AppNavBackStackTest {
    @get:Rule val rule = createComposeRule()

    /** Seeding and tracking reconcile run at app start: let them finish before the test acts. */
    @Before
    fun awaitStartup() = runBlocking { ApplicationProvider.getApplicationContext<FuelTrackerApp>().startup.join() }

    @Test
    fun tabSwitchingAfterOnboardingKeepsBackStackFlat() {
        var nav: NavHostController? = null
        rule.setContent { nav = rememberNavController(); AppNav(nav!!) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Start fresh").fetchSemanticsNodes().isNotEmpty() }
        val app = ApplicationProvider.getApplicationContext<FuelTrackerApp>()
        rule.runOnUiThread { runBlocking { app.container.prefs.setOnboardingDone(true) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-Home").fetchSemanticsNodes().isNotEmpty() }
        for (tab in listOf("Log", "Stats", "Home")) {
            rule.onNodeWithText(tab).performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("screen-$tab").fetchSemanticsNodes().isNotEmpty() }
        }
        val routes = nav!!.currentBackStack.value.mapNotNull { it.destination.route }
        // Only the graph and Home remain; no other tab and no onboarding beneath Home.
        assertThat(routes.filter { it != "home" && it in listOf("log", "stats", "reminders", "onboarding") }).isEmpty()
        assertThat(routes.count { it == "home" }).isEqualTo(1)
    }
}
