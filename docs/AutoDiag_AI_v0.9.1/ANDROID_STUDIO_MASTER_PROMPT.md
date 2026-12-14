# AutoDiag AI v0.9.1 Alpha — Android Studio correction specification

**Basis:** Owner's real Wi-Fi ELM327 testing of v0.9 Alpha, 14 December 2026. 16 defects: 7 critical, 9 high. Existing native Kotlin / Jetpack Compose / Room / foreground service architecture is reported, not independently inspected. Screenshots are evidence of UI behaviour, not proof of ECU authenticity. Corrected UI images are schematic design references, not compiled screens; example values must never be hardcoded.

## Execution contract for Gemini in Android Studio

Act as senior Android, OBD-II and vehicle condition-monitoring engineer. Open the existing project; inspect walkthrough, actual source, Gradle configuration and database before modifying. Create a Git checkpoint. Preserve application ID, existing premium navy/cyan UI and Home / Diagnostics / Live / Trips / Garage navigation. Maintain target/compile SDK 36 unless a verified compatibility requirement warrants change. Do not create a new project. Implement all 16 requirements below and map each to tests and actual changed files. Do not stop at a plan or documentation. Do not delete real data or overwrite user settings. If legacy demo provenance is ambiguous, quarantine records and request user confirmation before deletion; do not use them for analytics. Keep test mock ECU in test sources only. No community, peer comparisons, ads or compulsory registration.

## Architecture and implementation sequence

1. Audit UI hardcoding, connection state, service lifecycle, Room data provenance, parser and polling. Fix AD-001–004, AD-007, AD-013 first. One foreground service owns transport and serialized command queue; UI observes immutable StateFlow. Never transmit arbitrary commands. Mode 04 is the sole explicitly authorized exception to read-only vehicle requests, as specified below.
2. Implement supported PID registry, telemetry quality, fuel estimation, trip state and persistent recording (AD-005/006/011/014). Use monotonic elapsed time for integration, UTC for records; guard gaps, stale samples and cross-vehicle mixing. Store raw responses where justified, decoded values, units, per-PID timestamps, quality, source, ECU and vehicle/session IDs. Database schema migrations, transactional writes, indexes, bounded retention and per-vehicle separation required.
3. Implement local reports, baseline, maintenance and notifications (AD-008/010/012/015). All aggregate results computed from actual recorded data. Distinguish unknown, unavailable, unsupported, stale, failed, and valid zero. Critical safety alerts are local, not AI-generated.
4. Integrate optional Google Gemini (AD-009) after local functionality is reliable. Configure Firebase project/App Check with user-provided configuration if needed; no secret in APK. Do not block builds or offline use when AI is not configured.
5. Profile and optimize (AD-016) throughout; execute builds/tests; generate Alpha APK. Keep release signing and Play publication separate until physical validation.

## Defect-by-defect implementation requirements

### AD-001 — Remove simulated production data (Critical)

**Observed:** Before connection: 2150 RPM, 64 km/h, 13.2 km/L, 62% fuel, 14.2 V, fixed 10 Hz and 14 PIDs. These are reported as demo readings.

**Implement:** Audit all Compose previews, repositories, ViewModels, default constructors, seed migrations and strings. Remove demo transport from production navigation and dependency injection; test fixtures remain test-only. Use nullable measurements with source, timestamp, validity and vehicle ID. Clear live state on disconnect; historical readings must be labelled with timestamp. Remove seeded trips, vehicles, alerts, graphs, service entries and scores using provenance-aware migration; never delete real or ambiguous records silently.

**Acceptance:** Fresh install: empty garage/history, zero recorded distance and trips, unknown odometer, no live values or alerts. No demo fallback on failed connection. Upgrade preserves real records.

![Proposed UI](ui/AD-001.png)

![Original evidence 21570](evidence/21570.png)

### AD-002 — Authenticate OBD connectivity (Critical)

**Observed:** Normal router NEYSA_5G shown as OBD-II Live; UDP selected, listed adapter unverified.

**Implement:** Separate network, transport, adapter, ECU and monitoring states. Default configurable TCP 192.168.0.10:35000. Use network-specific sockets when required. Validate ATI or supported adapter handshake, initialization, then matching valid 41 00 and fresh telemetry before Live. UDP only for documented adapters with valid replies; never treat socket creation or SSID as proof. Discovery lists verified endpoints only; saved presets labelled separately. Serialize commands, bound timeouts, cancel/reconnect with backoff, clear stale state on loss.

**Acceptance:** Normal router with no adapter, wrong IP/port, UDP timeout and adapter-only replies never show Live. Real ECU response enables Live; network switch removes Live and pauses invalid calculations.

![Proposed UI](ui/AD-002.png)

![Original evidence 21573](evidence/21573.png)

### AD-003 — Odometer and integrity (Critical)

**Observed:** Cluster 250000, ECM 250012, ABS 249994 km and No Tampering shown; owner reports approximately 259000 km.

**Implement:** Discover 01A6 support via 01A0; validate 41 A6 and four-byte unsigned distance in 0.1 km units. Do not assume older Honda supports it. Only documented manufacturer-specific read requests may retrieve module mileage; no invented counters. Keep manual, ECU-reported, estimated odometer and monitored trip distance separate. Cross-module comparison requires identified sources, comparable units/semantics and sufficient data; matching values cannot prove no tampering.

**Acceptance:** Unsupported PID -> unavailable; manual entry labelled; one module -> integrity not verified. Valid responses decode correctly. No invented mileage, variance or rollback conclusion.

![Proposed UI](ui/AD-003.png)

![Original evidence 21576](evidence/21576.png)

### AD-004 — Diagnostic authenticity and classification (Critical)

**Observed:** P0055 and C1555 appear with inconsistent Active/History labels; 86% AI match and Mode 0A Shadow.

**Implement:** Separate manual lookup from scanned DTCs. Parse protocol-specific Mode 03/07/0A framing, lengths, count/padding and ECU identity; store raw evidence. Mode 0A = permanent, history = locally observed records. MIL/readiness from 0101; freeze frame Mode 02 where available. Do not infer chassis module coverage or generic descriptions for manufacturer-specific codes. Remove arbitrary confidence and seeded P0171 at 241800 km.

**Acceptance:** Timeout -> scan unsuccessful, not zero codes. Manual lookup never creates a fault. Empty valid reply -> zero for that category. Parser tests for CAN/non-CAN, multi ECU, padding and malformed data.

![Proposed UI](ui/AD-004.png)

![Original evidence 21587](evidence/21587.png)

### AD-005 — Fuel rate and economy (High)

**Observed:** At 977 RPM, 0 km/h, MAF 5.73 g/s, economy shows 0.0 km/L; other scanner reportedly ~2.5 L/h.

**Implement:** Prefer valid 015E fuel rate (0.05 L/h per count); otherwise MAF*3600/(AFR*density g/L) with documented assumptions and quality flags, calibrated MAP only if adequate inputs. Example 5.73*3600/(14.7*745)=1.88 L/h, not a measured value. Show L/h at standstill, km/L while moving with positive fuel rate; verified fuel cut-off separately. Do not blindly apply trims. Integrate speed and fuel over matched fresh intervals, include idle fuel, exclude excessive gaps; aggregate distance/fuel not mean instantaneous km/L.

**Acceptance:** Stationary valid fuel estimate displays L/h; moving economy correct; missing/stale data unavailable; zero fuel handling no infinity. Test interval integration, coverage and idle fuel. Compare against multiple full-tank records.

![Proposed UI](ui/AD-005.png)

![Original evidence 21578](evidence/21578.png)

### AD-006 — Fuel tank level and range (High)

**Observed:** 62% / 38.4 L persisted across screenshots; user estimates actual gauge around 30%.

**Implement:** Check 0120 bitmap, request 012F only if supported; decode 41 2F A as 100*A/255. 4D = 30.2%, 9E = 62.0% (test vectors only). No standard tank capacity PID. Store verified/manual capacity and provenance per vehicle; remaining L = percentage*capacity/100, label estimate. Range requires sufficient genuine fuel economy history; account for uncertainty and slosh. No default capacity or percentage.

**Acceptance:** NO DATA -> unavailable; valid 4D -> 30.2%; missing capacity -> litres unavailable; no history -> range unavailable. Do not force reading to match dashboard gauge.

![Proposed UI](ui/AD-006.png)

![Original evidence 21578](evidence/21578.png)

### AD-007 — Verified fault clearing (Critical)

**Observed:** User attempted Clear (04), but clearing did not occur. Existing UI may not be wired or codes may be false.

**Implement:** Keep normal monitoring read-only. Explicit user-authorized Mode 04 only for emissions diagnostics. Require verified connection, fresh zero speed/RPM, user confirms parked ignition ON engine OFF and manufacturer guidance. Preserve scan/freeze frame first, warn readiness reset and loss of diagnostic evidence. Use exclusive serialized queue, suspend polling, send once, validate actual 44 acknowledgement and rescan 03/07/0A + readiness; no automatic retry. Permanent codes cannot be directly cleared; report partial, rejected, timeout, recurrence or unknown separately. No coding/actuation or other write commands.

**Acceptance:** Disabled without verified safe state; cancellation sends nothing; positive acknowledgement plus rescan determines actual cleared codes. Permanent/returning codes remain. No success from button press alone.

![Proposed UI](ui/AD-007.png)

![Original evidence 21587](evidence/21587.png)

### AD-008 — Dynamic health assessment (Critical)

**Observed:** Before and after screenshots show fixed 92/100 and All Systems Optimal while RPM, voltage and temperature change. View Health Report reportedly nonresponsive.

**Implement:** Implement local statistical health engine linked to Room and observable UI. Group comparable warm-idle, warm-up, cruise and load conditions. Use robust median/MAD, persistence, reference approval/reset and quality gates; start with 5-10 qualifying trips as proposed minimum, require metric-specific coverage. Do not infer alternator health from voltage alone or factory tolerance from one snapshot. Unsupported systems excluded, coverage visible; score is reference stability not safety. Critical alerts independent. Detailed report opens and shows evidence.

**Acceptance:** Fresh install no score. First connection initial assessment; insufficient history learning. Actual data updates report; known deviations tested. Historical report labelled when disconnected.

![Proposed UI](ui/AD-008.png)

![Original evidence 21569](evidence/21569.png)

![Original evidence 21574](evidence/21574.png)

### AD-009 — Google Gemini vehicle intelligence (High)

**Observed:** Static AI Co-Pilot text, unsupported P0171 history and factory tolerance claims; user requests functional Google integration.

**Implement:** Rename AI Vehicle Intelligence; use Firebase AI Logic with Gemini and App Check or secure backend, verify current SDK/model setup against official docs. No private API key in APK. Explicit opt-in before sending minimized snapshots/statistics/DTCs; redact VIN and identifiers unless needed and separately consented. Local calculations and critical alarms deterministic. Validate structured response; separate facts, hypotheses, missing info and verification. Async loading/error/offline states, cancellation, rate limits, cache and timestamp. Bind OBD socket to scanner network, not entire app; internet path may be mobile data or deferred.

**Acceptance:** Real configured Gemini request with consent produces evidence-linked report; missing config shown honestly, no simulated success. Offline recording unaffected. No invented DTC or AI confidence.

![Proposed UI](ui/AD-009.png)

![Original evidence 21574](evidence/21574.png)

### AD-010 — Telemetry session reports (High)

**Observed:** 23 samples over 57 s = 0.40 saved samples/s if snapshots; 10 Hz unverified. Zero-sample sessions and sample commute names, 8.42 s benchmark.

**Implement:** Make session cards open detailed report: duration, count, per-PID rate, min/max/median/mean/SD, time-series with gaps and units, quality/coverage, operating condition, distance/fuel when valid, observations. Automatic local report on completion; optional Gemini interpretation, CSV/JSON/PDF export via SAF, rename/delete with confirmation. Separate manual diagnostic sessions from trip aggregates. Remove mock benchmarks and seeded sessions; zero-sample sessions failed, not successful.

**Acceptance:** Open 23-sample session and view actual graph/statistics; exports parse and match Room; no generated points. Zero-sample session cannot be reported as successful. Report accessible offline.

![Proposed UI](ui/AD-010.png)

![Original evidence 21580](evidence/21580.png)

### AD-011 — Automatic trip and idle recording (Critical)

**Observed:** Trips show Downtown to Tech Park and Evening Ring Road, fake eco scores and distances. User wants auto-record from engine start including stationary operation.

**Implement:** Foreground service owns single transport and trip state machine. User starts/enables monitoring per Android restrictions; reconnect where permitted. Fresh sustained RPM >0 starts engine session even speed zero; classify warm-up/idle/moving. Confirm RPM zero with debounce; link loss is unknown, retain gap and finalize interrupted after timeout, never invent shutdown. Persist active state, transactional samples and summaries, recover after process loss. Manual sessions reference data without duplicate distance/fuel. GPS optional off; date/time labels default. Remove acceleration benchmark from primary flow.

**Acceptance:** 10 min stationary session saved with 0 km and fuel if valid; moving trip, traffic stops, screen lock, network interruption, engine off, restart and app restart tested. No false trip without data; no guarantee after force-stop.

![Proposed UI](ui/AD-011.png)

![Original evidence 21581](evidence/21581.png)

### AD-012 — Editable service management (High)

**Observed:** Four nonresponsive seeded service cards with unverified remaining distance. User wants add/edit and comprehensive component list.

**Implement:** Implement Room maintenance schedules and immutable service events. Add/edit/delete/mark serviced, confirm destructive changes. Store last service date/km/monitored engine hours, interval, reminder, cost/currency, part/brand, notes; optional invoice. Due = last + interval, whichever configured time/distance/hours occurs first; unknown history -> not configured. Inspection items not remaining-life predictions. Searchable vehicle-filtered library: oil/filter, air/cabin/fuel filters, spark plugs/coils, PCV, battery/alternator/starter, steering fluid/hoses, radiator coolant/cap/hoses, thermostat/water pump, belts/tensioner/timing, ATF/CVT/manual/differential fluids, brake pads/discs/fluid, tyres/alignment, suspension, AC, wipers, exhaust, custom. Allow before/after comparison with matched conditions.

**Acceptance:** Add battery, coolant, steering fluid, belt and custom item; edit, mark serviced, restart and verify history. Due/overdue math tested. No schedule until actual history/interval configured.

![Proposed UI](ui/AD-012.png)

![Original evidence 21583](evidence/21583.png)

### AD-013 — Vehicle registration and recognition (High)

**Observed:** Two seeded cars, VINs, engine code, odometer and health percentages. User wants first-connection registration and repeat auto-identification.

**Implement:** Empty garage on fresh install; list actual previously connected/registered cars, distinguish selected vs connected. After validated ECU connection query supported Mode 09 VIN (0902), parse multi-frame and validate VIN; optional decoder with consent and coverage limitations. Prompt make/model/year/CC/km/fuel/transmission/tank capacity/optional engine code and VIN; manual data labelled. Match valid VIN to profile on reconnect; absent/ambiguous VIN requires explicit selection, never use adapter SSID/MAC/IP as vehicle identity. Store per-vehicle foreign keys and prevent cross-contamination. Edit/delete with confirmation and preserve records.

**Acceptance:** First connection prompts profile; second matching VIN selects correct vehicle; same scanner on second car prompts new profile; VIN unavailable manual selection. No demo cars or VINs.

![Proposed UI](ui/AD-013.png)

![Original evidence 21582](evidence/21582.png)

### AD-014 — Expanded PIDs and live recorder (High)

**Observed:** Only 14 displayed parameters; user wants additional supported sensors and recording/AI directly under Live Data.

**Implement:** Discover support bitmaps 0100,0120,0140,0160,0180,01A0,01C0 and further documented ranges only if continuation indicated. Registry per ECU: mode/PID, lengths, units, formula, priority, source/validity. Add 0103 fuel status, 010A fuel pressure, 0113/011D O2 location, 0114-1B narrowband, 0124-2B wideband ratio/voltage, 0134-3B ratio/current, 011F runtime, 0123 rail pressure, 012C/2D EGR, 012E EVAP, 0133 baro, 013C-3F catalyst, 0143/44 load/equivalence, 0145/46 throttle/ambient, 0149-4B pedal, 014C actuator command reading, 0121/0131 distance counters, 0151 fuel type, 015C oil temp, 015E fuel rate, 01A6 odometer. Mode 06 separate; proprietary Honda only documented. Adaptive sequential polling, timestamps, data age. Add Record, Stop & Save, Stop & Analyze, snapshot analysis, saved sessions directly below list.

**Acceptance:** Only supported valid responses displayed; unsupported never fabricated. Rescan updates count; manual recording local and offline; selected/all supported PIDs; optional Gemini and exports; no duplicated trip totals.

![Proposed UI](ui/AD-014.png)

![Original evidence 21578](evidence/21578.png)

### AD-015 — Real alarms and reminders (High)

**Observed:** User reports demo notifications; only genuine warnings, faults, pending services, high fuel use and abnormalities wanted.

**Implement:** Local deterministic alarm engine: verified DTC/MIL, vehicle-specific overheating criteria, persistent voltage/fuel trim/RPM deviations, fuel deterioration under comparable conditions, low fuel verified, configured service due/overdue. Proposed fuel threshold >15% over >=5 comparable trips only after quality gates; tune, not universal. Critical conditions use prompt valid evidence, not historical wait. Persistence/hysteresis, dedupe/cooldown, acknowledgement distinct from resolution, source-linked alarm history, real unread count. Android channels/permission; in-app alerts if OS blocked. No routine demo notifications or fabricated alarms; Gemini explains only.

**Acceptance:** Fresh install no alerts or dot. Valid triggered rule creates one alert; transient noise does not; resolve vs acknowledge tested; stale readings cannot trigger new alarms; service reminder works offline.

![Proposed UI](ui/AD-015.png)

### AD-016 — Navigation and responsiveness (High)

**Observed:** User reports delay when clicking options. No measured timing or profiler trace supplied.

**Implement:** Profile before optimizing. Move socket I/O, DB queries, exports, AI off main thread; CPU analytics Dispatchers.Default, blocking I/O Dispatchers.IO. Single service/queue, lifecycle-aware StateFlow, stable Compose keys/LazyColumn, cached ViewModels and navigation state, indexed Room and paging, batched writes, chart downsampling. UI update ~2-5 Hz independent of full acquisition. Immediate feedback, async cancellable operations, loading/error states. StrictMode, Logcat, System Trace, Macrobenchmark, release/profileable performance; avoid changing UI design unnecessarily.

**Acceptance:** Proposed p95 feedback <100 ms, warm tab switch <200 ms, lightweight page <300 ms, typical report <1 s; measure on actual device and report conditions, no ANR or recording interruption. No duplicate polling on navigation.

![Proposed UI](ui/AD-016.png)

## Regression and delivery gates

Run from the Windows project root (adjust module/task only if actual project requires it):

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
.\gradlew.bat assembleDebug
```

Run instrumentation tests (`connectedDebugAndroidTest`) only when a suitable device is connected. Use mock ELM327 server for fragmented replies, timeouts, echoes, stale reply recovery, wrong endpoint, protocol-specific DTC parsing, multiple ECU sources, unsupported PIDs and reconnection. Test all decoders against documented byte vectors (RPM 41 0C 0B B8 = 750 rpm; speed 41 0D 64 = 100 km/h; coolant 41 05 82 = 90 C; MAF 41 10 01 F4 = 5 g/s; voltage 41 42 36 B0 = 14 V). Confirm 01A6 and 015E formulas against documented PID references. Test migrations and real/demo separation, trip integration and fuel coverage, maintenance arithmetic, notifications, vehicle switching, and UI responsiveness. Do not represent mock tests as hardware validation.

Physical acceptance: normal home Wi-Fi negative test; real adapter handshake and ECU discovery; stationary cold/warm idle with AC off/on; compare verified fuel level with gauge and fuel rate with existing scanner at same moment; 10-minute idle-only session; normal 20–30 km journey with screen locked; compare trip meter; temporary connection interruption; ignition off; restart app and inspect persistent session; export real CSV; test report and optional Gemini on internet; verify multiple full-tank intervals for fuel estimate accuracy. Perform stationary tests in ventilated area and do not interact with phone while driving. Do not deliberately induce faults or overheating. Fault clearing test only if appropriate existing fault and user consent; do not erase diagnostic evidence merely for testing.

Deliver `AutoDiagAI-v0.9.1-Alpha.apk` at workspace root, copied from actual successful `app/build/outputs/apk/debug/app-debug.apk`; verify size, version, application ID and build result. Increment versionCode appropriately, preserve package ID and signing compatibility. Update README, TEST_REPORT, KNOWN_LIMITATIONS, HARDWARE_TEST_GUIDE and RELEASE_NOTES. Include 16-row traceability table: defect ID, changed files, tests executed, result, hardware pending. If build fails, report exact blocker and logs; do not fabricate APK or success. If Firebase configuration unavailable, deliver functional offline app and clearly documented AI setup. Do not publish automatically. Signed AAB only after physical testing and valid release signing.

## References to verify during implementation

- Android foreground services: https://developer.android.com/develop/background-work/services/fgs/service-types
- Android Bluetooth permissions: https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- Android local network permissions: https://developer.android.com/privacy-and-security/local-network-permission
- Firebase AI Logic: https://firebase.google.com/docs/ai-logic
- Android performance: https://developer.android.com/topic/performance
- Android app signing: https://developer.android.com/studio/publish/app-signing

Consult documented SAE J1979/ISO 15031-5 PID and diagnostic service definitions and vehicle-specific documentation where available; no undocumented proprietary probes. References are implementation pointers, not claims of fresh external verification in this report.
