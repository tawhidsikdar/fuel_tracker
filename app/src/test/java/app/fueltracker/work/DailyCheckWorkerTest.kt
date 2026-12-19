package app.fueltracker.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.fueltracker.FuelTrackerApp
import app.fueltracker.TestFuelTrackerApp
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestFuelTrackerApp::class)
class DailyCheckWorkerTest {
    @Test
    fun runsTheChecksAndSucceeds(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = (ctx as FuelTrackerApp).container.repository
        val id = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 12.0, null))
        repo.seedDefaults()
        repo.saveCost(Cost(0, id, LocalDate.now().minusMonths(2), 1, "Insurance", 40.0, null, null, 1, null))
        val result = TestListenableWorkerBuilder<DailyCheckWorker>(ctx).build().doWork()
        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(repo.costs(id).first().count { it.repeatOriginId != null }).isEqualTo(2)
    }

    @Test
    fun appSchedulesTheDailyCheckAsUniquePeriodicWork() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val infos = WorkManager.getInstance(ctx).getWorkInfosForUniqueWork("daily-check").get()
        assertThat(infos).hasSize(1)
    }
}
