package app.fueltracker.ui.forms

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.testing.AfterAll
import app.fueltracker.testing.TestViewModels
import app.fueltracker.ui.theme.FuelTrackerTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class FillUpFormTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private val rule = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(
        AfterAll {
            vms.clear()
            if (::db.isInitialized) db.close()
        },
    ).around(rule)

    private val clock = Clock.fixed(Instant.parse("2026-12-16T08:42:31Z"), ZoneOffset.UTC)
    private var vehicleId = 0L

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        vehicleId = runBlocking { repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 12.0, null)) }
    }

    private fun show(editId: Long? = null, onDone: () -> Unit = {}): FillUpViewModel {
        val vm = vms.own(FillUpViewModel(repo, prefs, vehicleId, editId, clock))
        rule.setContent { FuelTrackerTheme(dark = false) { FillUpForm(vm, onDone) } }
        return vm
    }

    @Test
    fun newFillUpShowsTheTimeNow() {
        show()
        rule.waitUntil(5_000) { rule.onAllNodesCount("Time: 08:42") == 1 }
        rule.onNodeWithText("Time: 08:42").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editShowsTheStoredTimeAndConfirmingThePickerUnchangedKeepsIt() {
        val stored = LocalDateTime.of(2026, 11, 3, 19, 7, 45)
        val id = runBlocking {
            repo.saveFillUp(FillUp(0, vehicleId, stored, 17000.0, 5.0, 100.0, 500.0, true, false, null, null))
        }
        var done = false
        show(id) { done = true }
        rule.waitUntil(5_000) { rule.onAllNodesCount("Time: 19:07") == 1 }
        rule.onNodeWithTag("time-field").performScrollTo().performClick()
        rule.onNodeWithText("OK").performClick()
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle() // the save resumes on the main looper
            done
        }
        assertThat(runBlocking { repo.fillUps(vehicleId).first().single().time }).isEqualTo(stored)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesCount(text: String): Int =
    onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
