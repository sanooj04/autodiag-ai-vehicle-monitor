# AutoDiag 0.9.8-alpha

Version code 9. Integrated the report helpers and tests from origin/autodiag-report-quality-v098 (e278728) into the local 0.9.7 working tree. The branch was fetched without checkout or merge. Room tables and migrations were left intact.

## Behavior and limits

- ELM transport returns only after a prompt. The engine serializes requests and classifies terminal results. A session includes its triggering poll and subsequent commands. Adapter setup and polls before the triggering cycle are outside session statistics. CSV keeps the original columns and adds request records and ECU support metadata. Older recordings have no inferred denominator.
- CAN header discovery retains advertised PID sets by responder when available. Standard 7E8–7EF and 18DAF1xx response addresses are accepted. The dashboard takes the first validated responder in header order. Raw replies retain the other frames. Unidentified or unsupported formats limit attribution. The report makes no global clearance claim.
- Mode 06 words, including FFFF, remain raw pending a verified scaling and signedness table. No generic cylinder assignment or pass/fail. Mode 04 still requires explicit user confirmation and checks in the vehicle.
- Trip calculations use monotonic sample times. Integration allows up to five seconds between endpoints. Covered distance excludes gaps. Time-weighted speed uses only covered time. The full-duration quotient uses only observed distance. Operating conditions require endpoint agreement with supporting samples within 2.5 seconds. The 70 °C warm-up proxy is descriptive only.
- Mileage requires at least 0.10 km and 80% shared duration. These are application display choices. The report prefers direct 015E and otherwise uses separately identified, closed-loop MAF estimates for petrol with assumed 14.7 air/fuel ratio and 745 g/L density. It does not combine sources across a gap. Older unverified MAF estimates are excluded from trip economy.
- The report runs locally. Share report opens a user-controlled preview with an optional CSV. No automatic upload. The UI retains the Signature cluster, favorites, scans, history, maintenance and alerts.
- Updated Compose BOM to 2025.05.00 to run the Kotlin 2.1-compatible lint detector. Removed the unused legacy fine-location permission. No lint checks disabled.
- PID mapping reference used for the drive-cycle snapshot was the [OBD-II PID table](https://en.wikipedia.org/wiki/OBD-II_PIDs#Service_01_PID_41_-_Monitor_status_this_drive_cycle).

## Hardware checks outstanding

Verify the signed debug build on the target handset and ELM327 Wi-Fi adapter. Compare support pages, fault codes, ECU addresses, prompt timeout behavior and Mode 06 data with an independent scanner if available. Check old session exports, stationary and moving coverage, and disconnect recovery. No physical acquisition or performance improvement has been verified. No ECU commands were sent to a vehicle during development.

## Files updated for this integration

- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/CsvSessionAnalyzer.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/HealthEvidence.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/QualityReport.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/RecordingReport.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/SessionPerformanceCalculator.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/TelemetrySummaryCalculator.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/analysis/TripAccumulator.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/data/Daos.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/diagnostics/ReportQuality.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/DiagnosticParser.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/Elm327Engine.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/ObdResponseParser.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/RecordingDiagnostics.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/RecordingPlan.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/RequestAudit.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/SensorDecoder.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/transport/BluetoothClassicTransport.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/obd/transport/WifiTcpTransport.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/service/ObdForegroundService.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/service/SessionAudit.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/InstrumentCluster.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/LiveTelemetryScreen.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/RecordingScreen.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/TripEconomyHistory.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/TripHistoryScreen.kt`
- `app/src/main/java/com/autodiagi/vehiclemonitor/ui/screens/VehicleHealthScreen.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/ClusterTest.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/CsvSessionAnalyzerTest.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/ObdParsingTest.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/RecordingDiagnosticsTest.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/SessionPerformanceCalculatorTest.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/diagnostics/ProductionQualityTest.kt`
- `app/src/test/java/com/autodiagi/vehiclemonitor/diagnostics/ReportQualityTest.kt`

## Verification

- Command run on Windows with the local SDK and JDK was `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug --continue --max-workers=2`.
- Final run succeeded. JUnit XML reports 70 tests, no failures, errors or skips. Lint reported 0 errors and 27 warnings (15 dependency updates, 11 unused resources and 1 discouraged API). See `app/build/reports/lint-results-debug.html` and `build-v098.log`.
- APK at project root `AutoDiagAI-0.9.8-alpha-debug.apk` (22,203,166 bytes), copied from `app/build/outputs/apk/debug/app-debug.apk`. Package `com.autodiagi.vehiclemonitor`, version code 9 verified by aapt. Both APKs passed apksigner verification with the same signer as 0.9.7.
- APK SHA-256 `B8F69B4EDB6758FD790BDF25823FB2F7AB26C2A766C35687EF055710A12C0D8F`.