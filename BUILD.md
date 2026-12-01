# Thabat / ثبات - Android app

Kotlin + Jetpack Compose journal app, one Gradle module (`app`). Package `com.ahmed.yawmiyati`.

## Requirements
- JDK 17
- Android SDK: platform 34, build-tools 34.0.0
- Gradle 8.7 or newer. No Gradle wrapper is included, so either use a `gradle` on your PATH or run `gradle wrapper` once to generate one.

## Build
Point Gradle at your SDK. Either set `ANDROID_HOME`, or create `local.properties` in this folder:
```
sdk.dir=/path/to/Android/Sdk
```
Debug APK:
```
gradle :app:assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

Unit tests (Robolectric, no device or emulator needed):
```
gradle :app:testDebugUnitTest
```
They cover the merge-sync format against a mock remote, the two-writer lease, upgrade safety on a damaged remote, export and transfer.

## Release build and signing
`app/build.gradle.kts` reads a `keystore.properties` file from a fixed path:
`/home/sandbox/android-build/keystore/keystore.properties`, with the keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

No keystore and no password is in this zip. To build a release yourself:
1. Create or reuse your keystore (`keytool -genkeypair -v -keystore my.jks -alias mykey -keyalg RSA -keysize 2048 -validity 10000`).
2. Put a `keystore.properties` at that path, or edit the path in `app/build.gradle.kts` to point at yours.
3. `gradle :app:assembleRelease`

The release build must be signed with the same key as the installed app, otherwise Android refuses to install it over the existing copy.

## Where things are
- `app/src/main/java/com/ahmed/yawmiyati/` all Kotlin sources, one file per area: `Screens.kt` (list, calendar, drawer), `Editor.kt` (entry editor), `Stats.kt`, `Thabat.kt` (streak counters), `Settings.kt`, `Sync.kt` and `Merge.kt` (Drive backup and merge sync), `Store.kt` (SQLite), `Transfer.kt` (import/export, PDF), `Onboarding.kt`, `Widgets.kt`, `Remind.kt`.
- `app/src/main/res/font/` IBM Plex Sans Arabic, Regular and Bold. OFL 1.1, see `THIRD-PARTY-LICENSES/`.
- `app/src/test/java/` Robolectric tests. `app/src/test/resources/winremote/` is a mock remote (sample entries only) used by the interop tests.

## Docs in this zip
- `SYNC-SPEC.md` the merge-sync format shared with the Windows app. Read it before changing `Merge.kt`.
- `SYNC-ADDENDUM-lease.md` the single-writer lease on top of that format.
- `THIRD-PARTY-LICENSES/OFL-IBMPlexSansArabic.txt` font license.

## Status, honestly
Version 1.8.2, versionCode 34. The sync, lease and upgrade-safety code is covered by unit tests against a mock remote, but no UI test exists and none of this has been run on a physical phone in this workspace. Treat device behaviour as unverified until you install it.
