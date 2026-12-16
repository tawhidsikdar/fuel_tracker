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

Design and plan live in `docs/superpowers/`.
