package app.fueltracker.ui.log

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.theme.FuelTrackerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LogScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
    }

    @After
    fun tearDown() {
        // The database is not closed here: the composition (and the view model's flows) outlive @After,
        // and a query racing a closed pool fails the test. Robolectric discards it with the test.
        Dispatchers.resetMain()
    }

    private fun show(vm: LogViewModel) = rule.setContent {
        FuelTrackerTheme(dark = false) { LogScreen(vm, repo, prefs, onOpenFillUp = {}, onOpenCost = {}) }
    }

    @Test
    fun swipedFillUpComesBackDisplayedAfterUndo() {
        val id = runBlocking {
            val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
            prefs.setSelectedVehicleId(vid)
            repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2026, 12, 1, 10, 0), 17000.0, 5.0, 100.0, 500.0, true, false, null, null))
        }
        show(LogViewModel(repo, prefs))
        val tag = "log-fillup-$id"
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount(tag) == 1 }
        rule.onNodeWithTag(tag).performTouchInput { swipeLeft() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount(tag) == 0 }
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount(tag) == 1 }
        rule.onNodeWithTag(tag).assertIsDisplayed()
    }

    @Test
    fun emptyStateOnlyForALoadedEmptyList() {
        runBlocking {
            val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
            prefs.setSelectedVehicleId(vid)
        }
        show(LogViewModel(repo, prefs))
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("log-empty") == 1 }
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagCount(t: String): Int =
    onAllNodes(androidx.compose.ui.test.hasTestTag(t)).fetchSemanticsNodes().size
