# AutoDiag AI 0.9.23-rc1

Review the [verification report](TEST_REPORT.md) and [release checklist](docs/RELEASE_0923.md). Checkout is disabled in this build. Existing warning records without a linked trip retain their summary only. Use the original debug signing identity to update prior debug installations. Back up records before changing signing channels.

---

# AutoDiag AI v0.9.1-alpha — Known Limitations

- **Alpha only:** No physical vehicle, ELM327 adapter, Android-device, migration-upgrade, or background-lifecycle validation has been completed. Do not treat this build as safety-critical or production-ready.
- **Connection coverage:** The app's verified Wi-Fi/TCP path is the available end-to-end route. Bluetooth Classic transport code exists but is not validated end to end; BLE and UDP are not supported as verified OBD paths. Adapter/router connectivity alone does not establish ECU connectivity.
- **Vehicle-specific data:** PID availability and semantics vary by vehicle. Manufacturer-specific diagnostics and cross-module odometer integrity checks are not implemented. Manual odometer and fuel-capacity entries are user-provided, not ECU measurements.
- **Fuel estimates:** MAF-derived fuel rate depends on assumed air/fuel ratio and fuel density. Fuel range requires trustworthy capacity and economy history; it is not guaranteed to match a dashboard gauge or actual range.
- **Diagnostics:** DTC scans distinguish valid empty replies from failures, but freeze-frame evidence and module coverage are incomplete. Mode 04 is destructive to readiness/diagnostic evidence even when guarded; it has not been tested on a vehicle and should not be used for routine operation.
- **Gemini:** No Gemini/Firebase integration or credentials are configured. AI explanations are unavailable; offline recording and local features do not depend on AI.
- **Session recovery and performance:** Process-death/restart and force-stop behavior have not been verified. Android may restrict background execution. No measured latency, battery, or long-duration profiling results are available.
- **Alerts and service:** Android notification permission/acknowledgement workflows are incomplete. Service due calculations can only use configured history and supported recorded measures; monitored engine-hour history is not available.
- **Database migration:** Schema migrations preserve prior records in code, but no on-device upgrade-migration test was run.

Automated checks and current implementation coverage are recorded in [TEST_REPORT.md](TEST_REPORT.md).
