# Samsung Health → Health Connect exporter — development foundation

**Status: incomplete. Not installed on a device and not an operational exporter.**

The source-to-Health-Connect mapping and add/update writer are implemented. The
Samsung Health Data SDK reader, permission UI, launcher and device verification
remain outstanding. The official SDK download requires Samsung Developer login;
an unauthenticated response is an HTML sign-in page, not a valid SDK archive.

This is a separate debug-only build used to investigate Samsung Health's missing
native export. It is not included by FitnessApp's root `settings.gradle`, does
not alter its production dependencies, and does not open the Fitness database.
The existing read-only PR0 probe remains read-only.

## Data contract

- Read only the selected source workout and its actual measured heart-rate
  samples. Do not request Samsung Health write access.
- Preserve source instants and measurements. Do not manufacture samples from
  average/minimum/maximum heart rate or interpolate across gaps.
- A provider ID is required. Stable client IDs hash that real identity rather
  than a guessed time-based identity. Repeated exports update/ignore this
  utility's same client IDs instead of adding duplicates.
- Conflicting values at one timestamp, an incomplete duplicate check, a missing
  identity, or no valid heart-rate samples must stop export.
- Check for other apps' overlapping exercise records before writing.
- The Health Connect `dataOrigin` will identify this exporter. Never label its
  writes as native Samsung Health writes or claim Samsung's exporter was fixed.
- Device metadata must come from the source. Unknown metadata stays unknown.
- No network permission, raw-data logging, local source-file persistence,
  Samsung record writes or delete API is provided by this foundation.

## Build the foundation

From the FitnessApp checkout, with an Android SDK configured for this independent
project:

```powershell
.\gradlew.bat -p tools/samsung-health-exporter --console=plain --max-workers=2 testDebugUnitTest assembleDebug
```

The resulting APK currently has **no launcher and no source reader**. Do not
install it as a completed tool. Its purpose at this stage is compiling and
testing the mapping/writer while SDK authentication is pending.

Foundation verification: `testDebugUnitTest assembleDebug lintDebug` passed
locally. All 11 synthetic-data tests passed. Lint reported zero errors and three
library-version update warnings. This does not establish Samsung SDK access,
physical-device export, native Samsung export repair, or Fitness integration.

## Remaining work

1. Download Samsung Health Data SDK 1.1.0 from the official developer site after
   login and reviewing its license. Keep the proprietary AAR in the ignored
   `app/libs/` directory; do not commit the binary or account information.
2. Implement the typed Samsung reader after inspecting that exact SDK. Obtain
   only read permissions for exercise/heart rate. Read exercise session logs
   first; use real series entries rather than summary values.
3. Add the date/workout selection UI, an explicit export action, and the Health
   Connect permission rationale entry points before installation.
4. For this development-only device, follow Samsung's supported developer-mode
   documentation. Public distribution requires Samsung partner registration;
   this debugging path is not a production integration.
5. Install under the separate application ID, leaving the installed Fitness
   app untouched. Verify source record count/values, Health Connect exercise and
   sample readback, repeated-export deduplication, and original source
   preservation. Use the independent read-only PR0 probe as a second reader.

## Official references

- [Samsung Health Data SDK](https://developer.samsung.com/health/data/overview.html)
- [Samsung Health SDK developer mode](https://developer.samsung.com/health/data/guide/developer-mode.html)
- [Samsung SDK read data](https://developer.samsung.com/health/data/guide/hello-sdk/read-data.html)
- [Health Connect metadata and client IDs](https://developer.android.com/reference/kotlin/androidx/health/connect/client/records/metadata/Metadata)
