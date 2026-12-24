# AutoDiag AI 0.9.23-rc1 (25)

Review saved coolant and voltage warnings directly in Health, even offline. When enough readings are available, a graph shows the minute around the warning. Closing sensor history returns you to the previous screen. Drive-cycle charts now follow the selected monitor. Warnings triggered as recording starts are linked to the trip.

See [release checks](docs/RELEASE_0923.md) and the [Play guide](PLAY_STORE_RELEASE_GUIDE.md).

---

# AutoDiag AI — v0.9.1-alpha (unreleased)

This is an alpha correction build, not a production release.

- Removed production demo transport and seeded/sample readings; the demo transport is test-only.
- Added verified ELM327/ECU response handling, supported-PID and DTC parsing, and explicit unavailable states.
- Added vehicle-scoped Room records and migrations, telemetry-backed sessions, summary reports, and CSV export.
- Added fuel/trip calculations, vehicle and maintenance management, local observation/alert logic, and guarded Mode 04 workflow.
- Added focused unit tests and generated a debug APK.

Gemini is not configured. Bluetooth end-to-end integration, hardware validation, migration-upgrade validation, notification UX, and device performance testing remain incomplete; see [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md).

No release artifact was signed or published.
