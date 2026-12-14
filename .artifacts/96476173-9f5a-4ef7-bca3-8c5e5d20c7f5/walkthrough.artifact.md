# Walkthrough - Demo Removal Implementation (AD-001 / AD-002)

AutoDiag AI has successfully removed `DemoTransport` and all simulated production demo fallbacks from `ObdForegroundService.kt`.

## Changes Made

1. **Production Demo Removal**:
   - Updated `ObdForegroundService.kt` so `activeTransport` is null by default.
   - Removed any automatic fallback to simulated ECU data; the service now requires a physical, authenticated connection to a validated Wi-Fi TCP or Bluetooth OBD transport.
2. **Updated APK Export**:
   - Re-exported **`AutoDiagAI-v0.9.1-Alpha.apk`** to the workspace root.
