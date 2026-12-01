# Thabat merge sync, format v1 (Windows + Android must match exactly)

Goal: nothing lost, nothing overwritten, nothing deleted without a safety copy. Only changed entries and missing media move over the network. Everything lives in Drive `appDataFolder` (scope drive.appdata). All text files are UTF-8 JSON.

## 0. Why a new key
Local integer ids collide: two devices that create entries offline both pick "max id + 1". So every entry and journal gets a global `uid` (string). Local int ids stay local and are never sent.
- New entry or journal: `uid` = 16 random bytes as 32 lowercase hex chars.
- Legacy rows (no uid yet, created before this feature): `uid` = first 32 hex chars of SHA-256 of the UTF-8 string
  - entry: `"e|" + created_ms + "|" + journalName.lower()`
  - journal: `"j|" + name.lower()`
  Both devices derive the same uid for the same legacy row, so the first merge matches them up instead of duplicating. Store the uid permanently on the row after deriving it (Android: new column `uid TEXT` on entries and journals, DB user_version 5. Windows: field `uid`).
- Renaming a journal keeps its uid.

## 1. Files in appDataFolder
```
manifest.json            index of everything (the commit point, written last)
journals.json            all journals
settings.json            synced prefs with per-key timestamps   (NOT the legacy settings.json inside the zip)
entries/<uid>.json       one file per entry (including tombstones)
media/<sha256>.bin       media bytes, content addressed, uploaded once
yawmiyati-backup.zip     LEGACY full backup. Never written by new code, kept for restore. If no manifest.json exists but this zip does, the first sync reads it as the remote snapshot (see 6).
```
Drive filenames are the paths above flattened with `__`: `entries__<uid>.json`, `media__<sha256>.bin` (appDataFolder has no real folders in the simple API). Cache the Drive fileId per name locally.

## 2. JSON shapes
manifest.json
```
{ "schema":1, "rev":<int, +1 on every write>, "updated":<ms>, "device":"<deviceId of last writer>",
  "entries":  { "<uid>": { "u":<updated ms>, "h":"<hash>", "d":<0|1 tombstone> } },
  "journals": { "hash":"<sha1 of journals.json>", "u":<ms> },
  "settings": { "hash":"<sha1 of settings.json>", "u":<ms> },
  "media":    { "<sha256>": <size bytes> } }
```
entries/<uid>.json
```
{ "uid":"..", "j":"<journal uid>", "title":"..", "body":"..", "spans":"<same span string as the Android DB>",
  "created":<ms>, "u":<updated ms>, "fav":0|1, "arch":0|1, "trash":0|1, "place":"<as stored>",
  "tags":["a","b"], "media":[{"sha":"<sha256>","name":"..","kind":"photo|video|audio|pdf|file","size":<n>}],
  "conflictOf":"<uid or empty>", "d":0|1 }
```
Tombstone: `{ "uid":"..", "u":<delete ms>, "d":1 }` and nothing else. `trash` (app Trash, recoverable) is NOT a tombstone. A tombstone is created only by a permanent delete (Empty trash, delete forever).
`hash` of an entry = hex SHA-1 of the entry JSON serialised with keys in the order above, no spaces, `u` excluded. So two sides with identical content have identical hashes whatever the timestamps.
journals.json: `{"journals":[{"uid":"..","name":"..","color":<int ARGB as in DB>,"sort":<int>,"u":<ms>,"d":0|1}]}`
settings.json: `{"prefs":{"<key>":{"t":"<type letter as in legacy settings.json>","v":<value>,"u":<ms>}}}`. Only synced keys: everything the legacy backup syncs EXCEPT `pin`, `bio`, `locked`, `place_asked`, and keys starting with `last_`, `pend_`, `web_`.

`updated` (`u`) rules: set to the current wall clock ms on EVERY change to an entry (text, fav, archive, trash, tags, media, journal move, date). If the new value is not greater than the previous `u`, use previous + 1. Journals and settings keys the same.

## 3. Local sync state (per device, never uploaded)
`base`: map uid to the `h` (hash) that this device last saw synced, plus `baseManifestModified` (Drive modifiedTime of manifest.json last seen) and `baseRev`. `tombs`: local table of permanently deleted uids with `u`. Android: new tables `sync_base(uid, hash)` and `sync_tomb(uid, deleted_at)`. Windows: `S.syncBase`, `S.tombs` in the local state file.

## 4. Sync algorithm
1. Idle check: GET the manifest file metadata (fields=id,modifiedTime,md5Checksum). If equal to `baseManifestModified` AND nothing changed locally (no row whose hash differs from `base`, no new tomb): done. Cost: under 1 KB.
2. Download manifest.json (about 70 bytes per entry; 2,000 entries = about 140 KB).
3. Safety backup (once per sync, only if step 5 will overwrite or delete something locally, and always before the very first merge on a device): write a zip with the legacy layout (settings.json + the SQLite db; media files are not copied because sync never deletes media) to local app storage `safety/<yyyyMMdd-HHmmss>-before-merge.zip`; keep the newest 5.
4. Compute per uid. `L` = local current hash (or absent), `R` = remote manifest hash (or absent), `B` = base hash (or absent). Tombstones count as a state with their `u`.
   - L == R: nothing. Update base.
   - L == B, R != B (only remote changed): apply remote (download entry file, upsert). If R is a tombstone: apply the delete locally (already safety-backed-up).
   - R == B, L != B (only local changed): upload. If L is a local tomb: upload a tombstone.
   - L != B and R != B and L != R (both changed since last sync):
       * both live entries: the one with the larger `u` keeps the uid. The other is saved as a NEW entry (new random uid, `conflictOf` = original uid, title prefixed with "[conflict] " / "[تعارض] " by language, tag `conflict` added, same journal, same created). Both get uploaded. Nothing is dropped.
       * one side tombstone, other side live edit: compare the tombstone `u` with the edit `u`. Tombstone newer than the edit: apply delete (safety backup already taken). Edit newer or equal: the edit wins and the uid is resurrected (upload live entry over the tombstone).
   - Only on one side and B absent: new entry, copy to the other side.
   - Exists on one side only and B present (other side lost it): if the missing side is local with a tomb, treat as local tombstone. If missing locally WITHOUT a tomb (should not happen, e.g. DB restored from an old backup), treat as "only remote has it" and re-download it. Never delete remote because a local row is missing.
5. Journals and settings: merge by uid / by key, larger `u` wins, tombstoned journal (`d`=1) only applied if no live entry references it (otherwise un-delete). Entry `j` pointing to an unknown journal uid: create a journal named "Imported" locally.
6. Media: for every media sha in changed entries: if remote `media` lacks it, upload `media__<sha>.bin` first (resumable upload above 5 MB). On pull, download only the shas the local device lacks. Hash is SHA-256 of the file bytes; local file name is `<sha>.<ext>` or whatever the app uses, as long as the hash matches. Never delete remote media files in v1 (no garbage collection).
7. Commit: upload all changed entry files first, then journals.json and settings.json if changed, then manifest.json LAST with `rev = remoteRev + 1`. Before writing the manifest, re-read its metadata. If its modifiedTime changed since step 1, another device committed: go back to step 2 (max 3 retries, then fail quietly and retry on the next cycle). Entry files are safe to leave behind, they are overwritten by uid.
8. After commit: set `base` for every uid to its synced hash, save `baseManifestModified` (re-read after upload) and `baseRev`. Clear synced tombs older than 30 days only if the tombstone is already in the manifest.

## 5. What triggers sync
Android and Windows: app start, 60 s after the last local change, every 10 min while open, manual button. Same as today.

## 6. Legacy migration and restore
- Restore stays: "Restore from Drive backup" and the first-run wizard still read `yawmiyati-backup.zip` (settings.json + db + media/) exactly as now.
- If `manifest.json` does not exist: if `yawmiyati-backup.zip` exists, import it into a temp structure, derive uids (section 0) and treat it as the remote snapshot in step 4 (so a phone and a laptop that both have the old data merge, not duplicate). Then write the new format. Leave the legacy zip untouched.
- If neither exists: write everything from local (first device).
- Local data restored from a legacy zip gets uids derived as in section 0.

## 7. Sizes (typical)
- Idle check: under 1 KB. One new text entry: about 2 KB entry file + manifest download/upload (140 KB at 2,000 entries). A photo: its bytes once (e.g. 1.5 MB), never again. First full sync of a big library: the old zip size.
- If the manifest becomes a problem, v2 will shard it. Not needed below about 20,000 entries.

## 8. Tests both sides must pass (use fake data only)
1. Both edited different entries offline, then sync: both edits on both sides.
2. Same entry edited on both: larger `u` keeps the uid, the other appears as a `[conflict]` entry, nothing lost.
3. Delete on one side, edit on the other: edit newer than tombstone keeps the entry, tombstone newer deletes it (safety zip exists).
4. Two entries created offline on both sides with the same local int id: both survive, different uids.
5. 30 MB media file: uploaded once, second sync transfers 0 media bytes.
6. Legacy zip on Drive + data on both devices: no duplicates after the first merge.
