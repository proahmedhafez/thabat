# Release notes

## 1.8.2 (versionCode 34) - not released yet

Upgrade safety and two-device sync.

- Single-writer lease on the Drive store, so two devices can never write the manifest at the same time. A device that loses the race says "another device is syncing right now" and retries on its own.
- The remote is repaired instead of trusted: every duplicate manifest.json is read and merged (newest version of an entry wins, deletions kept), entry files no manifest indexes are adopted, and redundant duplicates are removed only after the merged manifest is written and re-read. If a duplicate cannot be parsed, nothing is deleted at all.
- The "already up to date" shortcut no longer skips a remote that still has more than one manifest.
- First launch: language choice, a short tour, and Google Drive restore with a skip option.
- Margins and spacing follow one symmetry rule across both languages.
- Fixed: sync could hang when the Drive listing failed; it now fails cleanly and retries.

If you are upgrading from 1.8.1, update both the phone and the Windows app before syncing again, and take a local export on each device first.

## 1.8.1 (versionCode 33)

- Fixed a sync hang on a slow connection.

## 1.8.0 (versionCode 32)

- Merge sync v1 with the Windows app: per-entry files, content hashes, incremental upload and download.
- Google Drive backup and restore, with the sync screen in Settings.
