# AutoDiag AI — Data Safety Guide

Draft for review by the publisher. Reconcile the signed build, actual SDK behavior and final Play Console answers before distribution.

| Path | Data and destination | Release check |
| --- | --- | --- |
| Adapter | VIN, vehicle parameters and diagnostics over local Wi-Fi TCP or Bluetooth Classic | No assumption of encrypted transport. Check nearby-device and local network permissions on supported Android versions. |
| On device | App-private Room, settings and temporary CSV files | Confirm retention, removal, restore and cache policy against the privacy policy. |
| User exports | Optional raw CSV under advanced trip options, PDF, encrypted database archive and support summary to the chosen provider | Verify user control, file permissions and off-device behavior. External AI is a recipient chosen by the user. |
| Play Billing | Product query, purchase status, purchase token and acknowledgement via Google Play when configured | Review purchase history, device identifiers, diagnostics, account and fraud-prevention disclosures against the deployed SDK. Test revocation and refunds. |

Review [Google Play SDK responsibilities](https://support.google.com/googleplay/android-developer/answer/13326895?hl=en) and the applicable Data safety questionnaire. Do not submit blanket answers about collection, sharing or transport encryption without reviewing the final configuration.
