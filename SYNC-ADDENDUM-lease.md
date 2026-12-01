# SYNC-SPEC v1, addendum A1: single-writer commit (lease) + Windows guards

Status: required for both platforms in 1.8.2. Prototyped and tested on the mock only. Not shipped, not uploaded.

## A1.1 Why this exists

Step 7 of the main spec ("before writing the manifest, re-read its metadata; if modifiedTime changed, go back to step 2") is a client-side check. It is not an atomic commit. Two writers can both read the same manifest revision, both pass the check, and both write. Then the last write wins on `manifest.json` and on `entries/<uid>.json`, which means:

- two `manifest.json` files exist (Drive allows duplicate names), one of them orphaned;
- an entry file can exist on Drive without being indexed by the authoritative manifest;
- an edit to the same entry on both devices can be lost completely.

Measured on the mock with the real Windows code and an independent writer (forced interleaving: both writers held at the pre-commit check, then released):

| before the lease | result |
| --- | --- |
| distinct new entries | 2 manifests; the newest indexed only the second writer's entry; the first writer's entry file was orphaned; that writer then reported "Everything is in sync" while missing the other device's entry |
| same entry edited on both | one edit gone from the remote and from both devices; the other edit duplicated as its own conflict copy |

Six unforced races (both writers started at the same instant, no forced interleaving) were clean, so the window is narrow (one or two round trips between the pre-commit check and the manifest write). It is still a state the Drive API permits, and when it happens the app reports success.

## A1.2 The lease

One writer at a time may run steps 2 to 7 (read remote, merge, write entry files, journals, settings, manifest).

File: `lock__<token>.json` in `appDataFolder`, `token` = 32 random lowercase hex chars.
Content: `{"token":"<token>","device":"<deviceId>","at":<ms>,"exp":<ms>}`

### Acquire
1. Run the cheap idle check (main spec step 1) first. If nothing changed locally and the remote manifest is unchanged, stop. No lock is taken, so idle syncs still cost one metadata call.
2. `token` = new 32-hex random. Create `lock__<token>.json` with `exp = now + 300000` (TTL 300 s).
3. Wait 300 ms (settle).
4. List `appDataFolder` with `fields=files(id,name,modifiedTime,size)`.
5. Live locks = files whose name starts with `lock__` and whose `modifiedTime + TTL > now`.
6. Winner = the live lock with the smallest `modifiedTime`; tie broken by `name` ascending.
7. If the winner is not our token: delete our own lock file and return **busy**. Write nothing else, show no error.
8. If we won: delete every stale lock (`modifiedTime + TTL <= now`), then run the merge from step 2.
9. In a `finally`, delete our lock file. If the merge takes longer than 90 s (big media), rewrite `lock__<token>.json` with a fresh `exp` every 90 s so the TTL never expires under us.

### Rules
- Nothing may be written to `entries__*.json`, `journals.json`, `settings.json` or `manifest.json` before the lock is won.
- On **busy**: no error, no toast that implies failure. Message: "Another device is syncing right now, will retry." Schedule one retry in 20-40 s, and let the normal 10-minute cycle cover it. Never report "Everything is in sync" for a busy sync.
- A crashed writer leaves a lock that dies on its own after the TTL; the next winner deletes it.
- Media uploads are content-addressed and idempotent, so they may stay inside the lease without extra risk.

### Residual risk
Drive listings are not formally linearizable. Two writers could both create a lock and each see only its own. The 300 ms settle makes this unlikely, and guard G2 below catches the case where it still happens (the writer that ends up not authoritative retries instead of reporting success).

## A1.3 Windows guards (keep these with or without the lease)

G1. `drive:fput` must return the metadata of the file it actually wrote (the upload response body), not the result of a name lookup. A name lookup ordered by `modifiedTime desc` can return another writer's file and then `baseMan` points at a file this device never wrote.
G2. After writing `manifest.json`, re-read the authoritative manifest metadata by name. If its id is not the file just written, do not report success: go back to step 2 (the existing 3-attempt bound applies), then report "incomplete, will retry" instead of success.
G3. After a successful commit, list all `manifest.json` files and delete the ones older than the file just written. Only the lease holder may do this.
G4. Settings must show busy / incomplete honestly; never show "Everything is in sync" for either.

## A1.4 Why the guards alone are not enough (measured)

Windows-only guards G1-G3, no lease, same forced interleaving:

- the duplicate manifest was cleaned up (1 file), but the surviving manifest was the second writer's and did not index the first writer's entry;
- both devices then reported "up to date" (each was comparing against a `modifiedTime` it had itself written or read), and three further sync rounds did not converge. The orphaned entry stayed orphaned.

Without any guard the same race repaired itself after one extra sync round. So the guards alone turn a temporary divergence into a permanent one. They must not ship without the lease.

## A1.5 Android side (same change, same names)

- Same lease file name, token length, TTL, settle time, winner rule and busy behaviour.
- Android must also read back the metadata of the file it wrote (not a name lookup) for its `baseMan`.
- Android must not report success on busy, and must retry once shortly after.
- Android's local `sync_base` bookkeeping is unchanged.

## A1.6 Test evidence (mock only, fake data)

After the lease was added to both writers, the same forced interleaving:

- one `manifest.json`, one entry file, no orphan files, no leftover lock files;
- the losing writer returned busy and wrote nothing;
- after one resync round both entries were on both devices and in the manifest;
- same entry edited on both: both versions present on both devices, the loser's version kept as a `[تعارض]` / `[conflict]` copy, both bodies present on the remote, one manifest, no leftover locks.
- Android-export interop (t16) still passes with the lease: conflict copies, tombstone-vs-edit, and an idle second sync with zero bytes.

## A1.7 Implementation note

Prototype: `/tmp/appfix` (lease + G1-G3), `/tmp/appguard` (G1-G3 only), test scripts `/tmp/t20.js` (before), `/tmp/t22.js` (lease), `/tmp/t23.js` (guards only), fake remote `/tmp/mockc.js`, second writer `/tmp/andw.js`. The prototype used a 90 s TTL with no renewal because test syncs finish in seconds; production should use 300 s with renewal as in A1.2.
