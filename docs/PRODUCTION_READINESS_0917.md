# AutoDiag AI 0.9.17-alpha implementation report

**Release decision — hold distribution.** Version code 19 follows 18. The application ID remains `com.autodiagi.vehiclemonitor`, minimum API 26 and target API 36. No release was published. The separate local branch `production-readiness-v0917` starts at `32bcc5eb1337f00ae72b1b2beb322a85202c97f4` on `autodiag-v092-integrated`. The other inspected upstream heads were main (e385f83), autodiag-latest-local (35d60fd), autodiag-report-quality-v098 (e278728) and autodiag-v092-stitch-telemetry (bf14368). Existing untracked captures were excluded from this change.

## Acceptance by work package

Each row describes the code delivered, the condition for acceptance and the evidence still needed. A passing unit test covers only the behavior it exercises.

| Package | Changes and acceptance criterion | Evidence and remaining limits |
|---|---|---|
| 1. UI and queries | Lifecycle-aware collection, remembered streams, vehicle-filtered saved sessions and navigation changes. Switching tabs and profiles must preserve the selected vehicle without duplicate destinations or stalls. | Six-tab emulator smoke test passed. Profile switching under load, long histories, residual broad queries and frame timing still need profiling. |
| 2. Transport | Shared command validation, bounded replies, serialized requests, adaptive pacing, Bluetooth connection timeout, Wi-Fi socket cleanup and one bounded reconnect attempt. A lost adapter must stop producing readings and reconnect only to the intended vehicle. | Validation and pacing unit tests passed. Test slow and malformed replies, radio loss, vehicle changes and ignition cycles on real adapters. No automatic DTC clearing added. |
| 3. Recording | Transactional session setup, storage checks, interruption handling and confirmed owner-scoped deletion. Saved evidence must follow its session, and active or other vehicles' logs must survive deletion requests. | Storage threshold unit test and emulator ownership, active-session and dependent record checks passed. Test process kills, low disk during writes, cached CSV cleanup and manual/automatic handover on device. Interrupted data cannot recover samples never written. |
| 4. Diagnostics | Readiness interpretation, supported frame-zero queries and common DTC explanations in Diagnostics. Responses must match the requested ECU, frame and PID. | Parser tests passed. Freeze frame covers 02, 04, 05, 0C, 0D and 11 where advertised. Additional frames, manufacturer-specific explanations and comprehensive Mode 06 decoding remain open. Validate multi-ECU responses physically. |
| 5. Health | Health compares stationary warm samples at 70–105 °C with prior sessions. Require at least six readings per comparable session, five earlier sessions and three recent deviations in the same direction before flagging persistent idle RPM change. | Synthetic independent-session regression passed. This is an idle comparison only. Validate confidence and thresholds across vehicles, climates and accessory loads. No safety verdict. |
| 6. Fuel | Garage fill records, partial fills between full tanks, cost and currency handling, optional OBD calibration calculation and a six-period trend. Never mix currencies or rewrite recorded readings. | Partial-fill and currency tests passed. Calibration is a calculator. Existing historical and idle analysis depends on available telemetry. Check measured pump receipts and idle periods without a direct fuel PID. |
| 7. Reports | Session PDF and JSON, retained CSV and offline analysis, identifier filtering and review before external Android sharing. Exported data must match the chosen session. | Emulator PDF header and JSON parsing plus unit privacy checks passed. Test long PDFs, non-Latin text, chooser recipients and raw attachment disclosure. Filtering cannot guarantee anonymity. No hosted AI or login added. |
| 8. Garage | Opt-in maintenance reminders, support summary review, storage settings and more descriptive dial actions. Only the selected vehicle should trigger applicable reminders. | Garage opened in the tab test. Scheduling, denied permissions, TalkBack, larger text, localization and the support destination require verification. No background engine-hour monitoring. |
| 9. Data | Room schema export and additive 5 → 6 migration. Existing 1 → 5 migrations retained. Manual password-protected archive restore must authenticate before writing and refuse nonempty databases. | API 37 migration preserved seeded vehicle, service and recording records with empty fill history. Archive round trip, wrong password and nonempty refusal passed. Older upgrade paths and large archives need testing. |
| 10. Pro | Google Play Billing 8.3.0, one-time non-consumable `autodiag_pro_annually`. Only the tank trend requires verified ownership. Keep diagnostics, warnings, owner records and exports accessible. | Entitlement unit tests passed. Checkout disabled without the Play public key. No Play-track verification. Test purchase, pending, cancellation, acknowledgement retry, refund and restore. Verification is client-side and offline restart may temporarily lose Pro access. |
| 11. Verification | GitHub Actions builds and tests without publishing. Require passing checks on a clean runner and device regression coverage. | Local results below. Hosted workflow has not run. Notification, Play, hardware and stress scenarios remain outside automated coverage. |
| 12. Distribution | Conditional upload signing, release guide, listing copy, icon, feature art and offline captures. Require a verified upload certificate, minified install test, reviewed disclosures and explicit approval. | Signing credentials absent. Review AGP 8.7.2 compatibility warning for SDK 36. Home and Live are draft captures. Exclude the unconfigured Garage and empty Trips captures. Confirm contact, policy URL, store declarations and locales. |

## Data and release procedures

Room schema snapshots are under `app/schemas/com.autodiagi.vehiclemonitor.data.AppDatabase/`. Version 6 adds `fill_ups`. Back up before a field upgrade. Do not install an older build over schema 6. The manual archive covers 14 Room tables and excludes preferences. Restore only to an empty database. Keep the password separately. Limits are 16 MiB compressed and 256 MiB expanded. Backup encryption does not encrypt the live app-private Room file. Automatic cloud and transfer backups are disabled by app policy.

Follow the [release guide](../PLAY_STORE_RELEASE_GUIDE.md) for signing environment variables, Play configuration and verification. Review [privacy](../PRIVACY_POLICY.md), [Data safety](../DATA_SAFETY_GUIDE.md), [listing](../STORE_LISTING.md) and [draft artwork](store-0917/). Keep [physical compatibility testing](GLOBAL_COMPATIBILITY.md) separate. Check Bluetooth and Wi-Fi, cold and warm idle, moving and stopped fuel units, unsupported sensors, disconnection, profile changes and trip totals against independent reference logs. Record vehicle, adapter, protocol and firmware for each result. No global compatibility claim is supported by emulator tests.

## Verification

The isolated debug package used the suffix `.verification` to protect the existing emulator installation. AndroidJUnitRunner on emulator-5554, API 37, passed all four tests in 35.453 seconds on the final source (NavigationTest and three StorageTest cases). An earlier navigation failure was corrected by updating AndroidX Test and matching the selectable tab.

Gradle testDebugUnitTest passed 96 tests with zero errors, failures or skips. assembleDebug produced the normal package. apksigner verified the debug certificate.

- APK — AutoDiagAI-0.9.17-alpha-Readiness-debug.apk
- SHA-256 — 66766903CF084474A20A21C05BB3519967199B55101F83045AD973A2130AC050

The combined Gradle invocation of testDebugUnitTest, assembleDebug, lintDebug and bundleRelease finished successfully in 12m 43s. Debug lint found zero errors and 28 warnings (15 dependency updates, 11 unused resources, one orientation restriction and one usable-space check that excludes reclaimable cache). See `app/build/reports/lint-results-debug.html`. The tracked diff passed `git diff --check`.

- Minified release bundle — `app/build/outputs/bundle/release/app-release.aab`
- SHA-256 — EC656747C55EBC35DE512DF3F5B2B3F4672659A92806E16D4A5AA7F42A4F8A05
- The archive contains BundleConfig.pb, the Android base manifest and classes.dex. jarsigner confirmed the bundle is unsigned. The Gradle signReleaseBundle task name alone does not demonstrate signing.
- Use the versioned root APK above for the normal package. The isolated test build reuses Gradle's default debug output directory.

## Changed files

~~~~text
.github/workflows/android-verification.yml
.gitignore
app/build.gradle.kts
app/schemas/com.autodiagi.vehiclemonitor.data.AppDatabase/5.json
app/schemas/com.autodiagi.vehiclemonitor.data.AppDatabase/6.json
app/src/androidTest/java/com/autodiagi/vehiclemonitor/NavigationTest.kt
app/src/androidTest/java/com/autodiagi/vehiclemonitor/StorageTest.kt
app/src/main/AndroidManifest.xml
app/src/main/java/com/autodiagi/vehiclemonitor/analysis/IdleComparison.kt
app/src/main/java/com/autodiagi/vehiclemonitor/AutoDiagApp.kt
app/src/main/java/com/autodiagi/vehiclemonitor/billing/ProStore.kt
app/src/main/java/com/autodiagi/vehiclemonitor/data/AppDatabase.kt
app/src/main/java/com/autodiagi/vehiclemonitor/data/Daos.kt
app/src/main/java/com/autodiagi/vehiclemonitor/data/Fuel.kt
app/src/main/java/com/autodiagi/vehiclemonitor/data/LocalArchive.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/DiagnosticParser.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/Elm327Engine.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/RequestAudit.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/ScanEvidence.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/transport/BluetoothClassicTransport.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/transport/ObdTransport.kt
app/src/main/java/com/autodiagi/vehiclemonitor/obd/transport/WifiTcpTransport.kt
app/src/main/java/com/autodiagi/vehiclemonitor/service/MaintenanceWorker.kt
app/src/main/java/com/autodiagi/vehiclemonitor/service/ObdForegroundService.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/MainActivity.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/DataControls.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/DiagnosticsScreen.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/FuelLedger.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/InstrumentCluster.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/LiveTelemetryScreen.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/MainDashboardScreen.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/RecordingScreen.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/ReportFiles.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/TripHistoryScreen.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/VehicleHealthScreen.kt
app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/VehicleSettingsScreen.kt
app/src/main/res/xml/backup_rules.xml
app/src/main/res/xml/data_extraction_rules.xml
app/src/test/java/com/autodiagi/vehiclemonitor/ProductionReadinessTest.kt
DATA_SAFETY_GUIDE.md
docs/PRODUCTION_READINESS_0917.md
docs/store-0917/feature.png
docs/store-0917/Garage.png
docs/store-0917/Health.png
docs/store-0917/Home.png
docs/store-0917/icon.png
docs/store-0917/Live.png
docs/store-0917/Trips.png
PLAY_STORE_RELEASE_GUIDE.md
PRIVACY_POLICY.md
README.md
STORE_LISTING.md
~~~~
