# Samsung Health → Health Connect development exporter

This separate debug app reads a selected Samsung Health workout and its actual
measured heart-rate logs with Samsung Health Data SDK 1.1.0, then copies the
workout and samples into Health Connect. It verifies the stored samples and
re-reads the Samsung source after writing. The existing Fitness app and its
database are not opened or replaced.

The independent project is not included by FitnessApp's root `settings.gradle`.
Its application ID is `com.yeonsik.fitnessapp.samsungexport.debug`. Release builds
are disabled. This is a development/validation tool under Samsung's developer
mode terms. Distribution requires the applicable Samsung partnership and app
registration; developer mode is not a production integration.

## Build

1. Download version 1.1.0 from the official [Samsung Health Data SDK
   page](https://developer.samsung.com/health/data/overview.html), after account
   sign-in and license review. Extract the official AAR into
   `app/libs/samsung-health-data-api-1.1.0.aar`.
2. Configure `sdk.dir` in this project's ignored `local.properties`, or provide
   the Android SDK through the environment. Use Android SDK 36 and JDK 17+.
3. From the FitnessApp checkout, run:

   ```powershell
   .\gradlew.bat -p tools/samsung-health-exporter --console=plain --max-workers=2 testDebugUnitTest assembleDebug lintDebug
   ```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. The proprietary AAR,
download archive, build outputs, local SDK paths and build logs are ignored.
An unauthenticated HTML response is not a valid SDK archive. The verified 1.1.0
AAR SHA-256 is:

```text
F5D3D83CF00B97D0BB1B1DB4DA076E861EB1C3E6E704D89A34E68909D2F38654
```

## Device setup and use

1. Use the supported Samsung Health **Data SDK** developer mode for reading.
   Review and accept its terms yourself. No Samsung write access code is used.
2. In Samsung Health's Health Connect permissions, disable **read exercise**
   and **read heart rate**. This prevents Samsung from re-importing the exported
   copy and creating another source workout. Samsung's write permissions can
   remain enabled. The exporter checks this before every write and stops if
   either reverse read permission is enabled.
3. Install the debug APK as a separate app, without uninstalling any app or
   clearing any existing data. Open **운동 내보내기 (debug)**.
4. Tap **삼성 헬스 읽기 권한** and allow the requested **exercise read** access.
   Actual exercise heart-rate logs are included in that SDK data type; separate
   Samsung heart-rate or write permissions are not requested.
5. Tap **Health Connect 권한** and allow the requested exercise/heart-rate read
   and write permissions. Reading is needed for duplicate checks and readback.
6. Enter the source workout's date as `yyyy-MM-dd`, then tap **운동 조회**.
   Check the displayed workout and measured-sample count, select that workout
   and confirm **내보내기**. Each selection exports only that workout.
7. A successful result means Health Connect returned one matching exercise and
   one heart-rate record with the exact selected sample timestamps and values,
   and the selected day's decoded Samsung source remained equal before/after.
   An interrupted or failed result is not success; re-query before retrying.
8. Repeating the export uses the same source-derived client IDs. It does not
   create a new exercise or heart-rate record for the same source identity.

Keep Samsung's reverse exercise/heart-rate reading disabled while testing this
bridge. Re-enabling it permits reverse synchronization. Source records and the
Health Connect copies are distinct records owned by their respective apps.

## Data contract and boundaries

- Only Samsung **read** APIs are used. There are no Samsung writes, delete APIs
  or direct database/file access to the source app or Fitness.
- Source instants, time-zone offset and measured values are preserved. Missing
  samples are never interpolated or generated from summary heart rates.
- A real provider ID is required. Stable client IDs hash that identity rather
  than a guessed time-based identity. Source update time is the client version.
- Only in-range samples with integer heart rates in the Health Connect range
  are written. Identical observations at the same timestamp are deduplicated;
  conflicting values and fractional heart rates stop the export. The screen
  reports the total excluded/deduplicated observations.
- Pagination must complete. Unknown record IDs, duplicate source IDs, no valid
  measured samples, incomplete duplicate checks or another app's overlapping
  workout stop the operation. Existing other-app records are not deleted.
- Writes belong to this exporter. Health Connect `dataOrigin` is
  `com.yeonsik.fitnessapp.samsungexport.debug`, not Samsung Health. This does not
  repair or prove Samsung's native Health Connect export.
- Device metadata and recording method stay unknown when not established by
  the reader. The mapping does not invent a Fit3 device identity.
- Calories, routes, exercise segments, laps and standalone all-day heart rate
  are outside this tool's current export scope. The Samsung source keeps them.
- The merged APK has no internet permission. Raw measurements are processed
  in memory only; the app does not log/save source files or SDK exception
  messages. Backup and device transfer are disabled. No account is used by
  this app; SDK download authentication belongs to Samsung's website.

## Validation

Validated on 2026-11-09 with Galaxy A25 (Android 16), Samsung Health 7.1.3.001,
Samsung Health Data SDK 1.1.0 and the device's system Health Connect provider.
This section intentionally retains aggregate results rather than source IDs,
raw heart-rate series, screenshots or personal workout dates.

- `testDebugUnitTest assembleDebug lintDebug` passed. All 14 synthetic-data unit
  tests passed; lint had zero errors and four dependency-update warnings.
- The SDK returned the real Fit3 workout and measured exercise logs. The bridge
  wrote one exercise and one heart-rate record with 319 valid measured samples.
- Readback matched the exact selected exercise times and all sample
  timestamps/values. A repeated export still returned one exercise and one
  heart-rate record with the same 319 samples.
- The independent, read-only Fitness PR0 probe queried the exact workout
  interval: one exercise, one heart-rate record, 319 samples, no duplicate
  timestamps, median/p95 spacing 10 seconds, maximum gap 20 seconds. Coverage
  was 53/53 one-minute bins (100%); the final fragment below 30 seconds is
  excluded by that probe's coverage rule. No missing values were filled.
- Samsung source re-query was unchanged after export. Samsung Health's calendar
  and detail screen independently retained one workout with the same duration,
  calories, average and maximum heart rate.
- Original Fitness package version/update time remained unchanged. Only the
  separate exporter was installed. Both Samsung reverse read permissions were
  confirmed disabled; its native exercise/heart-rate write permissions remained
  enabled. The installed exporter had no internet permission.

This proves this development export and independent Health Connect access for
the tested workout. It does not establish native Samsung export recovery,
production Fitness ingestion, all workout types, long-term synchronization or
public distribution readiness. The production Fitness app still needs its own
approved ingestion flow before these records become saved Fitness workouts.

## Official references

- [SDK overview](https://developer.samsung.com/health/data/overview.html)
- [Developer mode](https://developer.samsung.com/health/data/guide/developer-mode.html)
- [App module setup](https://developer.samsung.com/health/data/guide/hello-sdk/app-module.html)
- [Public API reference](https://developer.samsung.com/health/data/api-reference/index.html)
- [Native Health Connect FAQ](https://developer.samsung.com/health/health-connect-faq.html)
