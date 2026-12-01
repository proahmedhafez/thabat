package com.ahmed.yawmiyati

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExportTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    @Test fun export() {
        val out = File("/tmp/export"); out.deleteRecursively(); File(out, "remote").mkdirs()
        val r = MemRemote(); val st = SyncTest()
        val a = st.Dev("xa", r); val b = st.Dev("xb", r)
        val img = File(a.dir, "media/pic.jpg").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(1500) { (it * 13).toByte() }) }
        val e1 = a.add("Morning walk", 1_700_000_000_000L); a.store.addTag(e1, "health"); a.store.addMedia(e1, img.path, "image", "pic.jpg")
        a.add("يوم جميل", 1_700_100_000_000L)
        a.add("To be deleted", 1_700_200_000_000L)
        a.add("Edited on both", 1_700_300_000_000L)
        a.sync(); b.sync()
        a.tick(); a.store.purge(a.store.entries(null, false).first { it.title == "To be deleted" }.id)
        a.tick(); a.store.updateEntry(a.store.entries(null, false).first { it.title == "Edited on both" }.id, "Edited on both (A)", "A body", "")
        b.tick(); b.store.updateEntry(b.store.entries(null, false).first { it.title == "Edited on both" }.id, "Edited on both (B)", "B body", "")
        a.sync(); b.sync(); a.sync()
        for ((n, bytes) in r.files) File(out, "remote/$n").writeBytes(bytes)
        val sb = StringBuilder("# Worked examples (Android 1.8.0)\n\n")
        sb.append("Remote folder: remote/ (Drive appDataFolder names; folder separators flattened with `__`).\n")
        sb.append("Files: manifest.json, journals.json, settings.json, entries__<uid>.json, media__<sha256>.bin.\n\n")
        sb.append("## uid derivation (legacy rows)\n")
        sb.append("entry uid = first 32 hex chars of SHA-256(UTF-8 of `e|<created_ms>|<journal name lowercased>`)\n")
        for (c in listOf(1_700_000_000_000L to "يومياتي", 1_700_100_000_000L to "Work")) {
            val src = "e|" + c.first + "|" + c.second.lowercase()
            sb.append("- input `$src` -> `${Uid.forEntry(c.first, c.second)}`\n")
        }
        sb.append("journal uid = first 32 hex of SHA-256(`j|<name lowercased>`): `j|work` -> `${Uid.forJournal("Work")}`, `j|يومياتي` -> `${Uid.forJournal("يومياتي")}`\n")
        sb.append("New rows use 16 random bytes as 32 hex.\n\n")
        sb.append("## entry hash\nhash = lowercase hex SHA-1 over the UTF-8 bytes of the entry JSON built with this exact key order and NO `u` key:\n")
        sb.append("uid, j, title, body, spans, created, fav(0/1), arch, trash, place, tags (sorted array), media (array sorted by sha: sha,name,kind,size), conflictOf, d. Compact JSON, no spaces; escapes only \\\" \\\\ \\n \\r \\t and \\u00XX for control chars; non-ASCII written raw.\n")
        sb.append("The uploaded entry file is the same string WITH `\"u\":<ms>` appended LAST (after d). media[].size is always 0 in doc and hash (real sizes only in manifest.media).\n\n")
        val rows = a.store.syncRows().sortedBy { it.created }
        for (e in rows.take(3)) {
            sb.append("### ${e.title}\nhash input:\n```\n${entryJson(e, false)}\n```\nsha1: `${entryHash(e)}`  u=${e.u}\n\n")
        }
        val tomb = a.store.tombMap().keys.firstOrNull()
        sb.append("## tombstone\nfile entries__<uid>.json = `{\"uid\":\"<uid>\",\"u\":<deleted_at_ms>,\"d\":1}`; manifest entry has d=1 and h = the literal string `T`.\n")
        if (tomb != null) sb.append("example uid `$tomb`: h `${tombHash(tomb)}`\n")
        sb.append("\n## conflict copy\nTitle prefixed `[conflict] ` (en) or `[تعارض] ` (ar), tag `conflict`, new random uid, conflictOf = original uid, same j and created, u = now.\n")
        for (e in rows.filter { it.conflictOf.isNotEmpty() }) sb.append("example: uid `${e.uid}` conflictOf `${e.conflictOf}` title `${e.title}`\n")
        sb.append("\n## journal hash (local base only)\nSHA-1 of `{\"uid\":..,\"name\":..,\"color\":..,\"sort\":..,\"d\":0}` (no u).\n\n")
        sb.append("## media\nmedia__<sha256 of file bytes>.bin, uploaded before the entry that references it, never deleted.\n")
        sb.append("\n## manifest.json (as written)\n```\n${String(r.files[SYNC_MANIFEST]!!)}\n```\n")
        sb.append("\n## Assumptions to check against the Windows side\n- tombstone h = T (matches the Windows sample)\n- journals sort = index in the ordered list\n- settings.json value format: key -> [type, value] with per-key u (see remote/settings.json)\n")
        File(out, "EXAMPLES.md").writeText(sb.toString())
    }
}
