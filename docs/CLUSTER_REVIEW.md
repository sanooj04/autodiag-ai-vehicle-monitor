# AutoDiag Android review

The comparison used the local Stitch HTML for Home, Live Data, Live Recorder Hub, Data Recording and Performance Analysis, and Trip Details. The Android app uses real ECU readings. The example values in the designs are excluded.

| Area | Finding and change |
| --- | --- |
| Home and Live | Both now render animated needles for speed, RPM and coolant. Tap any instrument to open its history. Missing or stale readings hide the needle. Red zones use display defaults of 120 km/h, 6,500 RPM and 105 °C. These are not vehicle-specific limits. |
| Favourites | The previous selection was held in memory. Stars now persist on the device. Pinned readings appear below the instruments and economy, before the sensor list. |
| Fuel | Home previously looked only for direct fuel flow. Both screens now use ECU flow first and accept the service's labeled petrol airflow estimate. Set Petrol or Gasoline in Garage and reconnect for that fallback. Estimate accuracy varies with mixture and fuel type. At rest the app shows L/h. Missing speed, missing flow and zero flow cannot produce a finite km/L reading. |
| Recordings | Live shows recording status, elapsed time, persisted sample count, distance and shortcuts to the latest two completed recordings. The foreground service still controls starts and stops. Recorded samples are individual PID readings, not synchronized frames. |
| Mileage | Match each speed reading to the closest fuel sample within 2.5 seconds. Integrate distance and fuel over shared intervals of at most five seconds. Totals in liters remain direct ECU measurements. The displayed matched mileage can differ from total trip distance divided by measured liters. |
| Personal bests | Compare completed recordings belonging to the selected profile. Use the fastest interpolated 0–100 crossing, maximum sampled speed and highest matched trip economy. Stopped starts require a zero reading. Missing raw history cannot be reconstructed. Short trips and limited sampling can skew comparisons. |
| History | The report scrolls, starts with the full session, and offers recorded sensor choices. The chart checks gaps before reducing points for display. A tap selects the nearest original reading. |
| CSV | Open a recording and select Export CSV. The Android document picker controls the destination. The raw CSV includes vehicle ID and ECU responses. Review before sharing. |
| AI | Analyze with AI previews a text summary of duration, distance and sensor statistics. The Android share sheet hands it to a compatible app chosen by the user. No AI account or API key is embedded. The offline CSV importer still uses deterministic calculations. |

## Checks on hardware

1. Compare live measurements and units against the same ECU with a known-good reader. Test direct flow, petrol MAF only, zero flow and unsupported readings.
2. Pin a non-default sensor and restart the app. Verify the pin after reconnection. Disconnect and confirm stale readings do not show as current.
3. Check automatic and manual recordings, adapter loss, screen-off recording and recovery. Compare CSV timestamps with the trip chart. Test slow adapters and gaps longer than five seconds.
4. Check each vehicle independently. Review existing recorded acceleration data or use a simulator. Verify that switching profiles changes benchmark scope.
5. Check large fonts, narrow screens, landscape, screen reader navigation and long histories before distribution.
