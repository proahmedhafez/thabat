# Thabat · ثبات

A private journal app for Android, built Arabic-first. Your writing stays on your phone, and if you link Google Drive it backs up to your own hidden app folder. No account, no analytics, no server of ours.

Thabat is Arabic for "steadiness": the app is built around writing a little every day and watching that habit hold.

| Home, Arabic | Home, English |
|---|---|
| ![Home in Arabic](docs/screenshots/01-home-ar.png) | ![Home in English](docs/screenshots/02-home-en.png) |

| Editor | Statistics |
|---|---|
| ![Editor](docs/screenshots/03-editor-ar.png) | ![Statistics](docs/screenshots/04-stats-ar.png) |

| Steadiness (ثبات) | First-run tour |
|---|---|
| ![Steadiness](docs/screenshots/05-thabat-ar.png) | ![Tour](docs/screenshots/06-tour-ar.png) |

| Settings | Sync, on a phone |
|---|---|
| ![Settings](docs/screenshots/07-settings-ar.png) | ![Sync screen](docs/screenshots/08-sync-real-device.jpg) |

## What it does

**Writing**
- One entry per moment, with a title and a body that supports bold, italic, headings, code and lists.
- Journals with their own colours, a calendar view of everything you wrote, full-text search, tags, favourites, archive, and a trash with undo.
- Photos, audio recordings and imported files attached to entries.

**Seeing the habit**
- Statistics: entries per day, week and year, longest streaks, longest gaps, and a map of what you wrote on this day in past years.
- ثبات: counters for the habits you care about, with an optional daily reminder.
- A home-screen widget for quick capture.

**Getting your data out**
- Export everything to a zip: JSON, the original media, and Markdown.
- Import from a previous export, including one made by the Windows app.
- Export a single journal or one entry to PDF.

**Privacy**
- PIN lock, with optional biometric unlock. The PIN is stored only as a hash.
- An optional privacy blur over the entry list.
- Nothing leaves the device unless you link Drive.

**Reading it comfortably**
- Arabic-first right-to-left layout, with one tap to switch the whole app to English and back.
- Light and dark themes, IBM Plex Sans Arabic throughout.

## Sync and backup

Two ways, both optional and both to your own Google Drive app folder:

- **Backup**: one zip of everything, written to a hidden folder only this app can see.
- **Merge sync**: incremental. Each entry is stored as its own small file with a content hash, and a manifest records what exists. A sync uploads and downloads only what changed since the last one, which keeps it cheap on a capped connection and safe with two devices.

Two devices writing at once would corrupt the manifest, so a single-writer lease guards it: a device takes a short lock, checks it won the race, and the loser backs off and retries. An older client with no lease cannot be trusted to respect that, which is why both devices should run the same version.

A remote damaged by an older build is repaired on the next sync: duplicate manifests are read and merged, entry files no manifest indexes are adopted, and only then are the redundant duplicates removed.

## Status, honestly

Version 1.8.2, versionCode 34. Not on Google Play.

- Sync, the writer lease and the upgrade repair are covered by unit tests against a mock remote, including a Windows client model, plus interop tests against a sample remote produced by the Windows app.
- There are no automated UI tests. Screens were checked by rendering them from the app code; behaviour on a real phone is only partly verified.
- Screenshots 01 to 07 above are rendered from the app's own Compose screens with sample entries, at 411 by 891 dp. Screenshot 08 is a real capture from a phone.
- The Android app's Drive access uses its own OAuth client, so its hidden Drive folder is separate from the Windows app's.

## Build

See [BUILD.md](BUILD.md). You need JDK 17, Android SDK 34 and Gradle 8.7 or newer. Debug builds need no keystore; release builds need your own.

## Privacy

The journal lives in a private SQLite database inside the app's own storage, plus a media folder beside it. There is no telemetry and no network call except the Google Drive one you turn on yourself. The PIN is hashed, and it is deliberately never synced.

## License

Source code: all rights reserved, private repository.

Bundled fonts: IBM Plex Sans Arabic (Regular and Bold), copyright 2019 IBM Corp., licensed under the SIL Open Font License 1.1. The full license is in [THIRD-PARTY-LICENSES/OFL-IBMPlexSansArabic.txt](THIRD-PARTY-LICENSES/OFL-IBMPlexSansArabic.txt).
