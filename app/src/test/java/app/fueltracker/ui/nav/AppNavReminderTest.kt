package app.fueltracker.ui.nav

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelTrackerApp
import app.fueltracker.TestFuelTrackerApp
import app.fueltracker.MainActivity
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestFuelTrackerApp::class)
class AppNavReminderTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** Seeding and tracking reconcile run at app start: let them finish before the test acts. */
    @Before
    fun awaitStartup() = runBlocking { ApplicationProvider.getApplicationContext<FuelTrackerApp>().startup.join() }

    @Test
    fun addingAReminderAttachesToTheVehicleTheListShows() {
        val app = ApplicationProvider.getApplicationContext<FuelTrackerApp>()
        val repo = app.container.repository
        // No selected vehicle is stored: the list falls back to the first active vehicle, and so must the edit route.
        val id = runBlocking { repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 12.0, null)) }
        runBlocking { app.container.prefs.setOnboardingDone(true) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("screen-Home")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Reminders").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("screen-Reminders")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Add reminder").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("reminder-name")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("reminder-name").performTextInput("Chain")
        rule.onNodeWithTag("reminder-interval-km").performTextInput("500")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("screen-Reminders")).fetchSemanticsNodes().isNotEmpty() }
        val saved = runBlocking { repo.reminders(id).first().first { it.kind == ReminderKind.CUSTOM } }
        assertThat(saved.name).isEqualTo("Chain")
    }
}
