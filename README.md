# AutoDiag AI

**Know your car. Before it breaks.**

AutoDiag AI is a local-first Android app for reading supported OBD-II data, recording ECU-backed sessions, reviewing diagnostic trouble codes, and managing vehicle-specific service intervals. This checkout targets **v0.9.23-rc1** (25). Saved warnings open inside Health, and drive-cycle charts use the selected monitor name and PID. See the [release guide](PLAY_STORE_RELEASE_GUIDE.md). The recorder shows partial economy separately from qualifying mileage records and explains unavailable acceleration times. See the [Session 5 stability review](docs/SESSION5_STABILITY.md). Trip details offer an in-app report, a PDF and an external AI sharing preview. Advanced options expose raw CSV. Encrypted backups remain in Garage. See the [previous implementation report](docs/PRODUCTION_READINESS_0917.md) for acceptance gates.

## What is available

- Wi-Fi/TCP ELM327 connection with adapter initialization and ECU-response checks before live readings are shown.
- Supported PID decoding, live telemetry, and foreground session recording from verified engine data.
- Vehicle profiles, session summaries with measured coverage, and CSV export of recorded samples.
- Stored, pending, and permanent DTC scans, plus guarded Mode 04 controls.
- Vehicle-specific service schedules and service history.
- On-device reports with a preview and optional sharing through the Android chooser. No AI API key or login is required.

Values depend on ECU support and data quality. Unsupported, stale, unavailable, or unverified values are not substitutes for measurements. Bluetooth/BLE support, complete manufacturer-specific diagnostics, health scoring, alerts, and some recovery/performance criteria remain incomplete or unvalidated; see [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) and [TEST_REPORT.md](TEST_REPORT.md).

## Build and verification

Requires Android SDK 36 and JDK 21. On Windows, set `JAVA_HOME` to a JDK 21 installation and run:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
.\gradlew.bat assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. A debug APK is for development and hardware evaluation only. Use the release bundle for Play verification.
