# AutoDiag AI

**Know your car. Before it breaks.**

AutoDiag AI is a local-first Android app for reading supported OBD-II data, recording ECU-backed sessions, reviewing diagnostic trouble codes, and managing vehicle-specific service intervals. This checkout targets **v0.9.2-alpha**; it is not a validated production release.

## What is available

- Wi-Fi/TCP ELM327 connection with adapter initialization and ECU-response checks before live readings are shown.
- Supported PID decoding, live telemetry, and foreground session recording from verified engine data.
- Vehicle profiles, session summaries with measured coverage, and CSV export of recorded samples.
- Stored, pending, and permanent DTC scans, plus guarded Mode 04 controls.
- Vehicle-specific service schedules and service history.
- Local operation does not depend on AI configuration. Gemini vehicle intelligence is not configured in this build.

Values depend on ECU support and data quality. Unsupported, stale, unavailable, or unverified values are not substitutes for measurements. Bluetooth/BLE support, complete manufacturer-specific diagnostics, health scoring, alerts, and some recovery/performance criteria remain incomplete or unvalidated; see [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) and [TEST_REPORT.md](TEST_REPORT.md).

## Build and verification

Requires Android SDK 36 and JDK 21. On Windows, set `JAVA_HOME` to a JDK 21 installation and run:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
.\gradlew.bat assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. A debug APK is for development and hardware evaluation only; no release was signed or published.
