# WearTAK Jumpmaster

## Purpose and Capabilities

Experimental Wear OS plugin for WearTAK. The initial prototype provides
jump-type selection and a preliminary menu. Settings show requested aircraft
names and wind-source choices; these selections are saved on the watch.

## Status

**Prototype only. Not for operational use.** Menu entries are placeholders;
the plugin does not calculate or provide jump guidance. Aircraft and parachute
profile data, sources, and validation are not yet established. No wind provider
or wind-data entry is implemented. NOAA and Open-Meteo labels do not establish
connections or provide observations or forecasts.

## Point of Contacts

Undocumented.

## Ports Required

No plugin-owned network ports.

## Equipment Required

A Wear OS watch running Android 11 or later and a compatible WearTAK host.
Host binding requires a compatible signing certificate.

## Equipment Supported

Watch hardware is required by the manifest. Tested device compatibility is
not yet established.

## Compilation

Use JDK 17, Android SDK 34 and the Gradle wrapper:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

The WearTAK host may reject an APK signed with the default Android debug key.
Signing configuration is described in the Gradle scripts.

## Developer Notes

Based on the public WearTAK plugin template at commit
`597436c28a82c1c00a62ae9936040eb26c7ba851`. Template demo actions are not
exposed by the Jumpmaster menu. The template's bundled SDK artifacts are
retained for local development; their redistribution permissions need
verification before publishing.

## License

Original project code is licensed under GPL-3.0-or-later. See [LICENSE](LICENSE).
Third-party components retain their own licenses and notices, including the
Gradle wrapper. Verify bundled SDK artifact redistribution rights separately.
