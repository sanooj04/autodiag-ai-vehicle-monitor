# AutoDiag AI v0.9.1-alpha — Hardware Test Guide

**Status: pending.** No reference vehicle, adapter, or Android device was available for this run. Record actual hardware, app build, Android version, adapter identity, and test results; do not mark a check passed based on a simulator or UI state alone.

## Preparation

- Use a parked vehicle in a safe, ventilated area and a compatible Wi-Fi/TCP ELM327 adapter.
- Confirm adapter IP and TCP port from its documentation; `192.168.0.10:35000` is a common default, not a guarantee.
- Install the debug APK at `app/build/outputs/apk/debug/app-debug.apk`. This is not a signed release.
- Do not clear codes during baseline verification. Mode 04 can reset readiness and erase diagnostic evidence.

## Connection and data verification

1. Connect the adapter to the OBD-II port with ignition off, then switch ignition to ON as recommended by the vehicle and adapter manufacturers.
2. Connect Android to the adapter's Wi-Fi network. Enter the adapter's documented TCP endpoint in the app.
3. Connect and confirm adapter initialization and a valid ECU response; socket connection or adapter identity alone must not show ECU Live.
4. Verify each displayed PID against its raw response and vehicle support. Record unavailable and unsupported PIDs rather than substituting values.
5. Disconnect the adapter and switch networks. Confirm stale readings are cleared/marked unavailable and live status is removed.
6. If authorized and safe, test supported engine-on stationary recording and a short moving session. Confirm timestamps, sample coverage, distance, and fuel are based only on valid readings.
7. Lock the screen briefly and observe service notification, data recording, and resource use. Then test normal disconnect, engine-off behavior, and app restart.
8. Inspect session details and export CSV. Parse the file and compare rows/values with the recorded session.
9. Exercise vehicle profile selection, service schedule add/edit/mark-serviced, and notification permission behavior.
10. Only in a controlled diagnostic workflow, and only after preserving scans/freeze-frame evidence, review the Mode 04 confirmation and safe-state gates. Do not send a clear request unless authorized and prepared for readiness reset.

## Record results

| Field | Result |
|---|---|
| Vehicle / year / engine | |
| Adapter make / model / firmware | |
| Android device / OS | |
| App version / APK hash | |
| IP / TCP port | |
| Supported ECU / PIDs | |
| Connection / network-loss result | |
| Session / CSV result | |
| Alerts / background result | |
| Issues and logs | |

Report failures and unknowns explicitly. Update [TEST_REPORT.md](TEST_REPORT.md) only after the test was actually performed.
