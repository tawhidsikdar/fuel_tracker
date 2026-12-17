# Manual tests (Pixel 7)

> **Run these after Task 17.** Task 17 adds the Settings entry on Home. Until then, the Distance tracking and
> Rides screens cannot be reached from the app, so these tests cannot be run.

These checks cover what unit tests cannot: real Activity Recognition, real GPS and the real notification
shade. Run them on the owner's Pixel 7 with a debug or release build installed.

## Before you start

1. Install the app and finish onboarding with the bike as the vehicle.
2. On the ride-tracking step, tap **Allow tracking** and grant everything: location **"While using the app"**,
   then **"Allow all the time"**, then **Physical activity**, then **Notifications**.
3. Open **Home › Settings › Distance tracking**. Check that:
   - "Track rides automatically" is on;
   - all four permission rows say **Allowed**;
   - the bike is the selected tracked vehicle.
4. Open **Rides (last 30 days)** and note the rides already listed.
5. Phone settings › Battery › keep the default (Adaptive) battery setting. Do not exempt the app; the test should
   reflect normal use.

## How rides are compared with the trip meter

The app can split one trip into several rides, for example when the detector briefly reports the end of a ride.
For every 5 % comparison below, **add up all rides recorded between resetting the trip meter and reading it**
(only rides whose switch is on). Call that sum D. A trip split into rides is fine, as long as D is within 5 %.

## Test 1: a 2 km ride, with a short stop, is detected and measured within 5 %

1. Park the bike. Reset the bike's trip meter to 0. Put the phone in a pocket or the tank bag, screen off.
   Do **not** open the app.
2. Ride a route of at least 2 km (2–5 km is ideal) at normal speeds. About halfway, **stop for 2–3 minutes**
   (engine off or idling, phone still in the pocket or tank bag), and note the time you stopped and restarted.
   Then ride on to the end.
3. Within the first 1–2 minutes of riding, the phone should show the ongoing notification
   **"Tracking ride distance"**, with a **Stop** action. (Check it at the first safe stop or afterwards in the
   notification history; do not handle the phone while riding.)
4. At the end, park and switch off. Read the trip meter (call it T km). Wait. The ride ends by itself when the
   detector reports you left the vehicle. If the detector still thinks you are riding, an automatic ride waits
   up to **10 minutes** without movement before it ends (so a traffic jam does not split it); a manual ride, or
   an automatic one the detector has already ended, ends 5 minutes after the bike stops moving. Allow up to
   10 minutes.
5. When the tracking notification is gone, open **Rides (last 30 days)**.

**Pass if all of these hold:**
- The sum D of the rides recorded during the trip (see above) satisfies |D − T| ≤ 0.05 × T. For example, for a
  2.0 km trip-meter reading, D must be between 1.9 and 2.1 km.
- **Parked phase:** the 2–3 minute stop added no distance of its own. Either the ride continued through it, or it
  was split there and both parts are listed. In both cases D stays within 5 %. If D is high, check whether the
  ride's time range covers the stop and note it.
- A new ride appears with today's date, a start and end time matching the ride (the end may be up to 10 minutes
  after you parked, see step 4), marked **auto**, and its switch is **on** (counted).
- The tracking notification appeared during the ride and disappeared after it.

Record T, D and the difference in % here: ______

## Test 1b: a traffic jam does not end the ride

1. Reset the trip meter and set off as in Test 1. After at least 1 km, sit still for **7–10 minutes** with the
   engine running (a long queue, or wait at a safe spot as if in traffic). Note the times.
2. Ride on for at least 1 km more, then park and wait for the ride to end, as in Test 1.

**Pass if all of these hold:**
- If the standstill was **under 10 minutes**, the ride must **continue** through it: one ride covers both legs,
  and no ride ends during the wait (check that the "Tracking ride distance" notification stays up). An
  automatic ride only ends after 10 minutes without movement while the phone still detects riding.
- If the standstill reached 10 minutes, the ride may end during the wait; it must then resume as a new automatic
  ride when you set off again, so the rides recorded during the trip still cover both legs.
- The sum D of those rides is within 5 % of the trip meter T.
- No distance is added while standing still: a ride whose time range covers the wait is no longer than the
  distance actually ridden.

## Test 2: the confirmation appears, and "Not on bike" removes the ride

1. Right after Test 1 ends (or after any automatic ride), look at the notification shade.
2. There must be one notification reading **"Rode N km. Was this on <bike name>?"**, where N is the ride's km
   rounded, with a **Not on bike** action.
3. Note Home's "since refuel" distance (call it A). Tap **Not on bike**.

**Pass if all of these hold:**
- The confirmation notification disappears at once, and the app does not open.
- In **Rides (last 30 days)** the ride is still listed, but its switch is now **off** ("not on bike").
- Home's "since refuel" distance is now A − D (within 1 km, the display rounds).
- If that ride had set off the "You've ridden 500 km since refuelling" notification and the distance is now
  below 500 km, that notification is gone too.
- Switching the ride back on in the Rides list restores the distance on Home.
- A **manual** ride (Distance tracking › Start ride now, ride, then Stop) is saved as **manual** and produces
  **no** confirmation notification.

## Test 3: no tracking while walking

1. With tracking on, the app closed and the screen off, walk outdoors for at least 10 minutes (about 1 km),
   including a few short stops.
2. Check the notification shade during and after the walk.

**Pass if all of these hold:**
- The **"Tracking ride distance"** notification never appears.
- No new ride appears in **Rides (last 30 days)**.
- Phone settings › Location › Recent access does not show Fuel Tracker using location during the walk.

## Test 4: a ride is still detected after a reboot

1. With tracking on, restart the phone. After it boots, unlock it, but do **not** open Fuel Tracker.
2. Wait 2 minutes, then ride at least 1 km as in Test 1.

**Pass if all of these hold:**
- The **"Tracking ride distance"** notification appears during the ride without the app having been opened.
- A new **auto** ride of the right length (within 5 % of the trip meter) appears in **Rides (last 30 days)**,
  and the confirmation notification is shown.

## Optional: permission loss

1. Phone settings › Apps › Fuel Tracker › Permissions › Location › change to **"Allow only while using the app"**.
2. Open Fuel Tracker.

**Pass if:** one notification **"Ride tracking paused"** appears (only once, even after reopening the app), the
Home status line shows estimate mode, and Distance tracking shows "Background location: Not allowed" with a **Fix**
button that opens the app's system settings. Granting "Allow all the time" again and returning to the screen
resumes tracking.
