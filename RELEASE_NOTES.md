# AutoDiag AI — v0.9.1-alpha (unreleased)

This is an alpha correction build, not a production release.

- Removed production demo transport and seeded/sample readings; the demo transport is test-only.
- Added verified ELM327/ECU response handling, supported-PID and DTC parsing, and explicit unavailable states.
- Added vehicle-scoped Room records and migrations, telemetry-backed sessions, summary reports, and CSV export.
- Added fuel/trip calculations, vehicle and maintenance management, local observation/alert logic, and guarded Mode 04 workflow.
- Added focused unit tests and generated a debug APK.

Gemini is not configured. Bluetooth end-to-end integration, hardware validation, migration-upgrade validation, notification UX, and device performance testing remain incomplete; see [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md).

No release artifact was signed or published.
