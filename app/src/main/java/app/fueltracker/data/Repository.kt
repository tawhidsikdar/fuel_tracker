package app.fueltracker.data

import androidx.room.withTransaction
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.Repeats
import app.fueltracker.core.io.BackupData
import app.fueltracker.core.io.ImportMerge
import app.fueltracker.core.io.ImportPlan
import app.fueltracker.core.io.OdometerOnDate
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

class Repository(private val db: AppDatabase, private val prefs: Prefs) {
    fun vehicles(): Flow<List<Vehicle>> = db.vehicles().observeAll().map { l -> l.map { it.toModel() } }
    fun fillUps(vehicleId: Long): Flow<List<FillUp>> = db.fillUps().observe(vehicleId).map { l -> l.map { it.toModel() } }
    fun costs(vehicleId: Long): Flow<List<Cost>> = db.costs().observe(vehicleId).map { l -> l.map { it.toModel() } }
    fun categories(): Flow<List<CostCategory>> = db.categories().observeAll().map { l -> l.map { it.toModel() } }
    fun reminders(vehicleId: Long): Flow<List<Reminder>> = db.reminders().observe(vehicleId).map { l -> l.map { it.toModel() } }
    fun rides(vehicleId: Long): Flow<List<Ride>> = db.rides().observe(vehicleId).map { l -> l.map { it.toModel() } }
    suspend fun ride(id: Long): Ride? = db.rides().get(id)?.toModel()
    fun trackingPeriods(): Flow<List<TrackingPeriod>> = db.trackingPeriods().observeAll().map { l -> l.map { it.toModel() } }

    // An id of 0 means insert; anything else updates. Each returns the row id.
    suspend fun saveVehicle(v: Vehicle): Long =
        if (v.id == 0L) db.vehicles().insert(v.toEntity()) else { db.vehicles().update(v.toEntity()); v.id }

    suspend fun saveFillUp(f: FillUp): Long =
        if (f.id == 0L) db.fillUps().insert(f.toEntity()) else { db.fillUps().update(f.toEntity()); f.id }

    /**
     * A repeat copy moved onto a date where another copy of the same origin already is would break the unique
     * (origin, date) index: it is then kept as a plain cost (amount and fields unchanged, link cleared).
     */
    suspend fun saveCost(c: Cost): Long = db.withTransaction {
        val row = detachIfSlotTaken(c)
        if (row.id == 0L) db.costs().insert(row.toEntity()) else { db.costs().update(row.toEntity()); row.id }
    }

    private suspend fun detachIfSlotTaken(c: Cost): Cost {
        val origin = c.repeatOriginId ?: return c
        return if (db.costs().countCopiesOn(origin, c.date, c.id) > 0) c.copy(repeatOriginId = null) else c
    }

    /** Re-inserts a deleted fill-up with its original id and every field (undo). */
    suspend fun restoreFillUp(f: FillUp) { db.fillUps().insert(f.toEntity()) }

    /** Re-inserts a deleted cost with its original id and every field (undo). */
    suspend fun restoreCost(c: Cost) {
        db.withTransaction { db.costs().insert(detachIfSlotTaken(c).toEntity()) }
    }

    /**
     * Stores the repeat copies of [vehicleId]'s costs that are due by [today] and advances each origin's
     * "generated through" date (§6.7, [Repeats.due]). One transaction, so a copy and its marker land together.
     */
    suspend fun generateRepeats(vehicleId: Long, today: LocalDate) = db.withTransaction {
        val run = Repeats.due(db.costs().getForVehicle(vehicleId).map { it.toModel() }, today)
        run.copies.forEach { db.costs().insertIgnore(it.toEntity()) }
        run.generatedThrough.forEach { (id, through) -> db.costs().setRepeatGeneratedThrough(id, through) }
    }

    suspend fun saveCategory(c: CostCategory): Long =
        if (c.id == 0L) db.categories().insert(c.toEntity()) else { db.categories().update(c.toEntity()); c.id }

    suspend fun saveReminder(r: Reminder): Long =
        if (r.id == 0L) db.reminders().insert(r.toEntity()) else { db.reminders().update(r.toEntity()); r.id }

    /** Records that the "due soon" or "due" notification for reminder [id] was sent; nothing else changes. */
    suspend fun markReminderNotified(id: Long, state: DueState) = when (state) {
        DueState.SOON -> db.reminders().setNotifiedSoon(id)
        DueState.DUE -> db.reminders().setNotifiedDue(id)
        DueState.OK -> Unit
    }

    suspend fun saveRide(r: Ride): Long =
        if (r.id == 0L) db.rides().insert(r.toEntity()) else { db.rides().update(r.toEntity()); r.id }

    /** Tracking periods have no id in the model: this always inserts. */
    suspend fun saveTrackingPeriod(p: TrackingPeriod): Long = db.trackingPeriods().insert(p.toEntity())

    /** Ends any period that is still open. */
    suspend fun closeOpenTrackingPeriod(end: Instant) = db.trackingPeriods().closeOpen(end)

    suspend fun deleteVehicle(id: Long) = db.vehicles().delete(id)
    suspend fun deleteFillUp(id: Long) = db.fillUps().delete(id)
    suspend fun deleteCost(id: Long) = db.costs().delete(id)
    suspend fun deleteReminder(id: Long) = db.reminders().delete(id)
    suspend fun deleteRide(id: Long) = db.rides().delete(id)

    /** Adds the Oil change and Service reminders a vehicle is missing. */
    suspend fun ensureBuiltInReminders(vehicleId: Long) {
        val existing = db.reminders().getForVehicle(vehicleId).map { it.kind }.toSet()
        if (ReminderKind.OIL_CHANGE !in existing) {
            db.reminders().insert(
                Reminder(0, vehicleId, ReminderKind.OIL_CHANGE, "Oil change", null, null, null, null).toEntity(),
            )
        }
        if (ReminderKind.SERVICE !in existing) {
            db.reminders().insert(
                Reminder(0, vehicleId, ReminderKind.SERVICE, "Service", 3000.0, 3, null, null).toEntity(),
            )
        }
    }

    /** Inserts the default categories, only when there are none. */
    suspend fun seedDefaults() = db.withTransaction {
        if (db.categories().count() > 0) return@withTransaction
        val defaults = listOf(
            "Oil change" to ReminderKind.OIL_CHANGE,
            "Service" to ReminderKind.SERVICE,
            "Repair" to null,
            "Parts" to null,
            "Insurance" to null,
            "Tax and registration" to null,
            "Parking" to null,
            "Tolls" to null,
            "Washing" to null,
            "Accessories" to null,
            "Other" to null,
        )
        defaults.forEach { (name, kind) -> db.categories().insert(CostCategory(0, name, false, kind).toEntity()) }
    }

    /** The non-archived vehicle an import of [name] goes into: same name, trimmed and case-insensitive. */
    suspend fun activeVehicleNamed(name: String): Vehicle? {
        val wanted = name.trim().lowercase()
        return db.vehicles().getAll().firstOrNull { !it.archived && it.name.trim().lowercase() == wanted }?.toModel()
    }

    /**
     * Saves [plan] into the active vehicle with the imported name, or a new vehicle. [startOdometerKm], when given,
     * becomes the vehicle's starting odometer. [oilChange], when given, becomes the Oil change reminder's last-done
     * odometer and date (a new cycle, so the sent-alert flags and snooze clear), unless the reminder already records
     * a later oil change. Repeating costs get [today] as their "generated through" date: Fuelio exports past
     * occurrences as rows of their own, so only later ones are generated. Returns the vehicle id.
     */
    suspend fun applyImport(
        plan: ImportPlan,
        startOdometerKm: Double? = null,
        oilChange: OdometerOnDate? = null,
        today: LocalDate = LocalDate.now(),
    ): Long = db.withTransaction {
        val existing = activeVehicleNamed(plan.vehicle.vehicle.name)
        val vehicleId = existing?.id
            ?: db.vehicles().insert(plan.vehicle.vehicle.copy(id = 0, archived = false).toEntity())
        ensureBuiltInReminders(vehicleId)
        if (startOdometerKm != null) {
            val v = existing ?: db.vehicles().getAll().single { it.id == vehicleId }.toModel()
            db.vehicles().update(v.copy(startOdometerKm = startOdometerKm).toEntity())
        }
        if (oilChange != null) {
            val oil = db.reminders().getForVehicle(vehicleId).filter { it.kind == ReminderKind.OIL_CHANGE }.minByOrNull { it.id }
            val newer = oil?.lastDoneOdometerKm?.let { it > oilChange.km } == true ||
                oil?.lastDoneDate?.let { it > oilChange.date } == true
            // Already recorded (e.g. importing the same file again): leave the sent-alert flags and snooze alone.
            val same = oil?.lastDoneOdometerKm == oilChange.km && oil.lastDoneDate == oilChange.date
            if (oil != null && !newer && !same) {
                db.reminders().update(
                    oil.copy(
                        lastDoneOdometerKm = oilChange.km, lastDoneDate = oilChange.date,
                        notifiedSoon = false, notifiedDue = false, snoozedUntil = null,
                    ),
                )
            }
        }

        val inserted = HashMap<Long, Long>()
        for (c in plan.newCategories) {
            inserted[c.id] = db.categories().insert(c.copy(id = 0).toEntity())
        }
        var otherId: Long? = null
        suspend fun other(): Long = otherId ?: (
            db.categories().getAll().firstOrNull { it.name.trim().equals(ImportMerge.FALLBACK_CATEGORY, ignoreCase = true) }?.id
                ?: db.categories().insert(CostCategory(0, ImportMerge.FALLBACK_CATEGORY).toEntity())
            ).also { otherId = it }

        db.fillUps().insertAll(plan.newFillUps.map { it.copy(id = 0, vehicleId = vehicleId).toEntity() })
        db.costs().insertAll(
            plan.newCosts.map { c ->
                val categoryId = plan.categoryIdMap[c.categoryId] ?: inserted[c.categoryId] ?: other()
                val marker = if ((c.repeatEveryMonths ?: 0) > 0 && c.repeatOriginId == null) today else null
                c.copy(id = 0, vehicleId = vehicleId, categoryId = categoryId, repeatGeneratedThrough = marker).toEntity()
            },
        )
        vehicleId
    }

    suspend fun exportBackup(): BackupData = BackupData(
        exportedAt = Instant.now().toString(),
        vehicles = db.vehicles().getAll().map { it.toModel() },
        fillUps = db.fillUps().getAll().map { it.toModel() },
        costs = db.costs().getAll().map { it.toModel() },
        categories = db.categories().getAll().map { it.toModel() },
        reminders = db.reminders().getAll().map { it.toModel() },
        rides = db.rides().getAll().map { it.toModel() },
        trackingPeriods = db.trackingPeriods().getAll().map { it.toModel() },
        settings = prefs.asMap(),
    )

    suspend fun restoreBackup(d: BackupData) {
        restoreDatabase(d)
        prefs.restore(d.settings)
    }

    /** Replaces every table with the backup's rows in one transaction; settings are left alone. */
    suspend fun restoreDatabase(d: BackupData) {
        db.withTransaction {
            db.fillUps().clear(); db.costs().clear(); db.reminders().clear(); db.rides().clear()
            db.trackingPeriods().clear(); db.categories().clear(); db.vehicles().clear()
            db.vehicles().insertAll(d.vehicles.map { it.toEntity() })
            db.categories().insertAll(d.categories.map { it.toEntity() })
            db.fillUps().insertAll(d.fillUps.map { it.toEntity() })
            db.costs().insertAll(Repeats.detachDuplicateCopies(d.costs).map { it.toEntity() })
            db.reminders().insertAll(d.reminders.map { it.toEntity() })
            db.rides().insertAll(d.rides.map { it.toEntity() })
            db.trackingPeriods().insertAll(d.trackingPeriods.map { it.toEntity() })
        }
    }
}
