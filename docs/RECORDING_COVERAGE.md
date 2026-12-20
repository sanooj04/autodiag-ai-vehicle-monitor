# Recording coverage

## 0.9.3-alpha

New sessions record the build version. The recorder and the individual trip report display the version separately so an older trip cannot be mistaken for a new test. No missing measurements are retroactively generated.

The polling schedule requests each advertised, decoded Mode 01 PID once per cycle. While recording it rotates one additional advertised PID without a decoder into each cycle, excluding support bitmaps. This preserves those replies without turning uninterpreted bytes into sensor values. A short session can end before all requests run. In Trips, the coverage count includes both decoded and raw-only PIDs. It describes distinct PIDs that returned data at least once, not continuous time coverage.

**Analyze with AI → Attach full CSV** includes the complete session export along with the summary for an app that accepts CSV attachments. Review the contents before sharing. The file includes the vehicle ID, timestamps and raw ECU responses. The default action shares only a summary.

Connect to the vehicle and expand **Live → Engine & fuel PIDs**. The count is based on the Mode 01 support bitmaps. The individual rows distinguish live, stale, waiting and unadvertised PIDs. An unadvertised PID can also reflect incomplete adapter discovery.

| PID | Recorded value |
| --- | --- |
| 0103 | Fuel system state for system 1 and for system 2 when present |
| 0106 / 0107 | Short-term and long-term fuel trim, bank 1, % |
| 010E | Ignition timing advance, degrees |
| 0110 | Mass airflow, g/s |
| 0124 | Wide-range oxygen sensor 1 equivalence ratio and voltage, separate channels |
| 0144 | Commanded equivalence ratio |
| 014C | Commanded throttle actuator, % |
| 015C | Engine oil temperature, °C |
| 015E | Engine fuel rate, L/h |

Automatic and manual recordings include one read-only diagnostic pass. It runs between telemetry batches, starting with pending DTCs (07), permanent DTCs (0A), then Mode 06 monitor discovery on verified ISO 15765 CAN protocols. Only advertised monitors are requested. Misfire monitors are prioritized after support discovery. A short recording, disconnection or scan in progress can leave requests unfinished. A code snapshot describes the time of the query and can predate a later fault. Manual OBD scans remain available separately.

Open **Trips → saved trip → Recording coverage & diagnostic snapshots**. Mode 06 records show identifiers and unscaled hexadecimal test values and limits. Interpret them using the relevant ECU documentation. A captured response alone does not establish monitor completion or a pass. No codes are cleared during recording.

## CSV and compatibility

All CSV export paths use the same writer. Use `record_type` and `description` to interpret each row. Sensor rows retain numeric values. Diagnostic rows follow the samples with their own timestamps, command, quality, summary and response. Raw rows retain undecoded and unusable replies. Coverage rows identify missing requested PIDs and unqueried diagnostic services. These non-sensor rows have blank value and unit fields. Group sensor channels by PID, name and unit. Raw response line breaks are escaped as literal `\r` and `\n`. The offline importer accepts earlier exports.

The version 4 to 5 database migration adds a separate recording evidence table. Earlier trips lack discovery and snapshot data. When opening or re-exporting an older trip, the app re-decodes original 0103 and 010E replies when available. It flags undecodable legacy values and excludes them from statistics. Previously exported CSV files are unchanged.

## Vehicle check

1. Compare advertised PIDs against the same ECU and adapter in a known-good reader. Ensure the sensor list contains no invented measurements for unavailable PIDs.
2. Record with a verified ECU connection. Check the expanded Live panel for the 07, 0A and 06 results. Allow several polling cycles for monitor discovery and results.
3. Save the session and compare its report, AI preview and CSV. Verify both channels for 0124 if advertised. Verify that no-response and valid zero-code results are distinct.
4. Reconnect and record again. Confirm the previous session retains its own evidence and that incomplete sessions list any unqueried monitors separately.
