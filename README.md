# Fuel Tracker

A native Android app that logs a vehicle's fill-ups and costs, imports Fuelio
history, and shows mileage, spending and reminders. All data stays on the device.

## Modules

- `:core` - pure Kotlin/JVM: calculations, Fuelio CSV parser, export and backup.
- `:app` - Android app (Compose, Room, WorkManager).

## Build

```
scripts/install-android-sdk.sh        # one-off: installs the SDK, writes local.properties
./gradlew :core:test :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Back up in Settings › Data before moving from the debug APK to a release build: back up,
uninstall, install release, restore. (The two builds are signed with different keys, so the
release cannot install over the debug app.)

Design and plan live in `docs/superpowers/`.

## Releases

Pushing a tag that starts with `v` runs `.github/workflows/release.yml`, which tests,
builds a signed, R8-minified APK and attaches `fuel-tracker-<tag>.apk` to a GitHub Release.

One-off setup (the owner does this):

1. Create the keystore (never commit it):
   ```
   keytool -genkeypair -v -keystore fuel-tracker.keystore -alias fueltracker \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
2. **Back the keystore up offline** (and its passwords). If it is lost, future updates
   cannot install over the existing app and users would have to uninstall first.
3. Add four repository secrets (Settings, Secrets and variables, Actions):
   `KEYSTORE_BASE64` (`base64 -w0 fuel-tracker.keystore`), `KEYSTORE_PASSWORD`,
   `KEY_ALIAS` (`fueltracker`) and `KEY_PASSWORD`.
4. Release: `git tag v0.1.0 && git push origin v0.1.0`.

The workflow decodes `KEYSTORE_BASE64` to `$RUNNER_TEMP/release.keystore`, failing early if it
is not valid base64, and passes `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
`KEY_PASSWORD` to Gradle. `versionName` is the tag without its `v` (`VERSION_NAME`);
`versionCode` is the workflow run number (`VERSION_CODE`), which always increases, so each
release can install over the previous one. Both default to `0.1.0` / `1` locally.

Local release build: set `KEYSTORE_PATH` (path to a local keystore) plus the three other
variables. If they are absent the release is unsigned; if `KEYSTORE_PATH` is set but the file
is missing the build fails.
