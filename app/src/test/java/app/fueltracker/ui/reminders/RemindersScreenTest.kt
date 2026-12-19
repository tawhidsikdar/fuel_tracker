package app.fueltracker.ui.reminders

import android.content.Context
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.home.HomeFixture
import app.fueltracker.ui.theme.FuelTrackerTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RemindersScreenTest {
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
    private var vehicleId = 0L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        runBlocking {
            repo.seedDefaults()
            vehicleId = HomeFixture.load(repo).vehicleId
            prefs.setSelectedVehicleId(vehicleId)
            HomeFixture.configureReminders(repo, vehicleId, repo.reminders(vehicleId).first())
        }
    }

    private suspend fun reminder(kind: ReminderKind): Reminder = repo.reminders(vehicleId).first().first { it.kind == kind }

    @Test
    fun listShowsRowsProgressAndAddButton() {
        var opened = -1L
        var added = false
        val vm = vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))
        rule.setContent {
            FuelTrackerTheme(dark = false) {
                RemindersScreen(vm, repo, prefs, onOpen = { opened = it }, onAdd = { added = true })
            }
        }
        val oil = runBlocking { reminder(ReminderKind.OIL_CHANGE) }
        rule.waitUntil(5_000) { rule.onAllNodesCount("reminder-row-${oil.id}") > 0 }
        rule.onNodeWithTag("screen-Reminders").assertIsDisplayed()
        rule.onNodeWithTag("reminder-status-${oil.id}", useUnmergedTree = true).assertTextEquals("620 km left")
        val progress = rule.onNodeWithTag("reminder-progress-${oil.id}", useUnmergedTree = true).assertIsDisplayed()
        val range = progress.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertThat(range.current).isWithin(0.01f).of((1 - 620f / 1500f))
        rule.onNodeWithTag("reminder-row-${oil.id}").assertHeightIsAtLeast(44.dp).performClick()
        assertThat(opened).isEqualTo(oil.id)
        rule.onNodeWithText("Add reminder").assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(44.dp).performClick()
        assertThat(added).isTrue()
    }

    @Test
    fun dueRowShowsDueNow() {
        val oil = runBlocking { reminder(ReminderKind.OIL_CHANGE).also { repo.saveReminder(it.copy(intervalKm = 800.0)) } }
        val vm = vms.own(RemindersViewModel(repo, prefs, HomeFixture.clock))
        rule.setContent {
            FuelTrackerTheme(dark = false) {
                RemindersScreen(vm, repo, prefs, onOpen = {}, onAdd = {})
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesCount("reminder-row-${oil.id}") > 0 }
        rule.onNodeWithTag("reminder-status-${oil.id}", useUnmergedTree = true).assertTextEquals("Due now")
    }

    private fun showEdit(editId: Long?, onDone: () -> Unit = {}): ReminderEditViewModel {
        val vm = vms.own(ReminderEditViewModel(repo, prefs, HomeFixture.clock, vehicleId, editId))
        rule.setContent { FuelTrackerTheme(dark = false) { ReminderEditScreen(vm, onDone) } }
        return vm
    }

    @Test
    fun editBuiltInShowsActionsButNoDelete() {
        val oil = runBlocking { reminder(ReminderKind.OIL_CHANGE) }
        showEdit(oil.id)
        rule.onNodeWithText("Mark done now").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(44.dp)
        rule.onNodeWithText("Snooze 7 days").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(44.dp)
        rule.onNodeWithText("Delete").assertDoesNotExistOrHidden()
    }

    @Test
    fun customEditShowsDeleteAndNewHidesActions() {
        val id = runBlocking { repo.saveReminder(Reminder(0, vehicleId, ReminderKind.CUSTOM, "Chain", 500.0, null, null, null)) }
        showEdit(id)
        rule.onNodeWithText("Delete").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun newReminderHidesMarkDoneAndSnooze() {
        showEdit(null)
        rule.onNodeWithText("Add reminder").assertIsDisplayed()
        rule.onNodeWithText("Mark done now").assertDoesNotExistOrHidden()
        rule.onNodeWithText("Snooze 7 days").assertDoesNotExistOrHidden()
    }

    @Test
    fun saveWithoutIntervalShowsErrorAndSavesNothing() {
        var done = false
        showEdit(null) { done = true }
        rule.onNodeWithTag("reminder-name").performTextInput("Chain")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.onNodeWithText("Enter an interval in km or months").performScrollTo().assertIsDisplayed()
        assertThat(done).isFalse()
        assertThat(runBlocking { repo.reminders(vehicleId).first().none { it.kind == ReminderKind.CUSTOM } }).isTrue()
    }

    @Test
    fun saveNewReminderFinishesOnce() {
        var done = 0
        showEdit(null) { done++ }
        rule.onNodeWithTag("reminder-name").performTextInput("Chain")
        rule.onNodeWithTag("reminder-interval-km").performTextInput("500")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { done > 0 }
        assertThat(done).isEqualTo(1)
        assertThat(runBlocking { reminder(ReminderKind.CUSTOM).name }).isEqualTo("Chain")
    }

    @Test
    fun markDoneNowSavesAndCloses() {
        var done = 0
        val oil = runBlocking { reminder(ReminderKind.OIL_CHANGE) }
        showEdit(oil.id) { done++ }
        rule.onNodeWithText("Mark done now").performScrollTo().performClick()
        rule.waitUntil(5_000) { done > 0 }
        assertThat(runBlocking { reminder(ReminderKind.OIL_CHANGE).lastDoneOdometerKm }).isEqualTo(18192.0)
    }

    @Test
    fun unknownIdPopsBack() {
        var done = 0
        showEdit(9999) { done++ }
        rule.waitUntil(5_000) { done > 0 }
        assertThat(done).isEqualTo(1)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesCount(tag: String): Int =
    androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag).let {
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
    }

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOrHidden() = assertDoesNotExist()
