package app.fueltracker.ui.stats

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import app.fueltracker.testing.AfterAll
import app.fueltracker.testing.TestViewModels
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StatsScreenTest {
    private val vms = TestViewModels()
    private val rule = createComposeRule()

    /** Outside the Compose rule, so the composition is gone before the view models are cleared and the database closed. */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(
        AfterAll {
            vms.clear()
            if (::db.isInitialized) db.close()
            Dispatchers.resetMain()
        },
    ).around(rule)
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private val clock = Clock.fixed(Instant.parse("2026-12-17T09:00:00Z"), ZoneOffset.UTC)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
    }

    private fun show() {
        val vm = vms.own(StatsViewModel(repo, prefs, clock))
        rule.setContent { FuelTrackerTheme(dark = false) { StatsScreen(vm, repo, prefs) } }
    }

    @Test
    fun tappingABarSelectsItAndShowsItsValue() {
        runBlocking {
            val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
            prefs.setSelectedVehicleId(vid)
            repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2026, 11, 14, 10, 0), 17000.0, 5.0, 100.0, 500.0, true, false, null, null))
            repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2026, 12, 1, 10, 0), 17213.0, 5.0, 120.0, 600.0, true, false, null, null))
        }
        show()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("bar-2026-11") == 1 }
        rule.onNodeWithTag("stats-headline").assertTextContains("600", substring = true)
        rule.onNodeWithTag("stats-change").assertTextEquals("+20% vs Nov")
        rule.onNodeWithTag("bar-2026-11").performClick()
        rule.onNodeWithTag("stats-headline").assertTextContains("500", substring = true)
        rule.onNodeWithTag("stats-change").assertTextEquals("—")
        rule.onNodeWithTag("bar-2026-10").assertIsDisplayed()
    }

    @Test
    fun latestBarIsVisibleForM12AndAll() {
        runBlocking {
            val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
            prefs.setSelectedVehicleId(vid)
            repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2025, 3, 14, 10, 0), 16000.0, 5.0, 100.0, 500.0, true, false, null, null))
            repo.saveFillUp(FillUp(0, vid, LocalDateTime.of(2026, 12, 1, 10, 0), 17213.0, 5.0, 120.0, 600.0, true, false, null, null))
        }
        show()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("bar-2026-12") == 1 }
        rule.onNodeWithTag("stats-range-12 months").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("bar-2026-01") == 1 }
        rule.onNodeWithTag("bar-2026-12").assertIsDisplayed()
        rule.onNodeWithTag("stats-range-All").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("bar-2025-03") == 1 }
        rule.onNodeWithTag("bar-2026-12").assertIsDisplayed()
    }

    @Test
    fun emptyVehicleShowsDashesWithoutCrashing() {
        runBlocking {
            val vid = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 20.0, null))
            prefs.setSelectedVehicleId(vid)
        }
        show()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("stats-headline") == 1 }
        rule.onNodeWithTag("stats-headline").assertTextEquals("—")
        rule.onNodeWithTag("stats-breakdown-empty").assertExists()
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagCount(t: String): Int =
    onAllNodes(androidx.compose.ui.test.hasTestTag(t)).fetchSemanticsNodes().size
