# AutoDiag multi-vehicle release checklist

## Proposed store description

AutoDiag reads supported engine and emissions data from compatible OBD-II and EOBD vehicles using a compatible Bluetooth Classic or Wi-Fi adapter. Features vary by vehicle, model year, market, powertrain and adapter. Tire pressure requires a compatible direct TPMS response and a documented configuration.

## Verification by vehicle

Record the make, model, year, original sales market, powertrain, adapter model, firmware, Android version and detected protocol. Keep VINs and raw drive logs out of public test records. Track results as verified, partial, unsupported or untested for each feature separately.

| Test area | Checks before claiming coverage |
| --- | --- |
| Garage | Save A and B, edit B, switch back to A. Check the name, tank size, units, favorites, recordings, alerts, scan history, maintenance and landscape display. Test a duplicate VIN and a different car on the adapter. |
| Connectivity | Exercise both Bluetooth Classic SPP and Wi-Fi TCP. Test CAN 11-bit and 29-bit, multiple responders, ISO 9141, ISO 14230 and J1850 where applicable. Verify reconnects and timeouts. |
| Standard data | Compare advertised sensors and valid readings with a reference tool. Verify missing inputs never become zeros. Confirm unsupported fuel estimates remain hidden. |
| Powertrains | Test petrol, diesel and hybrid separately. Check stops and restarts. Avoid claims for EV traction batteries or proprietary data until independently validated. |
| Regional differences | Check US, European, GCC and other intended market variants separately. Test localized numeric input and display, text scaling and time formats. |
| Enhanced TPMS | Confirm the exact ECU, DID, wheel order, scaling, unavailable bytes and response addressing for each supported variant. The current optional decoder expects FL, FR, RL, RR unsigned bytes, FF unavailable and a fixed kPa multiplier. It uses the existing adapter addressing. Indirect systems may provide no wheel pressures. |
| Publishing | Test a signed minified build, existing-user upgrades, permissions, background recording, data retention and opt-in sharing. Include a tested-vehicle matrix in release notes. |

No manufacturer-wide physical certification is implied by the unit tests. Record hardware results before marking any variant verified.

## Compatibility references

- [Vehicle market and OBD compliance](https://support.obdlink.com/support/solutions/articles/43000709048-is-my-vehicle-supported-)
- [Standard and enhanced diagnostics](https://support.obdlink.com/support/solutions/articles/43000713278)
