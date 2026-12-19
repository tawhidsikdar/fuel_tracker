package app.fueltracker.core.io

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class BackupTest {
    private val t0 = Instant.parse("2026-05-01T10:00:00Z")

    private fun data(full: Boolean) = BackupData(
        exportedAt = "2026-12-16T12:00:00Z",
        vehicles = listOf(
            Vehicle(1, "Bike", VehicleType.MOTORBIKE, 12.5, if (full) 100.0 else null, full),
            Vehicle(2, "Car", VehicleType.CAR, 40.0, null),
        ),
        fillUps = listOf(
            FillUp(1, 1, LocalDateTime.of(2026, 1, 2, 3, 4), 100.0, 5.0, 1.5, 7.5, true, false, if (full) "Shell" else null, if (full) "n" else null),
            FillUp(2, 1, LocalDateTime.of(2026, 1, 3, 3, 4, 5), 200.0, 5.0, 1.5, 7.5, false, true, null, null),
        ),
        costs = listOf(
            Cost(1, 1, LocalDate.of(2026, 2, 3), 1, if (full) "Oil change" else null, 50.0, if (full) 150.0 else null, if (full) "x" else null, if (full) 6 else null, if (full) 9L else null,
                if (full) LocalDate.of(2026, 8, 3) else null),
        ),
        categories = listOf(
            CostCategory(1, "Service", hidden = full, reminderKind = if (full) ReminderKind.OIL_CHANGE else null),
        ),
        reminders = listOf(
            Reminder(
                1, 1, ReminderKind.SERVICE, "Service",
                if (full) 3000.0 else null, if (full) 3 else null,
                if (full) 1000.0 else null, if (full) LocalDate.of(2026, 4, 1) else null,
                300.0, 14, full, full, if (full) LocalDate.of(2026, 6, 1) else null,
            ),
        ),
        rides = listOf(Ride(1, 1, t0, t0.plusSeconds(600), 4.2, full, !full)),
        trackingPeriods = listOf(TrackingPeriod(t0, if (full) t0.plusSeconds(60) else null)),
        settings = if (full) mapOf("a" to "1", "b" to "two") else emptyMap(),
    )

    @Test fun roundTripAllFieldsSet() {
        val d = data(true)
        assertThat(Backup.decode(Backup.encode(d))).isEqualTo(d)
    }

    @Test fun roundTripAllNullableFieldsNull() {
        val d = data(false)
        assertThat(Backup.decode(Backup.encode(d))).isEqualTo(d)
    }

    @Test fun roundTripEmpty() {
        val d = BackupData(exportedAt = "x", vehicles = emptyList(), fillUps = emptyList(), costs = emptyList(),
            categories = emptyList(), reminders = emptyList(), rides = emptyList(), trackingPeriods = emptyList(), settings = emptyMap())
        assertThat(Backup.decode(Backup.encode(d))).isEqualTo(d)
    }

    @Test fun encodesDefaultsAndIsoDates() {
        val json = Backup.encode(data(false))
        assertThat(json).contains("\"version\"")
        assertThat(json).contains("2026-01-02T03:04")
        assertThat(json).contains("2026-02-03")
        assertThat(json).contains("2026-05-01T10:00:00Z")
    }

    @Test fun newerVersionIsRejected() {
        val json = Backup.encode(data(false).copy(version = 2))
        val e = assertThrows(IllegalArgumentException::class.java) { Backup.decode(json) }
        assertThat(e).hasMessageThat().isEqualTo("Backup is from a newer app version")
    }

    @Test fun newerVersionWithUnrecognisedShapeIsStillRejectedAsNewer() {
        val e = assertThrows(IllegalArgumentException::class.java) { Backup.decode("{\"version\":2,\"vehicles\":\"other\"}") }
        assertThat(e).hasMessageThat().isEqualTo("Backup is from a newer app version")
    }

    @Test fun unknownKeysAreIgnored() {
        val json = Backup.encode(data(false)).replaceFirst("{", "{\"future\":123,")
        assertThat(Backup.decode(json)).isEqualTo(data(false))
    }

    @Test fun backupWithoutRepeatMarkerStillDecodes() {
        val json = Backup.encode(data(false))
        assertThat(json).contains("\"repeatGeneratedThrough\"")
        val old = json.replace(",\"repeatGeneratedThrough\":null", "")
        assertThat(old).doesNotContain("repeatGeneratedThrough")
        assertThat(Backup.decode(old).costs.single().repeatGeneratedThrough).isNull()
    }

    @Test fun repeatMarkerRoundTrips() {
        assertThat(Backup.decode(Backup.encode(data(true))).costs.single().repeatGeneratedThrough)
            .isEqualTo(LocalDate.of(2026, 8, 3))
    }
}
