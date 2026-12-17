# Fuel Tracker: design

Working name: **Fuel Tracker** (the owner can rename it later).
Date: 2026-12-16

## 1. Intent

The owner logs fuel and running costs for their motorbike in Fuelio today.
They want their own Android app that does the same job, because:

- Fuelio's dashboard is not interactive or easy to read at a glance.
- Some features are locked or hard to reach. In their own app, nothing is locked.
- They want something Fuelio does not do: know roughly how far they have ridden
  since refuelling **without typing in the odometer**, and get a notification
  when it is time to refuel (by default every 500 km).

Fuelio is the functional reference only. The name, look and code are original.
Nothing is copied from Fuelio's app, assets or code. The app does read Fuelio's
CSV export, so the owner's existing history comes with them.

It is a personal app for one person, installed on a Google Pixel 7, and it
must also work on other Android phones.

## 2. Goals, non-goals, anti-goals

**Goals**
- Fast logging of fill-ups and other costs.
- A home screen that answers "how am I doing, and when do I need fuel,
  an oil change or a service?" in one glance (design in §5.1).
- Distance since refuelling, tracked automatically while riding.
- Oil change and service reminders based on km **or** time, whichever comes first.
- All existing Fuelio history imported.
- The owner's data is never locked in: CSV export, plus a full backup and restore.

**Non-goals (first version)**
- GPS trip logging with routes and maps (only distance is tracked).
- Fuel prices, station maps, or anything else that needs an online service.
- A home screen widget.
- An iPhone app, a web app, or a Play Store release.
- Accounts, cloud sync, or sharing between several people.

**Anti-goals (it fails even if it technically works when...)**
- It drains the battery noticeably when the owner is not riding.
- Logging a fill-up takes longer than in Fuelio.
- The dashboard numbers are wrong or unexplained. Every number must be
  computable from the logs by the rules in §6.
- Imported Fuelio history is silently lost or changed.
- It nags: there are no repeated notifications for the same thing.

## 3. Constraints

- Android only. It runs on Android 8.0 (API 26) and newer, and is tested
  on a Pixel 7.
- The app is installed by downloading an APK (sideloading), not from the Play Store.
- All data stays on the device. It works fully offline.
- Builds and tests run in the development container (the Android SDK can be
  downloaded there). GitHub Actions makes the release APKs, signed with a
  stable key kept as a repository secret, so updates install over the old
  version. During development, test APKs can also be sent to the owner
  directly.
- Background location on Android needs a foreground service with a visible
  notification while tracking, plus "Allow all the time" location permission.
  The app must ask for this clearly and still work if the owner refuses
  (falling back to the estimate in §6.4).

## 4. Approaches considered

| Approach | Trade-off | Verdict |
|---|---|---|
| **Native Kotlin + Jetpack Compose** | Android only. It has direct, well-supported access to Activity Recognition, foreground location services, WorkManager and notifications. | **Chosen.** The automatic distance tracking is the riskiest feature, and native is the most reliable way to build it. |
| Flutter / React Native | Could target iPhone later. Background location and activity detection go through third-party plugins that are less reliable. | Rejected: iPhone isn't wanted, and it weakens the key feature. |
| Installable web app (PWA) | No install step. It cannot track location in the background. | Rejected: the 500 km alert would not work. |

For the distance tracking itself, the owner chose **GPS tracking that starts
automatically while riding** plus **an estimate from riding habits as a fallback**.
They rejected a Bluetooth OBD-II dongle (extra hardware, and the plug isn't
standard on motorbikes).

## 5. What the owner sees

Visual style, as approved on the mockup canvas: a white background with
near-black text, one orange accent (#FF5A1F) for the gauge, highlights and the
main button, Space Grotesk for big numbers, and Inter for everything else.
There is a dark theme that follows the phone's setting. Text and controls are
large, and every tap target is at least 44 dp.

Bottom navigation has four tabs: **Home, Log, Stats, Reminders**. Settings
opens from Home. A vehicle switcher ("My bike ▾") sits at the top of Home,
Log and Stats.

### 5.1 Home (dashboard) — the approved design, "D · Gauge + tiles"

The mockup is at https://claude.ai/artifact/JnYpVFx2ibApNN5qMHbhYk (owner's private design canvas).

From top to bottom:

1. **Header:** the vehicle switcher, and on the right the *estimated current
   odometer* (§6.4).
2. **Refuel banner** (only when the refuel alert has fired): "512 km since you
   refuelled. Time to fill up?" with an orange outline. Logging a fill-up
   removes it.
3. **Ring gauge:** the big number is *km driven since the last fill-up*. The
   ring fills toward the refuel alert distance (default 500 km). Under the
   number: "188 km to refuel alert", or "Refuel alert sent". Under the ring is
   a status line with a dot: "GPS tracking on · about 199 km of fuel left".
   When tracking is off, it reads "Estimated · tracking off".
4. **Six tiles** in a 2-column grid, all the same size, none expandable:
   - **Mileage:** average km/L, labelled "Average, full tank to full tank"
     (§6.1).
   - **Cost per km:** all money spent divided by all km ridden, overall
     (§6.2).
   - **Spent this month:** the calendar month to date, with a "Fuel x ·
     other y" split.
   - **Spent overall:** with "Since <first log date>".
   - **Oil change:** "620 km to go", plus the interval underneath.
   - **Next service:** whichever is closer as the big number (km or days),
     the other underneath. Example: "1,180 km to go / or in 41 days".
   - An oil change or service tile turns orange (tint, outline, bold note)
     when it is ≤ 300 km or ≤ 14 days away, and reads "Due now" when it is
     overdue.
5. **Floating "+ Fill-up" button** (orange, bottom right). A long-press or a
   small secondary button offers "+ Cost".

Tapping a tile opens the relevant detail: Mileage and the cost tiles open
Stats, and the oil change and service tiles open that reminder.

### 5.2 Add / edit fill-up
- Fields: date and time (default now), odometer, and fuel. The odometer
  field **starts empty and is required**: the owner reads the real odometer
  off the bike at every fill-up (owner's decision). The app never pre-fills
  an estimate here. The last logged reading is shown under the field as a
  reference ("Last: 17,880 km").
  For fuel, the owner enters **any two of** litres, price per litre and total
  cost, and the third is calculated. There is also a **Full tank** toggle (on
  by default), a **"I missed logging a previous fill-up"** toggle (off),
  station (free text, with suggestions from past entries) and a note.
- Validation: the odometer must be greater than the previous entry and less
  than the next one by date. If not, show a clear warning that the owner can
  override.
- Saving resets "driven since refuel" to 0 and recalibrates the odometer
  estimate (§6.4).

### 5.3 Add / edit cost
- Fields: date, category, title (e.g. "Engine oil change"), amount, optional
  odometer, note, and an optional
  **repeat** (every N months or years, e.g. yearly insurance).
- Default categories: Oil change, Service, Repair, Parts, Insurance, Tax and
  registration, Parking, Tolls, Washing, Accessories, Other. The owner can
  add, rename and hide categories.
- If the category is linked to a reminder (Oil change → oil change reminder,
  Service → service reminder), saving offers "Mark oil change as done at
  18,192 km?", with that choice already selected.

### 5.4 Log
A single chronological list of fill-ups and costs for the selected vehicle,
newest first, grouped by month with a total for each month. Each fill-up row
shows the date, litres, total, odometer and the km/L for that tank (if it
closes a full-to-full interval). The list can be filtered by All, Fuel, or
Costs by category. Tap a row to edit it. Swipe to delete, with an Undo
snackbar.

### 5.5 Stats
This screen reuses the interactive pattern from mockup B. A segmented control
switches between Spending, Mileage and Distance, and a bar chart shows the
last 6 or 12 months, or all time. **Tapping a bar** shows a breakdown under
the chart: spending by category, km/L for each fill-up in that month, or km
for that month. There is also a list of totals for the selected period (fuel,
costs, litres, km, average price per litre).

### 5.6 Reminders
A list of reminders with progress toward each one. Two are built in and
pre-filled:
- **Oil change:** every N km and/or every M months. The owner sets the
  defaults on first run; the starting value is a suggestion.
- **Service:** every **3,000 km or 3 months, whichever comes first** (the
  owner's real rule).

The owner can add custom reminders (chain lube, tyres, insurance renewal…),
each by km, by time, or both. Each reminder stores the odometer and date when
it was last done.

### 5.7 Settings
- Vehicles: add, edit or archive them. Each has a name, type (motorbike, car,
  other), tank capacity in litres, starting odometer, and photo or colour
  (optional).
- Units: km or miles, litres or gallons, km/L or L/100 km. The defaults are
  km, litres and km/L.
- Currency: a symbol or code shown next to amounts. The default comes from
  the phone's region, and the owner can change it.
- Refuel alert: "every N km since fill-up" (default 500, on), "when estimated
  fuel left drops below X%" (default 15%, off), or both.
- Distance tracking: on/off, with the permission status and a "fix
  permissions" shortcut. It also has a **"Start ride now"** manual button, for
  when automatic detection misses a ride.
- Data: import a Fuelio CSV, export to CSV, back up to a file, and restore
  from a backup.

### 5.8 First run
1. A welcome screen: import from Fuelio, or start fresh.
2. Add or confirm the vehicle (name, tank capacity, current odometer).
3. Set the oil change and service intervals (service is pre-filled with
   3,000 km / 3 months).
4. Explain distance tracking in one screen, then ask for permissions in
   Android's required order: location → "Allow all the time" → physical
   activity → notifications. If any are refused, fall back to estimating and
   say so.

## 6. Rules and calculations

All of these are pure functions with unit tests (§8).

### 6.1 Mileage (full tank to full tank)
- An **interval** runs from one full fill-up to the next full fill-up. Its
  distance is the odometer difference. Its fuel is the sum of litres of every
  fill-up *after* the first one, up to and including the closing one, so
  partial fills in between count.
- If any fill-up inside the interval, or the closing one, has "missed a
  previous fill-up" set, the interval is **invalid**. It is excluded from
  mileage, but its km and money still count everywhere else.
- **Average mileage** = Σ distance of valid intervals ÷ Σ litres of valid
  intervals (not the average of the per-tank values).
- The mileage for each tank is shown on the closing fill-up in Log.

### 6.2 Cost per km (overall)
(Σ all fuel cost + Σ all other costs) ÷ (highest recorded odometer −
the vehicle's starting odometer if set, otherwise the lowest recorded odometer),
for the selected vehicle. Show "—" when the
distance is under 100 km.

### 6.3 Spent this month / overall
Fuel totals plus cost amounts, for the calendar month to date and for all
time. Repeating costs count once they have been generated (§6.7).

### 6.4 Estimated current odometer and "driven since refuel"
- Every odometer stored on a fill-up or cost is a real reading typed by the
  owner. The estimate is only ever shown, never saved as a reading, so the
  calculations below never compare GPS with itself.
- **Baseline** = the most recent entry (fill-up or cost) that has an odometer
  reading.
- **Estimated odometer** = baseline + distance travelled since the baseline's
  timestamp, where that distance is:
  - the GPS distance tracked since then × the **calibration factor**, plus
  - for each full calendar day since then when tracking was **off or not
    permitted**, the **average daily km**. That is the km between the
    first and last odometer readings in the past 90 days ÷ days, with at least
    two readings needed, otherwise 0.
- **Calibration factor**: over the last up-to-5 gaps between odometer
  readings during which tracking stayed on the whole time, it is Σ actual km
  ÷ Σ GPS km, clamped to 0.85–1.15. It defaults to 1.0. This corrects GPS
  that consistently reads short or long.
- **Driven since refuel** = estimated odometer − the odometer of the
  most recent fill-up (full or partial).
- When the owner logs a real odometer, it becomes the new baseline. Any
  drift is corrected then.

### 6.5 Fuel left / range (for the optional %-based alert and the status line)
Estimated litres in the tank = tank capacity − (km since the last *full*
fill-up ÷ average mileage) + litres from partial fills since then, capped
to 0…capacity. Range = litres × average mileage. Hide it when no average
mileage exists yet.

### 6.6 Reminders ("whichever comes first")
- For each reminder: km left = (last-done odometer + interval km) − estimated
  odometer, and days left = (last-done date + interval months) − today.
- If both are set, the reminder shows whichever runs out first. To compare
  km with days, convert km left to days using the average daily km. If there
  is no average yet, show km.
- **Due soon**: ≤ 300 km or ≤ 14 days. The owner can change these numbers
  for each reminder.
- **Notifications**: one when it becomes due soon, one when it becomes due.
  There are no repeats until it is marked done or snoozed.

### 6.7 Repeating costs
A cost with a repeat rule creates its next occurrence on its due date. A
daily background check generates any due copies, each linked to its origin
so they can be edited or stopped together.

### 6.8 Refuel alert
- Fixed distance: when driven since refuel first reaches N km (default 500)
  after a fill-up, send **one** notification: "You've ridden 500 km since
  refuelling." It is not sent again until the next fill-up.
- Fuel-left mode (if enabled): one notification when the estimated fuel left
  drops below X% of the tank.
- These are checked whenever new tracked distance is saved, and by a daily
  background job (for estimate-only mode).

## 7. Automatic distance tracking

- **Detection:** Google Play Services Activity Recognition *Transition API*.
  When an IN_VEHICLE ENTER is received, start tracking. Motorbikes are
  sometimes classified as ON_BICYCLE, so that also starts tracking (builder's
  call: the ride confirmation below filters out real bicycle trips). When the
  matching EXIT is received (no tracked activity type still entered), stop. With no movement, a manual ride (or an automatic ride after every type has exited) stops after 5 minutes; an automatic ride whose activity is still entered stops after 10 minutes (owner's choice, for traffic stops).
- **Which vehicle:** rides belong to the **tracked vehicle**, a setting under
  Distance tracking. It defaults to the first vehicle (the bike).
- **Ride confirmation (owner's decision):** the phone can't tell a bus or car
  from the bike. So when an automatically detected ride ends, one
  notification asks "Rode 23 km. Was this on My bike?", with a **Not on bike**
  action. **If it's ignored, the ride counts.** A ride marked "Not on bike" is
  removed from all distance totals, and any refuel alert it set off is
  withdrawn. Rides started manually are not asked about. Distance tracking
  settings has a list of the last 30 days of rides, where any ride can be
  switched between counted and not counted.
- **Tracking:** a foreground service (type `location`) with the notification
  "Tracking ride distance". It uses Fused Location at high accuracy, about
  every 5 s.
- **Filtering:** drop fixes with accuracy worse than 30 m, and drop any jump
  that implies more than 180 km/h. Distance is the sum of the remaining
  points.
- **Stored:** one record per ride (vehicle, start, end, km, started
  automatically or manually, counted or not on bike). No route points are kept after the ride ends.
- **Manual override:** "Start ride now" and "Stop" in the app and in the
  tracking notification.
- **Battery:** no GPS is used unless a ride is detected or started manually.
  Activity Recognition alone is low-power.
- **Permission loss:** if any needed permission is revoked, switch to
  estimate mode, change the Home status line, and show one notification
  explaining how to fix it.
- **Reboot:** re-register for activity transitions after the phone restarts
  and after app updates.

## 8. Data, import and export

**Stored on the device** (a local database), for each vehicle: fill-ups,
costs, categories, reminders, repeat rules, tracked rides, and settings.

**Fuelio CSV import**
- The exact layout is confirmed from the owner's own export before the
  importer is written. Fuelio's CSV is known to be split into sections
  (vehicle, fill-up log, cost categories, costs…). The parser must follow
  the real file, not assumptions.
- Map vehicles, fill-ups (full/partial and missed flags included), cost
  categories and costs. Before anything is saved, show a summary ("2,341
  km, 58 fill-ups, 23 costs, from Mar 2024 to Dec 2026"). Importing the same
  file again must not create duplicates (match on vehicle + date + odometer +
  amount).
- Anything that can't be mapped is listed in the summary, never dropped
  silently.
- Confirmed from the owner's real export (Pulsar N160, 48 fill-ups, 12 costs,
  9 categories, Aug 2024 – Dec 2026):
  - A cost odometer of `0` means "no odometer".
  - The `## Category` section (Fuelio's Private/Work trip tags) is ignored
    without a warning. So is the placeholder `RemindDate` 2011-01-01.
  - Cost titles (`CostTitle`) are kept as the cost's title.
  - Some costs are catch-up entries for the bike's first 2,500 km, before
    logging started. So the import preview asks for the **odometer when you
    got the bike** (pre-filled 0) and uses it as the starting odometer for
    cost per km.
  - The preview offers to set the oil change reminder from the latest cost
    whose title contains "oil change" and that has an odometer (here, 16,700
    km on 17 Oct 2026).

**Export and backup**
- Export to CSV: one file for each type (fill-ups, costs) in a simple
  documented format.
- Full backup: one file holding everything. It is saved through Android's
  "save to…" dialog, so the owner can choose Google Drive, Downloads, etc.
  Restore replaces all data after a confirmation.

## 9. Testing and delivery

- Unit tests for every rule in §6 and for the Fuelio parser (using a real
  export as a test file, with personal details removed if the owner asks).
- Run the instrumented and UI tests that are practical on the CI emulator.
  Tracking is tested manually on the Pixel 7 on real rides.
- GitHub Actions builds a **release APK signed with a stable key** stored as
  a repository secret, so each new version installs over the old one without
  losing data. Each build is downloadable from the Actions run (and from
  Releases when tagged).

## 10. Left to the builder

The code structure, libraries for charts and the database, navigation setup,
the exact Material 3 theming that matches §5, the icons, and the wording of
in-app copy that this document doesn't give.

## 11. Open items for the owner (not blocking the plan)
- The Fuelio CSV export, needed before the import step is built.
- A GitHub account for the repository and builds.
- The real oil-change interval (entered on first run; any default is only a
  suggestion).

## 12. Decisions from the review
- At every fill-up the owner reads the real odometer. Fill-ups never store
  an estimate (§5.2, §6.4).
- Every detected ride counts for the tracked vehicle unless the owner taps
  "Not on bike" on the notification after the ride (§7).
