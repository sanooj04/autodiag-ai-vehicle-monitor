# AutoDiag AI — Play Store Release Guide

1. **Target SDK**: Configured for Android 34 (API level 34) complying with Google Play requirements.
2. **App Bundle**: Build production release AAB using `./gradlew.bat bundleRelease`.
3. **Foreground Service**: Declares `connectedDevice` foreground service type with appropriate permissions and persistent notification.
4. **Release Signing**: Configure secure release signing in `app/build.gradle.kts` using a production keystore (never commit keystore passwords to source control).
