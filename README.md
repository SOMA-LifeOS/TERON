# TERON Fitness · 테론

> SOMA Personal Ecosystem의 운동·식단·체성분 제품. Existing FitnessApp technical identifiers and compatibility contracts remain unchanged.

Local-first Android fitness logger for workouts, cardio, meals, supplements, and progress review. Detailed workout sessions and meal data are owned by FitnessApp. Personal OS reads a separate completed-workout summary projection; the older Fitness Record Contract v1 sync path remains for compatibility.

Android uses Compose and Room. The Kotlin Multiplatform module shares the account, record-list, display preference, and workout import contracts with the iOS host.

## What the app owns

- Four main tabs — `메인`, `피트니스`, `기록`, and `설정` — with progress review inside Records. Current navigation uses a Compose root alongside retained Java and Android View code.
- Strength routines and free sessions, six record types, six load states, sets, RIR, rest, volume, and completion summaries.
- Walking, running, and cycling sessions with local distance, time, and route data.
- Monthly records, body profile, goals, evidence-based development review, and non-prescriptive paper advice states.
- Ingredient, recipe, external-menu, packaged-product, dining-out, and supplement records in SQLite.
- Exact exercise family/preset/visual-variant identity and verified image fallback; the exercise picker includes front and back muscle maps. PriceTrace product IDs are never replaced by name guesses.
- External-reference nutrition import has an exact URL and seven-nutrient provenance contract; it stays separate from label OCR and food estimates.
- Explicit local JSON backup/restore and CSV summary export. Android automatic backup is disabled.

Detailed scope and boundaries are in [docs/Project_Intro.md](docs/Project_Intro.md) and [docs/Project_Detail.md](docs/Project_Detail.md).

## Current verification

- [Main CI run](https://github.com/Yeon-sik/Yeonsik-Fitness-App/actions/runs/42347997219) passed Android/shared tests and build, Android emulator instrumentation, shared iOS Simulator tests, and the SwiftUI host build.
- [iOS build 297 CI](https://github.com/Yeon-sik/Yeonsik-Fitness-App/actions/runs/44125211520) passed ARM64 IPA packaging and Simulator checks for the workout flow, relaunch, and reinstall. A user confirmed launching build 297, restarting the app, and reinstalling the same IPA over the existing app on an iPhone with the in-progress workout data retained. This is evidence for the separate [sideload revision](https://github.com/Yeon-sik/Yeonsik-Fitness-App/tree/c2b997b4916c0c22b2d943305173b1b5361537d2).
- Android device upgrade, iOS shared Compose UI, release signing, production data access, and cross-device sync each require verification in the applicable environment. Earlier KMP evidence is recorded in [M8 release readiness](docs/architecture/KMP_M8_RELEASE_READINESS.md).

## Android and iOS development

The [shared development standard](docs/architecture/ANDROID_IOS_DEVELOPMENT.md) defines shared Compose screens, state, and actions. The platform hosts connect OS events and storage.

Use the [main SwiftUI host instructions](iosApp/README.md) for the KMP integration proof and the [sideload instructions](https://github.com/Yeon-sik/Yeonsik-Fitness-App/blob/c2b997b4916c0c22b2d943305173b1b5361537d2/iosApp/README.md) for the iPhone workout prototype.

## Build and run

```powershell
.\gradlew.bat testDebugUnitTest --no-daemon
.\gradlew.bat assembleDebug --no-daemon
.\gradlew.bat assembleDebugAndroidTest --no-daemon
```

Use a configured Android device or emulator for installation. Preserve the existing database and verify the signing certificate before an update; use `adb install -r` only with a compatible certificate. Do not use uninstall or `pm clear` as a routine workaround for an incompatible update.

## SOMA accounts and records

Android and packaged iPhone builds open the TERON sign-in screen at launch. `설정 → SOMA 로그인` also opens it. Guests may continue with local records. Login proofs and installation UUIDs stay in the running process. Settings no longer exposes database addresses, keys or legacy accounts.

- Both hosts can read dates and summaries under `SOMA 계정 관리 → SOMA 기록 보기`. The authenticated `soma-teron/v1/records/list` request sends a kind and optional UUID cursor, `summary=true` and `limit=10`. The client rejects unexpected owners and cursors and leaves the local database unchanged.
- Open `설정 → SOMA 계정 관리 → 보관함` to view foods, workout routines and meal templates saved to the account. Android and iOS share the same [read-only browser](docs/SOMA_ACCOUNT.md). It loads ten items at a time on demand and never copies them into the device's food, workout or meal tables.
- Android can upload explicitly selected workouts, meals and weights. The first confirmation binds the current source to that SOMA account. Subsequent account or source mismatches block uploads. GPS tracks and free notes stay on the device. A server conflict stops the upload for review.
- File transfers retain original workout IDs across exports. CSV imports normalize FLEEK session instants. Health Connect checks both the source ID and matching times inside the same Room transaction. Conflicting measurements require review and leave existing values intact.
- Legacy stores are retained for compatibility. Their user IDs and credentials are independent of SOMA. Review [migration boundaries](supabase/README.md) before changing a legacy schema.

## PRIC product lookup

Android `식단 → 제품 검색 · 등록` reads public products and seller offers. The read-only gateway at `/functions/v1/soma-pric/v1/catalog/` accepts `products`, `offers`, `brands`, `menus`, `restaurants` and `restaurant` requests without login credentials. A PX offer preserves its seller ID and displayed source in `source_reference.pric_offer`. Only verified catalog variants can create product links. Users confirm the package and nutrient values from the product label.

## Configuration

The public SOMA project reference is included by default. To select another environment set `TERON_SOMA_PROJECT_REF` at build time. For isolated Android debug fixtures use `-PteronLocalDevelopment=true`. The unsigned iPhone build in `scripts/ios/package-device-ipa.sh` validates the configured public reference in the packaged Info.plist. Keep optional build values in ignored local properties or environment variables.

```properties
MAPS_API_KEY=your-google-maps-android-key
FITNESS_SURFACE=personal
```

`MAPS_API_KEY` is optional for route rendering and must be restricted to the package and signing certificate used by the selected variant. An unknown app surface fails closed to the commercial policy.

## QA and release signing

Debug signing is machine-specific. QA/release variants require external signing configuration. The relevant ignored values are:

```properties
FITNESS_QA_STORE_FILE=path-to-qa-keystore
FITNESS_QA_STORE_PASSWORD=use-the-keystore-password
FITNESS_QA_KEY_ALIAS=fitness-qa
FITNESS_QA_KEY_PASSWORD=use-the-key-password
FITNESS_RELEASE_STORE_FILE=path-to-release-keystore
FITNESS_RELEASE_STORE_PASSWORD=use-the-keystore-password
FITNESS_RELEASE_KEY_ALIAS=release-alias
FITNESS_RELEASE_KEY_PASSWORD=use-the-key-password
```

Build commands:

```powershell
.\gradlew.bat assembleQa
.\gradlew.bat assembleRelease
```

An update keeps app data only when the installed APK and the new APK have compatible signing certificates. Back up first, then use a matching QA/release key and `adb install -r`. Release signing and device data-preservation gates are not verified by the current local build results.

## Data protection and recovery

Legacy sessions use separate Android Keystore entries. The explicit `fitness-os.local-backup` JSON format is versioned, size-limited, transactionally restored, and reconciles catalog and route duplicates. Keep backup files private and out of version control.

## Project documentation

- [Project Intro](docs/Project_Intro.md)
- [Project Detail](docs/Project_Detail.md)
- [Android and iOS development standard](docs/architecture/ANDROID_IOS_DEVELOPMENT.md)
- [Refactoring and data compatibility rules](docs/FitnessApp_정돈_리팩터링_규칙.md)
- [Supabase migration boundaries](supabase/README.md)
- [Fitness Record Contract v1](https://github.com/Yeon-sik/Personal-OS/blob/main/docs/FITNESS_RECORD_CONTRACT_V1.md)
- [Fitness Summary Projection v2](docs/FITNESS_SUMMARY_PROJECTION_V2.md)
- [External reference nutrition contract](contracts/fitness-external-reference.v1.md)
- [Release readiness gates](https://github.com/Yeon-sik/Personal-OS/blob/main/docs/RELEASE_READINESS.md)
