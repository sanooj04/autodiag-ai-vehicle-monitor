# AutoDiag AI 0.9.23-rc1

## Google Play release notes

Review saved coolant and voltage warnings directly in Health, even offline. When enough readings are available, a graph shows the minute around the warning. Closing sensor history returns you to the previous screen. Drive-cycle charts now follow the selected monitor. Warnings triggered as recording starts are linked to the trip.

## Acceptance checks

- Open and close a saved warning twice while offline. Confirm the same Health list remains visible and Live opens without an old dialog.
- Start a trip with a qualifying warning on the first recorded poll. Verify one event with the recording ID and matching telemetry. Existing events remain unchanged.
- Compare two supported drive-cycle monitors with different states. Each chart must show only its own history.
- Preserve existing profiles, service records and recordings. Room stays at schema 6. No historical data is reassigned.
- Check the signed release on an internal test device and complete the vehicle matrix before distribution. Confirm the Play upload certificate, version code availability, public privacy policy and developer contact. Enable commercial checkout only after configuring and verifying the Play licensing key.
