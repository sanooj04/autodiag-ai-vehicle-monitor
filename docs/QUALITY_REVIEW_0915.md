# AutoDiag 0.9.15-alpha pre-release review

## Findings from the two recordings

| Evidence | Finding | Change and remaining check |
| --- | --- | --- |
| Short clip, 0:00–0:06 | Three moving trips show distance without maximum speed. A separate session lacks a vehicle name. | Use individually valid speed observations even when the responding ECU changes. Keep unassigned sessions in Recorder. Verify against the maximum valid 010D in each original CSV. |
| Short clip, 0:09 and 0:19 | Fuel goes from 1.9 L/h to unavailable at idle. Home shows 3.2 km. | Hold the last labeled fuel reading for up to 30 seconds while the same cluster stays visible and speed mode is known. Sum saved profile distances before rounding. Exact distances cannot be reconstructed from rounded video cards. |
| Long clip, 0:00 | The engine symbol appears before a diagnostic scan. | Only a fresh Mode 01 PID 01 lamp bit turns on the red indicator. No icon is not an all-clear. |
| Long clip, 0:47 and 1:46 | A component readiness result looks like a health assessment. | Report whether the monitor ran during this drive. Completion does not imply a passed test. |
| Long clip, 1:10 | 0120 appears to be awaiting a sensor reading. | Exclude capability bitmaps from the waiting list. |
| Long clip, 0:47–0:59 | Estimated fuel and airflow are visible. Neither video establishes tire pressure support. | The optional Mode 22 reader needs a documented profile and a validated response. Leave the field blank without that information. |

## Acceptance checks before public release

1. Test both the current installation upgrade and a clean install. Verify saved trips, favorites and themes. Exercise small screens, both orientations, large fonts and reconnection.
2. Capture idle, acceleration, steady motion and a return to idle. Compare L/h and km/L against the logged source. Verify loss of speed, an engine stop, disconnection or a change of mode does not relabel an old value. Never use held readings as new samples.
3. Compare Home against unrounded saved trip distances for the selected profile, including interrupted recordings. Active sessions do not enter the total until saved. Verify two vehicles and unassigned recordings.
4. Compare speed and fuel on overlapping intervals only. A partial estimate needs at least 10 seconds and 0.1 km. At least 80% coverage is required for full-trip economy. Only completed qualifying trips contribute to historical averages and personal bests.
5. Verify warm idle at zero speed and 70–105 °C. A reference requires 5 completed qualifying sessions and 30 samples. Compare with ordinary idle, not an engine-off period.
6. Check the physical malfunction lamp against 0101 with a known-good scan tool. Exercise stored codes with lamp off. Test TPMS only with a confirmed CAN reply ID and DID, four unsigned bytes ordered front left, front right, rear left, rear right, FF unavailable and the documented pressure scale. Verify against a trusted tool.
7. Run a signed, minified release candidate on a vehicle before distribution. A debug APK and synthetic transport tests cannot establish real adapter compatibility.
