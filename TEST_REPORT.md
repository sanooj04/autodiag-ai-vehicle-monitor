# AutoDiag AI 0.9.23-rc1 verification

Package `com.autodiagi.vehiclemonitor`, code 25, API 26–36 (minimum and target), Room schema 6 unchanged. Built from the local v0.9.22 work plus warning and sensor-selection fixes on top of be6a0cd.

- 108 unit tests passed. Six cover session assignment and sensor-history selection.
- Release lint completed with 21 warnings and no errors. Gradle also warns that AGP 8.7.2 predates tested support for compile SDK 36.
- Eight isolated Android tests passed on a fresh API 37 emulator. Earlier runs on the existing emulator failed during startup, including application bind timeouts. The launcher and Bluetooth service also had failures. The exact cause remains unconfirmed.
- The signed, minified release APK cold-launched on the fresh emulator. The UI hierarchy showed Home, Garage setup and the disconnected gauges. The full instrumentation suite used the isolated debug application.
- Android bundletool validated the final AAB and its manifest. The JDK signed the Gradle intermediary with the same candidate key to put the manifest first. All 234 payload files matched the Gradle bundle. After compression, jarsigner verified the signature with a self-signed, untimestamped certificate. The APK signature matched the same certificate.
- The candidate certificate SHA-256 is `4FF48E17A1712552CE06110CA15A150D6197C342C6CC8D4C24256FD631E193B4`. Check against Play before uploading. The release is local only. No Play billing verification, physical vehicle testing or Play delivery testing was performed.

---

# AutoDiag AI v0.9.1-alpha — Verification Report

## Build environment

- Android Gradle Plugin 8.13.2, Gradle 8.14.8, JDK 21, compile/target SDK 36, minimum SDK 26.
- Application ID: `com.autodiagi.vehiclemonitor`; version code 2, version name `0.9.1-alpha`.
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (16,600,562 bytes).

## Automated checks

| Check | Result |
|---|---|
| `gradlew.bat testDebugUnitTest` | Passed: 25 tests, 0 failures, 0 skipped |
| `gradlew.bat lintDebug` | Passed: 29 warnings, no errors |
| `gradlew.bat assembleDebug` | Passed |

Focused unit coverage includes PID parsing and decoding, supported-PID bitmaps, DTC parsing, trip/fuel calculations, maintenance due rules, telemetry summaries, VIN parsing, and ELM327 connection/clear gating. Lint warnings include dependency-update and API/deprecation notices; they are not represented as a clean lint report.

## AD-001–AD-016 traceability

Status describes the current implementation, not completion of every acceptance gate. Hardware and device acceptance remain pending.

| Defect | Status and evidence |
|---|---|
| AD-001 — Simulated production data | **Implemented in code.** Production demo transport was removed; its fixture is test-only. Fresh-install and upgrade behavior still needs device/database validation. |
| AD-002 — OBD connectivity | **Partial.** Wi-Fi/TCP transport and adapter/ECU response checks gate live state. Physical adapter, wrong-network, and reconnect scenarios were not tested. |
| AD-003 — Odometer integrity | **Partial.** Supported ECU odometer decoding and separately labelled manual profile odometer exist. Cross-module integrity comparison is unavailable. |
| AD-004 — Diagnostic authenticity | **Partial.** Stored/pending/permanent scan parsing distinguishes failures from valid empty results. Comprehensive freeze-frame and module coverage remain incomplete. |
| AD-005 — Fuel rate and economy | **Implemented in code.** Supported rate/MAF calculations and interval integration are covered by unit tests. Vehicle calibration and full-tank comparison remain pending. |
| AD-006 — Tank level and range | **Partial.** Supported fuel-level decoding and explicit capacity inputs are available; sustained vehicle history and range accuracy have not been validated. |
| AD-007 — Fault clearing | **Guarded in code.** Mode 04 requires explicit confirmation, verified connection, fresh safe-state readings, and follow-up scans. No vehicle-side clearing test was performed. |
| AD-008 — Health assessment | **Partial.** Local baseline/observation logic uses recorded data. Minimum history, clinical-quality thresholds, and on-device report acceptance remain unverified. |
| AD-009 — Gemini intelligence | **Unavailable.** Gemini/Firebase is not configured; UI must report this honestly and local recording remains independent. |
| AD-010 — Session reports | **Partial.** Reports summarize actual recorded samples and export CSV. Time-series charts and JSON/PDF exports are not implemented. |
| AD-011 — Trip and idle recording | **Partial.** Foreground recording is based on verified engine telemetry and preserves measured coverage. Screen-lock, process-death, restart, and vehicle-cycle scenarios were not hardware-tested. |
| AD-012 — Service management | **Implemented in code.** Vehicle-specific schedule/history CRUD and due calculations have focused unit coverage. Engine-hour monitoring and restart persistence need device validation. |
| AD-013 — Vehicle registration | **Partial.** Garage profiles, manual inputs, and VIN parsing are present. Multi-vehicle automatic matching and first-connection workflow need device validation. |
| AD-014 — Expanded PIDs and recorder | **Partial.** Supported-PID discovery and telemetry recording are present; complete PID coverage, rescan behavior, and adapter-specific support need hardware validation. |
| AD-015 — Alerts and reminders | **Partial.** Local rules and service due states exist. Notification permission prompting, full acknowledge/resolve UX, and alert behavior need device validation. |
| AD-016 — Responsiveness | **Unverified.** No profiler run or device timing measurements were available; no latency target is claimed. |

## Not performed

- No physical vehicle, ELM327 adapter, Android-device, migration-upgrade, or background-lifecycle test was performed.
- No release APK was signed or published. The generated APK is a debug build.

See [HARDWARE_TEST_GUIDE.md](HARDWARE_TEST_GUIDE.md) for the pending physical test plan.
