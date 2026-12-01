package com.ahmed.yawmiyati

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Loads the folder produced by the Windows implementation (fake data) as the remote and merges into an Android DB. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InteropTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun winRemote(): MemRemote {
        val r = MemRemote()
        val dir = File(javaClass.classLoader!!.getResource("winremote/manifest.json")!!.toURI()).parentFile!!
        dir.listFiles()!!.sortedBy { it.name }.forEach { r.put(it.name, it.readBytes()) }
        return r
    }

    @Test fun uidDerivationMatchesWindows() {
        assertEquals("8c833c74029e26ce4645f008d828d336", Uid.forEntry(1795952001147L, "يومياتي"))
        assertEquals("380645b749061143d0427ef42ec50dc5", Uid.forEntry(1764416001147L, "يومياتي"))
        assertEquals("9cda10315fcca161fa5ee3c398cbebb6", Uid.forJournal("يومياتي"))
        assertEquals("18025dedef2f07e7a8165a892afd2575", Uid.forJournal("سفر"))
    }

    @Test fun windowsHashesVerify() {
        val r = winRemote(); val st = SyncTest()
        val dev = st.Dev("hv", MemRemote()); val eng = MergeEngine(ctx, dev.store, r, false, { }, dev.pr, dev.dir)
        val man = Manifest.parse(String(r.files["manifest.json"]!!))
        var checked = 0
        for ((uid, me) in man.entries) {
            val txt = String(r.files["entries__$uid.json"]!!, Charsets.UTF_8)
            if (me.d) { assertEquals("T", me.h); assertEquals("T", tombHash(uid)); assertEquals(1, JSONObject(txt).getInt("d")); continue }
            val le = eng.parseEntry(uid, txt)
            assertEquals("hash of $uid", me.h, entryHash(le))
            assertEquals("u of $uid", me.u, le.u)
            assertEquals("re-serialised file of $uid", txt, entryJson(le, true))   // byte-exact round trip
            checked++
        }
        assertEquals(5, checked)
        assertEquals(70L, man.media["c414cd0e204de974f73753c7e28d7638e7b3691bb8b1a2bab6b25bb7fed7ce77"])
        assertEquals("c414cd0e204de974f73753c7e28d7638e7b3691bb8b1a2bab6b25bb7fed7ce77", Uid.hex(java.security.MessageDigest.getInstance("SHA-256").digest(r.files["media__c414cd0e204de974f73753c7e28d7638e7b3691bb8b1a2bab6b25bb7fed7ce77.bin"]!!)))
    }

    @Test fun mergeWindowsRemoteNoLossNoDuplicates() {
        val r = winRemote(); val st = SyncTest(); val dev = st.Dev("iw", r)
        val before = r.files.toMap()
        val man0 = Manifest.parse(String(r.files["manifest.json"]!!))
        val liveRemote = man0.entries.filter { !it.value.d }.keys
        // local legacy rows (uids derived like a v4 upgrade): one equals a Windows entry's identity but was edited here, one is local only,
        // and one carries the uid of a Windows tombstone with an older u.
        val db = dev.store.writableDatabase
        val j = dev.jid
        val id1 = dev.store.addFull(j, "يوم هادي", "A side local edit", "b:46:50", 1795952001147L, true)
        db.execSQL("UPDATE entries SET uid=?, u=? WHERE id=?", arrayOf(Uid.forEntry(1795952001147L, "يومياتي"), 1795959890000L, id1))
        val id2 = dev.store.addFull(j, "local only", "mine", "", 1795000000000L, false)
        val id3 = dev.store.addFull(j, "dies remotely", "x", "", 1795000100000L, false)
        db.execSQL("UPDATE entries SET uid=?, u=? WHERE id=?", arrayOf("545d8ea9d848d1b2fde7e9be0fe6bf7e", 1795959800000L, id3))
        assertEquals("ok", dev.sync())
        val rows = dev.store.syncRows()
        val uids = rows.map { it.uid }
        assertEquals("no duplicate uids", uids.size, uids.toSet().size)
        for (u in liveRemote) assertTrue("remote entry $u present", u in uids)
        assertFalse("tombstoned entry removed", "545d8ea9d848d1b2fde7e9be0fe6bf7e" in uids)
        assertTrue("local-only entry kept", rows.any { it.title == "local only" })
        // 8c83 was edited on both sides: larger u (Windows, ...897498) keeps the uid, local version saved as conflict copy
        val keep = rows.first { it.uid == "8c833c74029e26ce4645f008d828d336" }
        assertEquals("B side edit", keep.body)
        val copies = rows.filter { it.conflictOf == "8c833c74029e26ce4645f008d828d336" && it.uid != "3a1f7e6f0ef5bca752a43f923d461753" }
        assertEquals(1, copies.size); assertTrue(copies[0].tags.contains("conflict")); assertTrue(copies[0].title.startsWith("[conflict] "))
        assertEquals("A side local edit", copies[0].body)
        // the Windows conflict copy arrived as an ordinary entry with its conflictOf intact
        val wc = rows.first { it.uid == "3a1f7e6f0ef5bca752a43f923d461753" }
        assertEquals("8c833c74029e26ce4645f008d828d336", wc.conflictOf); assertTrue(wc.tags.contains("conflict"))
        // media pulled, with the same sha
        assertTrue(rows.any { it.media.any { m -> m.sha == "c414cd0e204de974f73753c7e28d7638e7b3691bb8b1a2bab6b25bb7fed7ce77" && File(m.path).length() == 70L } })
        // safety zip exists (first merge + delete)
        assertTrue(File(dev.dir, "safety").listFiles()!!.isNotEmpty())
        // remote after: Windows files untouched byte for byte, tombstone still T/d=1, our additions present, manifest verifies
        for ((n, b) in before) if (n.startsWith("entries__") || n.startsWith("media__")) assertArrayEquals("untouched $n", b, r.files[n])
        val man1 = Manifest.parse(String(r.files["manifest.json"]!!))
        assertEquals(man0.rev + 1, man1.rev)
        assertTrue(man1.entries["545d8ea9d848d1b2fde7e9be0fe6bf7e"]!!.d); assertEquals("T", man1.entries["545d8ea9d848d1b2fde7e9be0fe6bf7e"]!!.h)
        val eng = MergeEngine(ctx, dev.store, r, false, { }, dev.pr, dev.dir)
        for ((uid, me) in man1.entries) if (!me.d) assertEquals(me.h, entryHash(eng.parseEntry(uid, String(r.files["entries__$uid.json"]!!))))
        assertEquals(rows.size + 0, man1.entries.count { !it.value.d })
        val js = JSONObject(String(r.files["journals.json"]!!)).getJSONArray("journals")
        val ju = (0 until js.length()).map { js.getJSONObject(it).getString("uid") }
        assertTrue("9cda10315fcca161fa5ee3c398cbebb6" in ju); assertTrue("18025dedef2f07e7a8165a892afd2575" in ju); assertEquals(ju.size, ju.toSet().size)
        // second run is idle and moves nothing
        assertEquals("idle", dev.sync()); assertEquals(0L, dev.last!!.pushedBytes + dev.last!!.pulledBytes)
        // Windows settings key survived the merge
        assertTrue(JSONObject(String(r.files["settings.json"]!!)).getJSONObject("prefs").has("habits"))
    }
}
