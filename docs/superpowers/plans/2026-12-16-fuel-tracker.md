# Fuel Tracker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a native Android app that logs a vehicle's fill-ups and costs, imports Fuelio history, shows the approved gauge-and-tiles dashboard, tracks distance since refuelling via automatic ride detection, and sends refuel, oil change and service alerts.

**Architecture:** There are two Gradle modules.
- `:core` is pure Kotlin/JVM and holds every rule in spec §6, the Fuelio CSV parser, CSV export and backup encoding. It has no Android dependencies, and its tests run fast with `./gradlew :core:test`.
- `:app` is the Android app. Room holds the data, Compose draws the screens, WorkManager runs the daily checks, and Play Services handles ride detection and location. Its ViewModels only map the database to `:core` calls; no business rule lives in `:app`.

**Tech Stack:** Kotlin 2.1, JDK 21 toolchain (17 bytecode), Gradle 8.14 wrapper, AGP 8.9, Jetpack Compose (Material 3, BOM), Navigation-Compose, Room 2.7 (KSP), WorkManager, play-services-location 21, kotlinx-serialization-json, Vico 2 (charts), JUnit 4 + Truth, Robolectric for Room/ViewModel tests.

**Spec:** `docs/superpowers/specs/2026-12-16-fuel-tracker-design.md`. Section numbers like "§6.1" refer to it, and executors read both documents.

## Global Constraints

- Package / applicationId `app.fueltracker`, app label "Fuel Tracker".
- `minSdk 26`, `targetSdk 35`, `compileSdk 35`.
- All data stays on the device. There is no INTERNET permission, analytics or crash reporting.
- Store distances in **km**, volumes in **litres** and money as `Double` in the vehicle's currency. Convert units for display only.
- Look (from the approved mockup): background `#FFFFFF`, ink `#111111`, muted text `#5C5C5C`, panel `#F5F4F1`, accent `#FF5A1F`, warning text `#C2410C`, warning tint `#FFF1EA`. Big numbers use Space Grotesk 700; other text uses Inter. A dark theme follows the system. Touch targets are ≥ 44 dp.
- Defaults: refuel alert every **500 km** (on), fuel-left alert **15 %** (off), due-soon **300 km / 14 days**, service reminder **3,000 km or 3 months**.
- Fill-up odometer: the field starts empty and is required. It is never pre-filled with an estimate (§5.2, §12).
- Rides count for the tracked vehicle unless marked "Not on bike" (§7).
- No GPS while not riding. Route points are never stored after a ride ends.
- Every derived number is recomputed from stored logs. There are no cached totals.

## Review Focus

1. **A Fuelio export whose details differ from the fixture**: different column order, extra or missing sections, a date with or without time, a decimal comma, quoted fields with commas or newlines. Columns are found by header name, unknown sections or columns go into warnings, and nothing is silently dropped. *Tests in Task 6.*
2. **Backdated or edited entries**: a fill-up entered with an older date than existing ones, or an odometer edited later. Every calculation sorts by odometer (then time) before working, and the results change with the edit. *Tests in Tasks 2, 4 and 12.*
3. **A new or nearly empty vehicle**: zero fill-ups, one fill-up, or only partial fill-ups. Each tile shows "—", and nothing is NaN, Infinity or a crash. *Tests in Tasks 2–5 and 12.*
4. **Re-importing the same Fuelio file, or importing after logging new entries**: no duplicates, and new local entries are kept. *Tests in Tasks 8 and 17.*
5. **GPS glitches during a ride**: a single fix 2 km away, poor accuracy indoors, or a ride across midnight. These are filtered out and the distance is still right. *Tests in Task 7.*

---

## File Structure

```
settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew…
scripts/install-android-sdk.sh           dev-container SDK install (Task 0)
.github/workflows/build.yml               test + debug APK on every push (Task 0)
.github/workflows/release.yml             signed release APK on tag (Task 19)

core/src/main/kotlin/app/fueltracker/core/
  model/Models.kt                         Vehicle, FillUp, Cost, CostCategory, Reminder, Ride, TrackingPeriod
  calc/FillUpMath.kt                      any-two-of-three fuel amounts (§5.2)
  calc/Mileage.kt                         §6.1
  calc/Spending.kt                        §6.2, §6.3
  calc/OdometerEstimator.kt               §6.4
  calc/FuelLevel.kt                       §6.5
  calc/ReminderStatus.kt                  §6.6
  calc/Alerts.kt                          §6.8
  calc/Repeats.kt                         §6.7
  tracking/RideDistance.kt                GPS fix filtering + haversine (§7)
  io/FuelioCsv.kt                         Fuelio parser (§8)
  io/ImportMerge.kt                       dedupe + summary (§8)
  io/CsvExport.kt, io/Backup.kt           export & backup (§8)
core/src/test/kotlin/app/fueltracker/core/…  one test file per main file
core/src/test/resources/fuelio/*.csv      fixtures

app/src/main/java/app/fueltracker/
  FuelTrackerApp.kt, MainActivity.kt
  data/Entities.kt, data/Daos.kt, data/AppDatabase.kt, data/Mappers.kt, data/Repository.kt, data/Prefs.kt
  ui/theme/*, ui/nav/AppNav.kt, ui/common/VehicleSwitcher.kt, ui/common/Format.kt
  ui/home/*, ui/log/*, ui/stats/*, ui/reminders/*, ui/settings/*, ui/forms/*, ui/onboarding/*
  notify/Notifier.kt
  work/DailyCheckWorker.kt
  tracking/TransitionRegistrar.kt, tracking/TransitionReceiver.kt, tracking/RideTrackingService.kt,
  tracking/BootReceiver.kt, tracking/RideConfirmReceiver.kt
```

---

### Task 0: Project skeleton, SDK and CI

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, the Gradle wrapper (8.14.3), `core/build.gradle.kts`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/app/fueltracker/MainActivity.kt`, `scripts/install-android-sdk.sh`, `.github/workflows/build.yml`, `.gitignore`, `README.md`
- Test: `core/src/test/kotlin/app/fueltracker/core/SmokeTest.kt`

**Interfaces:**
- Produces: modules `:core` (kotlin-jvm) and `:app` (android application, which depends on `:core`); a version catalog all later tasks add to.

- [ ] **Step 1:** `git init`, then add `.gitignore` (Android standard, plus `local.properties`, `*.jks`, `.superpowers/`, `core/src/test/resources/fuelio/owner.csv`).
- [ ] **Step 2:** Write `scripts/install-android-sdk.sh`. It downloads `commandlinetools-linux-11076708_latest.zip` from dl.google.com into `$HOME/android-sdk`, accepts the licences, installs `platform-tools`, `platforms;android-35` and `build-tools;35.0.0`, and writes `sdk.dir` to `local.properties`. It must be idempotent. Run it.
- [ ] **Step 3:** Write the Gradle files. In `:app`, set the Global Constraints SDK levels and turn on the Compose compiler plugin. `MainActivity` shows `Text("Fuel Tracker")`.
- [ ] **Step 4:** Write `SmokeTest` asserting `1 + 1 == 2`. Run `./gradlew :core:test :app:assembleDebug`. Expected: BUILD SUCCESSFUL, and `app/build/outputs/apk/debug/app-debug.apk` exists.
- [ ] **Step 5:** `build.yml`, on push and pull request: set up JDK 21 and android-actions/setup-android, run `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug`, and upload the debug APK as an artifact.
- [ ] **Step 6:** Commit: "Project skeleton with core and app modules".

### Task 1: Core models and fuel amounts

**Files:**
- Create: `core/.../model/Models.kt`, `core/.../calc/FillUpMath.kt`
- Test: `core/.../calc/FillUpMathTest.kt`

**Interfaces:**
- Produces (all `data class`, ids are `Long`, `0` = not yet saved):
  - `Vehicle(id, name: String, type: VehicleType, tankCapacityL: Double, startOdometerKm: Double?, archived: Boolean = false)`; `enum VehicleType { MOTORBIKE, CAR, OTHER }`
  - `FillUp(id, vehicleId, time: LocalDateTime, odometerKm: Double, litres: Double, pricePerLitre: Double, totalCost: Double, isFull: Boolean, missedPrevious: Boolean, station: String?, note: String?)`
  - `CostCategory(id, name: String, hidden: Boolean = false, reminderKind: ReminderKind? = null)`
  - `Cost(id, vehicleId, date: LocalDate, categoryId, title: String?, amount: Double, odometerKm: Double?, note: String?, repeatEveryMonths: Int?, repeatOriginId: Long?)`
  - `enum ReminderKind { OIL_CHANGE, SERVICE, CUSTOM }`
  - `Reminder(id, vehicleId, kind, name: String, intervalKm: Double?, intervalMonths: Int?, lastDoneOdometerKm: Double?, lastDoneDate: LocalDate?, soonKm: Double = 300.0, soonDays: Int = 14, notifiedSoon: Boolean = false, notifiedDue: Boolean = false, snoozedUntil: LocalDate? = null)`
  - `Ride(id, vehicleId, start: Instant, end: Instant, km: Double, auto: Boolean, counted: Boolean)`
  - `TrackingPeriod(start: Instant, end: Instant?)`: a span when tracking was enabled *and* permitted.
  - `data class FuelAmounts(litres: Double, pricePerLitre: Double, total: Double)`; `object FillUpMath { fun complete(litres: Double?, pricePerLitre: Double?, total: Double?): FuelAmounts? }`

- [ ] **Step 1: Failing tests** in `FillUpMathTest`:
  - `complete(2.0, 120.0, null) == FuelAmounts(2.0, 120.0, 240.0)`
  - `complete(null, 120.0, 240.0)!!.litres == 2.0`
  - `complete(2.0, null, 241.0)!!.pricePerLitre == 120.5`
  - Fewer than two values present, or any value ≤ 0 → `null`
  - All three present → returns them unchanged (the form decides which one to recompute)
- [ ] **Step 2:** Run `./gradlew :core:test --tests '*FillUpMath*'`. Expected: FAIL (unresolved).
- [ ] **Step 3:** Implement. Round calculated money to 2 decimals and litres to 3.
- [ ] **Step 4:** Run again. Expected: PASS.
- [ ] **Step 5:** Commit: "Core models and fill-up amount math".

### Task 2: Mileage (§6.1)

**Files:** Create `core/.../calc/Mileage.kt`; Test `MileageTest.kt`

**Interfaces:**
- Produces: `data class MileageInterval(closingFillUpId: Long, distanceKm: Double, litres: Double, valid: Boolean) { val kmPerLitre: Double? }` (null when invalid or litres ≤ 0); `object Mileage { fun intervals(fillUps: List<FillUp>): List<MileageInterval>; fun average(fillUps: List<FillUp>): Double? }`

- [ ] **Step 1: Failing tests.** Fill-ups are shown as (odometer, litres, full, missed):
  - `[(1000,5,F), (1200,4,F)]` → one interval of 200 km / 4 L, so km/L 50.0, and the average is 50.0
  - `[(1000,5,F), (1100,2,P), (1300,3,F)]` → one interval of 300 km / 5 L, so 60.0
  - `[(1000,5,F), (1200,4,F,missed)]` → the interval is invalid and `average == null`
  - `[(1000,5,F),(1200,4,F),(1500,5,F)]` → per-tank 50 and 60, but the average is 500/9 = 55.56 (total km ÷ total litres, not 55.0)
  - A list in the wrong date order gives the same result as the sorted list (Review Focus 2)
  - `[]`, a single fill-up, or only partials → `intervals` empty and `average == null` (Review Focus 3)
  - Partials before the first full fill-up are ignored
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Sort by `odometerKm`, then `time`. Walk the list keeping an open interval from the last full fill-up, and add up litres of every fill-up after it, up to and including the next full one. The interval is invalid if any fill-up counted in it has `missedPrevious`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit: "Full-to-full mileage".

### Task 3: Spending and cost per km (§6.2, §6.3)

**Files:** Create `core/.../calc/Spending.kt`; Test `SpendingTest.kt`

**Interfaces:**
- Produces: `data class SpendBreakdown(fuel: Double, other: Double) { val total }`; `object Spending { fun between(fillUps, costs, from: LocalDate, toInclusive: LocalDate): SpendBreakdown; fun overall(fillUps, costs): SpendBreakdown; fun firstLogDate(fillUps, costs): LocalDate?; fun costPerKm(fillUps, costs, startOdometerKm: Double?): Double? }`

- [ ] **Step 1: Failing tests:**
  - `between` counts a fill-up on the 1st and on the last day of the month, and excludes the day before
  - `costPerKm` with fuel 1000, costs 500, odometers 10,000 (fill-up) … 10,500 (cost odometer) → 3.0
  - The same data with `startOdometerKm = 0.0` → 1500 ÷ 10,500 = 0.1429 (the start odometer replaces the lowest reading)
  - `costPerKm` with a distance < 100 km → `null`; with no data → `null`
  - Cost odometers count toward the lowest and highest odometer, and a null cost odometer is ignored
- [ ] **Step 2–4:** Run → FAIL, implement, run → PASS.
- [ ] **Step 5:** Commit: "Spending totals and cost per km".

### Task 4: Odometer estimate and distance since refuel (§6.4)

**Files:** Create `core/.../calc/OdometerEstimator.kt`; Test `OdometerEstimatorTest.kt`

**Interfaces:**
- Produces:
  - `data class OdometerReading(time: Instant, km: Double)`
  - `data class OdometerEstimate(km: Double, baselineKm: Double, gpsKm: Double, estimatedKm: Double, calibration: Double, avgDailyKm: Double?)`
  - `object OdometerEstimator {`
    - `fun readings(fillUps: List<FillUp>, costs: List<Cost>, zone: ZoneId): List<OdometerReading>`. A cost's reading is at noon on its date.
    - `fun avgDailyKm(readings, now: Instant): Double?`
    - `fun calibration(readings, rides: List<Ride>, periods: List<TrackingPeriod>): Double`
    - `fun estimate(readings, rides, periods, now: Instant, zone: ZoneId): OdometerEstimate?` (null when there are no readings)
    - `fun drivenSinceRefuel(estimateKm: Double, fillUps: List<FillUp>): Double?`
  - `}`

- [ ] **Step 1: Failing tests:**
  - The baseline is the latest reading by time. Only `counted` rides that **start at or after** the baseline time add `km × calibration`.
  - Day counting uses `zone`. Each calendar day strictly after the baseline's day, up to and including yesterday, that no `TrackingPeriod` overlaps adds `avgDailyKm`. Today never adds an estimate.
  - `avgDailyKm`: readings within the last 90 days, at least 2 of them, and (max − min km) ÷ the days between the first and last → value; fewer than 2 → `null` (which then adds 0).
  - `calibration`: consider gaps between consecutive readings fully covered by one or more tracking periods. Take the last ≤5, and Σ actual ÷ Σ counted ride km in those gaps, clamped to [0.85, 1.15]. With no qualifying gaps → 1.0. For example, actual 1,000 vs GPS 800 → 1.15 (clamped).
  - Rides with `counted = false` are ignored everywhere.
  - `drivenSinceRefuel(18192.0, fillUps whose latest odometer is 17880)` → 312.0. With no fill-ups → `null`. Never negative: clamp at 0.
  - Backdated entries: the readings list is built sorted by time, and the latest time wins even if it was entered last (Review Focus 2).
- [ ] **Step 2–4:** Run → FAIL, implement, run → PASS.
- [ ] **Step 5:** Commit: "Odometer estimate, calibration and distance since refuel".

### Task 5: Fuel left, reminders, alerts and repeats (§6.5–§6.8)

**Files:** Create `FuelLevel.kt`, `ReminderStatus.kt`, `Alerts.kt`, `Repeats.kt` in `core/.../calc/`; Tests one file each.

**Interfaces:**
- Produces:
  - `data class FuelLeft(litres: Double, rangeKm: Double, fraction: Double)`; `object FuelLevel { fun estimate(tankCapacityL: Double, fillUps: List<FillUp>, estimatedOdoKm: Double, avgKmPerL: Double?): FuelLeft? }`
  - `enum DueState { OK, SOON, DUE }`; `enum Lead { KM, DAYS }`; `data class ReminderState(kmLeft: Double?, daysLeft: Long?, lead: Lead, state: DueState)`; `object ReminderStatus { fun of(r: Reminder, odoKm: Double?, today: LocalDate, avgDailyKm: Double?): ReminderState }`
  - `object Alerts { fun shouldSendRefuel(drivenKm: Double?, thresholdKm: Double, lastFillUpId: Long?, alertSentForFillUpId: Long?): Boolean; fun shouldSendFuelLow(fraction: Double?, thresholdFraction: Double, alreadySent: Boolean): Boolean; fun reminderNotification(state: DueState, r: Reminder): DueState? }`. The last one returns the state to notify about, or null.
  - `object Repeats { fun dueCopies(costs: List<Cost>, today: LocalDate): List<Cost> }`
- [ ] **Step 1: Failing tests:**
  - FuelLevel: capacity 12, full at 17,880, avg 42.6, odometer 18,192 → litres = 12 − 312/42.6 = 4.676, range = 199.2. A partial of 2 L since then adds 2 L. The result is capped to [0, 12]. A `null` average or no full fill-up → `null`.
  - ReminderStatus, service 3,000 km / 3 months, last done 17,000 km on 2026-11-01:
    - odometer 17,500, today 2026-12-16, average daily 34 → km left 2,500 (≈ 73 days) vs days left 47, so `lead = DAYS`, state OK
    - odometer 19,750 → km left 250, so SOON (≤ 300)
    - km left ≤ 0 or days left ≤ 0 → DUE
    - With a `null` average and both intervals set → `lead = KM`
    - With only `intervalMonths` set → `lead = DAYS`
    - A snoozed reminder reports OK until `snoozedUntil`
  - Alerts:
    - driven 500 with threshold 500 and nothing sent yet → true
    - the same fill-up already alerted → false
    - after a new fill-up id → true again only at ≥ 500
    - `reminderNotification`: SOON when `notifiedSoon` is false → SOON; DUE when `notifiedDue` is false → DUE; already notified → null
  - Repeats: insurance on 2025-12-20 every 12 months, today 2026-12-20 → one copy dated 2026-12-20 with `repeatOriginId` = the original's id. Running it again with the copy present → none. Today before the due date → none. Several missed periods → one copy for each.
- [ ] **Step 2–4:** Run → FAIL, implement, run → PASS.
- [ ] **Step 5:** Commit: "Fuel left, reminder status, alert and repeat rules".

### Task 6: Fuelio CSV parser (§8)

**Files:** Create `core/.../io/FuelioCsv.kt`; Test `FuelioCsvTest.kt`; fixtures `core/src/test/resources/fuelio/sample.csv` and `variants.csv`.

**Interfaces:**
- Produces: `data class ImportedVehicle(vehicle: Vehicle, fillUps: List<FillUp>, categories: List<CostCategory>, costs: List<Cost>, sourceCategoryIds: Map<Long, String>)`; `data class FuelioParseResult(vehicles: List<ImportedVehicle>, warnings: List<String>)`; `object FuelioCsv { fun parse(text: String): FuelioParseResult }`

**Known layout:** Fuelio writes one CSV file per vehicle. Each file is split into sections, and each section starts with a line `"## <Name>"` followed by a header row. The ones that matter are:
- `## Vehicle`: headers include `Name`, `TankCapacity`/`Tank1Capacity`
- `## Log`: headers include `Data` (date), `Odo (km)`, `Fuel (litres)`, `Full`, `Price (optional)` (the total cost), `VolumePrice` (price per litre), `Missed`, `City (optional)`, `Notes (optional)`
- `## CostCategories`: `CostTypeID`, `Name`
- `## Costs`: `CostTitle`, `Date`, `Odo`, `CostTypeID`, `Notes`, `Cost`, `RepeatMonths`

**Confirmed by the owner's real export.** It is at `core/src/test/resources/fuelio/owner.csv`, which is git-ignored, so the test skips it with `Assume` when the file is missing. Details it showed:
- the date format is `yyyy-MM-dd HH:mm`
- a cost `Odo` of `"0"` means no odometer, so it becomes `null`
- `## Category` (trip tags) is a known section that is ignored with **no** warning
- `RemindDate` `2011-01-01` is a placeholder and is ignored
- `CostTitle` becomes `Cost.title`
- `Tank1Capacity` becomes `tankCapacityL`
- `FuelType` codes and the `km/l (optional)` column are not imported, but the test uses the km/L column

Make `sample.csv` by hand with the same structure (made-up vehicle name and numbers) so CI has a fixture.

- [ ] **Step 1: Failing tests:**
  - `sample.csv`: 1 vehicle, N fill-ups with the right odometer, litres, total, full and missed values, the categories, and costs linked to the right category
  - `owner.csv` (skipped if missing):
    - vehicle "Pulsar n160 FI Abs" with tank 14.0
    - 48 fill-ups, the first at 2024-08-09 17:19 / 2,530 km and the last at 2026-12-16 15:46 / 18,645 km
    - 12 costs and 9 categories, with **zero warnings**
    - fuel total 53,105.74 and other costs 49,660.00
    - `Mileage.average` = 41.44 (±0.01)
    - for every full fill-up whose Fuelio `km/l (optional)` value is > 0, `Mileage.intervals` gives the same km/L (±0.01)
    - costs with `Odo` "0" have a `null` odometer
  - Columns are found **by header name**, so reordering the columns gives the same result
  - Dates parse as `yyyy-MM-dd`, `yyyy-MM-dd HH:mm` and `yyyy-MM-dd HH:mm:ss`. A date-only fill-up gets the time 12:00.
  - Numbers with a decimal comma inside quotes (`"5,25"`) parse as 5.25
  - Quoted fields with commas, embedded quotes (`""`) and newlines in notes parse correctly
  - An unknown section (`## TripLog`) is skipped and gets **one** warning naming it. An unknown column in a known section gets one warning.
  - A row that can't be parsed (for example a missing odometer) is skipped with a warning that has its line number, and is never dropped silently (Review Focus 1)
  - `pricePerLitre` missing but `Price` and litres present → it's calculated with `FillUpMath.complete`
- [ ] **Step 2–4:** Run → FAIL, implement (a small hand-written RFC-4180 reader, with no library), run → PASS.
- [ ] **Step 5:** Commit: "Fuelio CSV parser".

### Task 7: Ride distance filter (§7)

**Files:** Create `core/.../tracking/RideDistance.kt`; Test `RideDistanceTest.kt`

**Interfaces:**
- Produces: `data class LocationFix(time: Instant, lat: Double, lon: Double, accuracyM: Float)`; `class RideDistance(maxAccuracyM: Float = 30f, maxSpeedKmh: Double = 180.0) { fun add(fix: LocationFix): Boolean; val km: Double; val lastFixTime: Instant? }`. `add` returns whether the fix was accepted.
- [ ] **Step 1: Failing tests:**
  - Three fixes along a straight line 100 m apart, 10 s apart → km ≈ 0.2 (±1 %), using haversine
  - A fix with accuracy 50 m is rejected
  - A fix 2 km away 5 s later (1,440 km/h) is rejected, and the next good fix measures from the last accepted one (Review Focus 5)
  - A ride across midnight adds up normally
  - The first fix only sets the start point, so its distance is 0
- [ ] **Step 2–4:** Run → FAIL, implement, run → PASS.
- [ ] **Step 5:** Commit: "Ride distance with GPS filtering".

### Task 8: Import merge, export and backup (§8)

**Files:** Create `ImportMerge.kt`, `CsvExport.kt`, `Backup.kt` in `core/.../io/`; Tests for each. Add kotlinx-serialization to `:core`.

**Interfaces:**
- Produces:
  - `data class ImportSummary(fillUps: Int, costs: Int, categories: Int, duplicatesSkipped: Int, totalKm: Double, from: LocalDate?, to: LocalDate?, warnings: List<String>)`
  - `data class ImportPlan(vehicle: ImportedVehicle, newFillUps: List<FillUp>, newCosts: List<Cost>, newCategories: List<CostCategory>, categoryIdMap: Map<Long, Long?>, summary: ImportSummary, lastOilChange: OdometerOnDate?)`; `data class OdometerOnDate(km: Double, date: LocalDate)`. `lastOilChange` is the latest imported cost whose title contains "oil change" (case-insensitive) and has a non-null odometer.
  - `object ImportMerge { fun plan(imported: ImportedVehicle, existingFillUps: List<FillUp>, existingCosts: List<Cost>, existingCategories: List<CostCategory>, warnings: List<String>): ImportPlan }`. Duplicate keys:
    - fill-up: (date, odometer rounded to 0.1, total rounded to 0.01)
    - cost: (date, amount rounded to 0.01, category name lowercased)
    - Categories are matched by name, case-insensitive.
  - `object CsvExport { fun fillUps(list: List<FillUp>): String; fun costs(list: List<Cost>, categories: List<CostCategory>): String }`. Headers:
    - fill-ups: `date,odometer_km,litres,price_per_litre,total,full,missed_previous,station,note`
    - costs: `date,category,amount,odometer_km,note,repeat_every_months`
  - `@Serializable data class BackupData(version: Int = 1, exportedAt: String, vehicles, fillUps, costs, categories, reminders, rides, trackingPeriods, settings: Map<String, String>)`; `object Backup { fun encode(d: BackupData): String; fun decode(json: String): BackupData }`. `decode` rejects a `version > 1` with `IllegalArgumentException("Backup is from a newer app version")`.
- [ ] **Step 1: Failing tests:**
  - Planning the same imported vehicle twice against the result of the first → the second plan has 0 new items, and `duplicatesSkipped` equals the count (Review Focus 4)
  - Existing local entries not in the file are kept (the plan only adds)
  - The summary totals and the from/to dates are correct
  - With `owner.csv` (skipped if missing), `lastOilChange == OdometerOnDate(16700.0, 2026-10-17)`
  - A CSV export round-trips quoting for notes containing commas and quotes
  - `Backup.decode(Backup.encode(x)) == x`, and a newer version → throws
- [ ] **Step 2–4:** Run → FAIL, implement, run → PASS.
- [ ] **Step 5:** Commit: "Import merge, CSV export and backup".

### Task 9: Room database and repository

**Files:** Create `app/.../data/Entities.kt`, `Daos.kt`, `AppDatabase.kt`, `Mappers.kt`, `Repository.kt`, `Prefs.kt`; Test `app/src/test/.../data/RepositoryTest.kt` (Robolectric, in-memory database).

**Interfaces:**
- Consumes: the Task 1 models, `ImportPlan` (Task 8) and `BackupData` (Task 8).
- Produces: one entity for each model plus `TrackingPeriodEntity`. Times are stored as epoch millis or ISO strings through TypeConverters. Foreign keys cascade when a vehicle is deleted.
  - `class Repository(db: AppDatabase, prefs: Prefs)` with:
    - `Flow`s: `vehicles()`, `fillUps(vehicleId)`, `costs(vehicleId)`, `categories()`, `reminders(vehicleId)`, `rides(vehicleId)`, `trackingPeriods()`
    - suspend `save…`/`delete…` for each type
    - `applyImport(plan: ImportPlan): Long` (one transaction, returns the vehicle id)
    - `exportBackup(): BackupData`
    - `restoreBackup(d: BackupData)` (one transaction that replaces everything)
    - `seedDefaults()`: the §5.3 categories, with Oil change and Service linked to their reminder kinds, run only on an empty database
  - `Prefs` (DataStore): `selectedVehicleId`, `trackedVehicleId`, `trackingEnabled`, `refuelAlertKm = 500`, `refuelAlertOn = true`, `fuelLowOn = false`, `fuelLowFraction = 0.15`, `refuelAlertSentForFillUpId`, `fuelLowSent`, `units` (`KM_L` | `L_100KM`), `distanceUnit`, `volumeUnit`, `currency`, `onboardingDone`.
- [ ] **Step 1: Failing tests:**
  - Save and read back every type
  - `applyImport` then `fillUps` gives the planned count
  - Restore after export gives equal data
  - Deleting a vehicle cascades
  - `seedDefaults` runs once and leaves a non-empty database alone
- [ ] **Step 2–4:** Run `./gradlew :app:testDebugUnitTest` → FAIL, implement, run → PASS.
- [ ] **Step 5:** Commit: "Room database and repository".

### Task 10: Theme, navigation shell, formatting, onboarding

**Files:** Create `ui/theme/{Color,Type,Theme}.kt` (fonts bundled as `res/font/*.ttf` from Google Fonts, OFL), `ui/nav/AppNav.kt`, `ui/common/VehicleSwitcher.kt`, `ui/common/Format.kt`, `ui/onboarding/OnboardingScreen.kt` + `OnboardingViewModel.kt`; Test `FormatTest.kt`.

**Interfaces:**
- Produces:
  - `AppNav` with bottom tabs `home`, `log`, `stats`, `reminders`, and routes `settings`, `fillup/{id}`, `cost/{id}`, `reminder/{id}`, `onboarding`
  - `Format.distance(km, unit)`, `Format.volume(l, unit)`, `Format.economy(kmPerL, mode)` (L/100 km = 100 ÷ km/L), `Format.money(amount, currency)`, `Format.orDash(x: Double?)` (`"—"` for null, NaN or infinite)
- [ ] **Step 1:** Failing `FormatTest`:
  - `economy(42.6, L_100KM) == "2.35"`
  - `orDash(null) == "—"`, and the same for `Double.NaN`
  - Miles: `distance(160.934, MI) == "100"`
- [ ] **Step 2:** Implement, then run → PASS.
- [ ] **Step 3:** Onboarding (§5.8):
  - welcome, with "Import from Fuelio" (goes to the import flow of Task 17) or "Start fresh"
  - vehicle (name, type, tank litres, current odometer)
  - intervals: oil change km/months, and service pre-filled 3,000 km / 3 months
  - the tracking explainer, then the permission requests in order: fine location → background location → activity recognition → notifications (API 33+). Each refusal is recorded, and the explainer says that estimating will be used.
  - Sets `onboardingDone`.
- [ ] **Step 4:** Robolectric Compose test: on a fresh install the start route is `onboarding`, and after it is done the start route is `home`.
- [ ] **Step 5:** Commit: "Theme, navigation, formatting and onboarding".

### Task 11: Fill-up and cost forms (§5.2, §5.3)

**Files:** Create `ui/forms/FillUpForm.kt`, `FillUpViewModel.kt`, `CostForm.kt`, `CostViewModel.kt`; Test `FillUpViewModelTest.kt`, `CostViewModelTest.kt`.

**Interfaces:**
- Consumes: `FillUpMath.complete`, `Repository`.
- Produces: `FillUpViewModel(repo, vehicleId, editId: Long?)` with `state: StateFlow<FillUpFormState>`, `onLitres/onPrice/onTotal/onOdometer…`, `save(): SaveResult` (`Saved | NeedsConfirm(message) | Invalid(field)`); `CostViewModel` the same, with `save()` returning `Saved(markReminderDone: ReminderKind?)` when the category is linked.
- [ ] **Step 1: Failing ViewModel tests:**
  - The odometer starts as `""`, and the hint shows "Last: 17,880 km" (Global Constraints)
  - Typing litres 2 then price 120 makes total 240. Typing total afterwards recalculates the field that was edited least recently.
  - An odometer ≤ the previous entry → `NeedsConfirm("Odometer is lower than your last entry (17,880 km). Save anyway?")`
  - An empty odometer → `Invalid(ODOMETER)`
  - Full defaults to true and missed to false
  - Saving a cost in the "Oil change" category → `Saved(markReminderDone = OIL_CHANGE)`. Confirming updates that reminder's `lastDoneOdometerKm`/`lastDoneDate` and clears `notifiedSoon`/`notifiedDue`.
  - After saving a fill-up, `Prefs.fuelLowSent` is reset
- [ ] **Step 2:** Implement the ViewModels until the tests pass. Then build the Compose forms. On the fill-up form, the litres, price and total fields use numeric keyboards, and the station field suggests past stations. The cost form has a category picker and an optional "Repeat every N months".
- [ ] **Step 3:** Commit: "Fill-up and cost forms".

### Task 12: Home dashboard (§5.1)

**Files:** Create `ui/home/HomeViewModel.kt`, `HomeScreen.kt`, `RingGauge.kt`, `Tile.kt`; Test `HomeViewModelTest.kt`.

**Interfaces:**
- Consumes: `Mileage.average`, `Spending.*`, `OdometerEstimator.*`, `FuelLevel.estimate`, `ReminderStatus.of`, and the Repository flows.
- Produces: `data class HomeUi(vehicleName, odometerKm: Double?, drivenSinceRefuel: Double?, alertKm: Double, alertFired: Boolean, trackingStatus: TrackingStatus /* ON, ESTIMATE_OFF, NO_PERMISSION */, rangeKm: Double?, mileage: Double?, costPerKm: Double?, spentMonth: SpendBreakdown, spentOverall: Double, since: LocalDate?, oil: ReminderState?, oilIntervalText: String?, service: ReminderState?)`. The `HomeViewModel(repo, prefs, clock: Clock)` exposes `ui: StateFlow<HomeUi>`.
- [ ] **Step 1: Failing ViewModel tests**, with a fake repository and a fixed clock:
  - The sample data from the approved mockup gives driven 312, mileage 42.6, oil 620 km, and service lead KM with 1,180 km
  - A vehicle with no data gives every number null and no crash (Review Focus 3)
  - Editing a fill-up's odometer changes `drivenSinceRefuel` on the next emission (Review Focus 2)
- [ ] **Step 2:** Implement the ViewModel until it passes.
- [ ] **Step 3:** Build the UI to match the approved mockup "D · Gauge + tiles" (https://claude.ai/artifact/JnYpVFx2ibApNN5qMHbhYk; values in Global Constraints):
  - the header: vehicle switcher and odometer
  - the refuel banner when `alertFired`
  - a 210 dp ring gauge (track `#F0EFEC`, accent arc, round cap) with the big number, "km since refuelled", "N km to refuel alert" or "Refuel alert sent", and the status line ("GPS tracking on · about N km of fuel left" / "Estimated · tracking off")
  - a 2 × 3 tile grid: Mileage, Cost per km, Spent this month ("Fuel x · other y"), Spent overall ("Since d MMM yyyy"), Oil change, Next service. The oil and service tiles use the warning style when SOON and read "Due now" when DUE.
  - the floating "+ Fill-up" button, with long-press → the cost form
  - tapping a tile → Stats, or that reminder
- [ ] **Step 4:** A Robolectric Compose test checks that the tile labels and "—" for empty data are shown.
- [ ] **Step 5:** Commit: "Home dashboard".

### Task 13: Log screen (§5.4)

**Files:** Create `ui/log/LogViewModel.kt`, `LogScreen.kt`; Test `LogViewModelTest.kt`.

**Interfaces:** Produces `sealed class LogRow { MonthHeader(yearMonth, total), FillUpRow(fillUp, kmPerLitre: Double?), CostRow(cost, categoryName) }`; `LogViewModel.rows(filter: LogFilter): StateFlow<List<LogRow>>`; `LogFilter { All, Fuel, Category(id) }`; `delete(id)` + `undoDelete()`.
- [ ] **Step 1: Failing tests:**
  - Rows are newest first, grouped by month with correct totals
  - The km/L comes from `Mileage.intervals` and appears only on closing fill-ups
  - The filters work
  - Delete followed by undo restores the identical row
- [ ] **Step 2:** Implement, then build the UI (filter chips, swipe-to-delete, Undo snackbar, tap → the form).
- [ ] **Step 3:** Commit: "Log screen".

### Task 14: Stats screen (§5.5)

**Files:** Create `ui/stats/StatsViewModel.kt`, `StatsScreen.kt`; Test `StatsViewModelTest.kt`.

**Interfaces:** Produces `enum StatsMetric { SPENDING, MILEAGE, DISTANCE }`; `enum StatsRange { M6, M12, ALL }`; `data class StatsUi(bars: List<Bar(yearMonth, value: Double?)>, selected: YearMonth, headline: Double?, changePct: Int?, breakdown: List<BreakdownRow(label, value, fraction)>, totals: StatsTotals)`.
- [ ] **Step 1: Failing tests:**
  - SPENDING bars equal `Spending.between` for each month
  - Selecting a month gives a category breakdown whose fractions add up to 1
  - MILEAGE gives each fill-up's km/L for intervals that close in that month
  - DISTANCE uses the readings
  - A month with no data → a `null` bar, shown as empty
- [ ] **Step 2:** Implement, then build the UI with a segmented control, a Vico column chart with tap-to-select (selected bar in accent, others `#D9D6CF`), the breakdown under it, and the totals list.
- [ ] **Step 3:** Commit: "Stats screen".

### Task 15: Reminders screen, notifications and daily check (§5.6, §6.6–§6.8)

**Files:** Create `ui/reminders/RemindersScreen.kt`, `ReminderEditScreen.kt`, `RemindersViewModel.kt`, `notify/Notifier.kt`, `work/DailyCheckWorker.kt`; Test `DailyCheckWorkerTest.kt` (Robolectric + WorkManager test helpers).

**Interfaces:**
- Produces:
  - `Notifier` with channels `alerts` (refuel/fuel low), `reminders` and `tracking`, and functions `refuel(drivenKm)`, `fuelLow(rangeKm)`, `reminder(r, state)`, `rideConfirm(ride)`, `permissionLost()`
  - `object Checks { suspend fun runAll(repo, prefs, notifier, now) }`, which both the worker and the tracking service call
  - `DailyCheckWorker`, scheduled as unique periodic work every 24 h in `FuelTrackerApp.onCreate`
- [ ] **Step 1: Failing tests** for `Checks.runAll`:
  - Repeats are generated
  - The refuel notification is sent once for each fill-up (Alerts rules)
  - With the fuel-left alert on, it is sent once when the fraction drops below 0.15, and not while it is off
  - A SOON reminder notifies once and sets `notifiedSoon`
  - A DUE one notifies once and sets `notifiedDue`
  - Nothing is sent twice when `runAll` is called twice
- [ ] **Step 2:** Implement until it passes.
- [ ] **Step 3:** Build the screens:
  - a list with a progress bar for each reminder
  - edit (name, interval km, interval months, last done odometer and date, soon thresholds)
  - "Mark done now" and snooze 7 days
  - built-in Oil change and Service can be edited but not deleted
- [ ] **Step 4:** Commit: "Reminders, notifications and daily check".

### Task 16: Automatic distance tracking (§7)

**Files:** Create `tracking/TransitionRegistrar.kt`, `TransitionReceiver.kt`, `RideTrackingService.kt`, `BootReceiver.kt`, `RideConfirmReceiver.kt`, `ui/settings/RidesScreen.kt`; Modify `AndroidManifest.xml` (permissions `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `ACTIVITY_RECOGNITION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`; service `foregroundServiceType="location"`); Test `RideTrackingServiceTest.kt` (Robolectric with a fake location source).

**Interfaces:**
- Consumes: `RideDistance` (Task 7), `Checks.runAll` (Task 15), `Notifier.rideConfirm`.
- Produces:
  - `TransitionRegistrar.register(context)`: IN_VEHICLE and ON_BICYCLE, ENTER and EXIT. It is called on app start, from `BootReceiver` (BOOT_COMPLETED, MY_PACKAGE_REPLACED), and when tracking is switched on.
  - `RideTrackingService` actions `START_AUTO`, `START_MANUAL` and `STOP`, with a `LocationSource` interface (the real one wraps FusedLocationProviderClient at high accuracy, 5 s; tests inject a fake).
  - `RideConfirmReceiver` handles the `NOT_ON_BIKE` action with a ride id.
- [ ] **Step 1: Failing tests:**
  - START_AUTO plus fake fixes, then STOP → a `Ride(auto=true, counted=true)` with the filtered km is saved, `rideConfirm` is called, and `Checks.runAll` runs
  - No movement (accepted fixes within 50 m) for 5 minutes → it stops by itself
  - START_MANUAL → saves with `auto=false` and **no** confirmation notification
  - NOT_ON_BIKE → `counted=false`, and if the refuel alert for the current fill-up was set off by this ride, it is withdrawn (clear `refuelAlertSentForFillUpId`, cancel the notification)
  - A ride under 0.3 km is discarded
  - Missing permissions at start → no service, `TrackingPeriod` closed, `permissionLost()` sent once
- [ ] **Step 2:** Implement until it passes. While tracking is on and permitted, a `TrackingPeriod` stays open, and it is closed when tracking is switched off or a permission is revoked (checked on app start and in the daily check).
- [ ] **Step 3:** RidesScreen lists the last 30 days of rides with a counted/not-counted switch. Settings › Distance tracking has the on/off switch, the permission status with a "Fix" shortcut to the app's system settings, the tracked vehicle, and "Start ride now"/"Stop". Add the same Start/Stop to the tracking notification.
- [ ] **Step 4:** Manual check on the Pixel 7, written into `docs/manual-tests.md`:
  - a 2 km ride is detected and its distance is within 5 % of the bike's trip meter
  - the confirmation notification appears, and "Not on bike" removes the ride
  - there is no tracking notification while walking
- [ ] **Step 5:** Commit: "Automatic ride distance tracking".

### Task 17: Settings, import, export, backup (§5.7, §8)

**Files:** Create `ui/settings/SettingsScreen.kt`, `VehiclesScreen.kt`, `ImportScreen.kt`, `ImportViewModel.kt`, `DataViewModel.kt`; Test `ImportViewModelTest.kt`.

**Interfaces:**
- Consumes: `FuelioCsv.parse`, `ImportMerge.plan`, `Repository.applyImport/exportBackup/restoreBackup`, `CsvExport`, `Backup`.
- Produces: `ImportViewModel` with states `Idle → Parsing → Preview(plans: List<ImportPlan>) → Done(vehicleId) | Error(message)`. Each selected file is parsed; Fuelio writes one CSV per vehicle, so selecting several files is allowed. Each imported vehicle is matched to an existing vehicle by name, otherwise a new one is created.
- [ ] **Step 1: Failing tests:**
  - Picking `sample.csv` → `Preview` with the summary numbers from Task 8
  - Confirming → `Done`, and the Repository has the rows
  - Importing the same file again → the preview shows "0 new, N duplicates skipped" (Review Focus 4)
  - A non-Fuelio file → `Error("This doesn't look like a Fuelio CSV export")`
  - The warnings are listed in the preview
  - The preview has a starting-odometer field pre-filled with `0`, saved to `Vehicle.startOdometerKm`
  - The preview has a checked "Set oil change reminder from last oil change (16,700 km, 17 Oct 2026)" option. Importing with it checked updates the OIL_CHANGE reminder's `lastDoneOdometerKm`/`lastDoneDate`.
- [ ] **Step 2:** Implement, then build:
  - the import screen: an SAF `OpenMultipleDocuments` picker for `text/*`, a preview card for each vehicle ("58 fill-ups, 23 costs, Mar 2024 – Dec 2026, 2 warnings ▸") and an Import button
  - export: SAF `CreateDocument`, two CSVs
  - backup: `fuel-tracker-backup-YYYY-MM-DD.json` via `CreateDocument`; restore via `OpenDocument` with a confirm dialog "This replaces all data in the app."
  - vehicles: add, edit, archive
  - units, currency and refuel alert settings, as in §5.7
- [ ] **Step 3:** Commit: "Settings, Fuelio import, export and backup".

### Task 18: Import check on the owner's phone

The owner's export is already in the project (Task 6 tests it).
- [ ] **Step 1:** Run the full test suite with `owner.csv` present. Expected: all PASS, including the owner.csv tests.
- [ ] **Step 2:** Send the owner a debug APK. They run the import on their phone and compare the totals with Fuelio's own statistics screen.
- [ ] **Step 3:** Record the result in `docs/manual-tests.md` and commit: "Import verified on device".

### Task 19: Signed releases

**Files:** Create `.github/workflows/release.yml`; Modify `app/build.gradle.kts` (a `release` signingConfig read from env vars `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; R8 on, with keep rules for kotlinx-serialization and Room).
- [ ] **Step 1:** Generate the keystore once with `keytool` and give the owner the base64 version and passwords to store as repository secrets. **The keystore file is never committed.** The owner keeps an offline copy, because losing it means future updates can't install over the old app.
- [ ] **Step 2:** On a `v*` tag, `release.yml` runs the tests, runs `assembleRelease`, and attaches `fuel-tracker-<tag>.apk` to a GitHub Release.
- [ ] **Step 3:** Verify: tag `v0.1.0`, the workflow passes, then download and install the APK on the Pixel 7 over a previous release build. The data is still there.
- [ ] **Step 4:** Commit: "Signed release workflow".
