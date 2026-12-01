package com.ahmed.yawmiyati

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MemRemote : Remote {
    val files = HashMap<String, ByteArray>(); val mt = HashMap<String, Int>(); var clock = 0
    private val real = HashMap<String, Long>()
    override fun meta(name: String): Pair<String, String>? = if (files.containsKey(name)) (mt[name].toString() to name) else null
    override fun get(name: String): ByteArray? = files[name]
    override fun put(name: String, data: ByteArray, mime: String) { files[name] = data; mt[name] = ++clock; real[name] = System.currentTimeMillis() }
    override fun putMeta(name: String, data: ByteArray, mime: String): Pair<String, String>? { put(name, data, mime); return meta(name) }
    override fun getById(id: String): ByteArray? = files[id]
    override fun deleteById(id: String): Boolean = delete(id)
    override fun list(prefix: String): List<RemoteFile> =
        files.keys.filter { it.startsWith(prefix) }.map { RemoteFile(it, it, real[it] ?: 0L) }.sortedByDescending { it.modified }
    override fun delete(name: String): Boolean { real.remove(name); mt.remove(name); return files.remove(name) != null }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SyncTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    inner class Dev(val name: String, val remote: Remote, seed: File? = null) {
        val dir = File(ctx.filesDir, name).apply { mkdirs() }
        init { if (seed != null) seed.copyTo(File(dir, "$name.db"), true) }
        val pr = ctx.getSharedPreferences("p_$name", Context.MODE_PRIVATE)
        val store = Store(ctx, File(dir, "$name.db").path)
        val jid get() = store.journals().first().id
        var last: MergeEngine? = null
        fun sync(): String { val e = MergeEngine(ctx, store, remote, true, { }, pr, dir); last = e; return e.run() }
        fun add(title: String, created: Long = System.currentTimeMillis()): Long { val id = store.insertEntry(jid, created); store.updateEntry(id, title, "body $title", ""); return id }
        fun titles() = store.entries(null, false).map { it.title }.sorted()
        fun tick() = Thread.sleep(5)
    }

    @Test fun t1_differentEntriesOffline() {
        val r = MemRemote(); val a = Dev("a1", r); val b = Dev("b1", r)
        a.add("seed"); assertEquals("ok", a.sync()); b.sync()
        assertEquals(listOf("seed"), b.titles())
        val ea = a.store.entries(null, false)[0].id
        a.tick(); a.store.updateEntry(ea, "seed A", "x", "")
        b.add("only B")
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("only B", "seed A"), a.titles()); assertEquals(a.titles(), b.titles())
    }

    @Test fun t2_sameEntryBothSides_conflictCopy() {
        val r = MemRemote(); val a = Dev("a2", r); val b = Dev("b2", r)
        a.add("orig"); a.sync(); b.sync()
        a.tick(); a.store.updateEntry(a.store.entries(null, false)[0].id, "edit A", "A", "")
        b.tick(); b.store.updateEntry(b.store.entries(null, false)[0].id, "edit B", "B", "")
        a.sync(); b.sync(); a.sync()
        val ta = a.titles(); println("T2 " + ta)
        assertEquals(2, ta.size); assertTrue(ta.any { it == "edit B" }); assertTrue(ta.any { it.startsWith("[conflict] ") && it.endsWith("edit A") })
        assertEquals(ta, b.titles())
        val copy = a.store.syncRows().first { it.conflictOf.isNotEmpty() || it.title.startsWith("[conflict]") }
        assertTrue(copy.tags.contains("conflict"))
    }

    @Test fun t3_deleteVsEdit() {
        // edit newer than tombstone keeps the entry
        var r = MemRemote(); var a = Dev("a3", r); var b = Dev("b3", r)
        a.add("keep me"); a.sync(); b.sync()
        a.store.purge(a.store.entries(null, false)[0].id); a.tick()
        b.tick(); b.store.updateEntry(b.store.entries(null, false)[0].id, "edited later", "z", "")
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("edited later"), b.titles()); assertEquals(listOf("edited later"), a.titles())
        // tombstone newer than edit deletes, and a safety zip exists
        r = MemRemote(); a = Dev("a3b", r); b = Dev("b3b", r)
        a.add("drop me"); a.sync(); b.sync()
        b.tick(); b.store.updateEntry(b.store.entries(null, false)[0].id, "edited early", "z", "")
        a.tick(); a.store.purge(a.store.entries(null, false)[0].id)
        a.sync(); b.sync()
        assertTrue(b.titles().isEmpty())
        assertTrue(File(b.dir, "safety").listFiles()!!.any { it.name.endsWith("-before-merge.zip") })
    }

    @Test fun t4_sameLocalIdDifferentUids() {
        val r = MemRemote(); val a = Dev("a4", r); val b = Dev("b4", r)
        val ia = a.add("from A", 1000L); val ib = b.add("from B", 2000L)
        assertEquals(ia, ib)
        assertNotEquals(a.store.entry(ia)!!.uid, b.store.entry(ib)!!.uid)
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("from A", "from B"), a.titles()); assertEquals(a.titles(), b.titles())
    }

    @Test fun t5_mediaOnce() {
        val r = MemRemote(); val a = Dev("a5", r); val b = Dev("b5", r)
        val id = a.add("photo")
        val f = File(a.dir, "media/big.jpg").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(30 * 1024 * 1024) { (it * 31 % 251).toByte() }) }
        a.store.addMedia(id, f.path, "image", "big.jpg")
        assertEquals("ok", a.sync()); val first = a.last!!.pushedBytes
        println("T5 first push " + first)
        assertTrue(first >= 30L * 1024 * 1024)
        assertEquals("idle", a.sync()); assertEquals(0L, a.last!!.pushedBytes)
        a.tick(); a.store.updateEntry(id, "photo edited", "b", ""); assertEquals("ok", a.sync())
        println("T5 edit push " + a.last!!.pushedBytes); assertTrue(a.last!!.pushedBytes < 4096)
        b.sync(); println("T5 pull " + b.last!!.pulledBytes); assertTrue(b.last!!.pulledBytes >= 30L * 1024 * 1024)
        b.sync(); assertEquals(0L, b.last!!.pulledBytes + b.last!!.pushedBytes)
        println("T5 text-entry sync push " + run { a.add("t"); a.sync(); a.last!!.pushedBytes } + " idle remote files " + r.files.size)
    }

    private fun legacyDb(f: File, rows: List<Triple<String, Long, String>>, media: Map<String, File> = emptyMap()) {
        val db = SQLiteDatabase.openOrCreateDatabase(f, null)
        db.execSQL("CREATE TABLE journals(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL, sort INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, journal_id INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, created INTEGER NOT NULL, edited INTEGER NOT NULL, fav INTEGER NOT NULL DEFAULT 0, deleted INTEGER NOT NULL DEFAULT 0, spans TEXT NOT NULL DEFAULT '', archived INTEGER NOT NULL DEFAULT 0, place TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE INDEX idx_entries_created ON entries(created)")
        db.execSQL("CREATE TABLE media(id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id INTEGER NOT NULL, path TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL, created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE tags(entry_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(entry_id, tag))")
        db.execSQL("CREATE TABLE IF NOT EXISTS imported(src TEXT PRIMARY KEY)")
        db.execSQL("INSERT INTO journals(name,color,sort) VALUES('يومياتي',4290000000,0),('Work',4278190335,1)")
        rows.forEachIndexed { i, (t, created, jn) ->
            db.execSQL("INSERT INTO entries(journal_id,title,body,created,edited,fav,spans,archived,place) VALUES(?,?,?,?,?,?,?,?,?)", arrayOf(if (jn == "Work") 2 else 1, t, "body of $t", created, created + 10, i % 2, "", 0, "Cairo"))
            db.execSQL("INSERT INTO tags VALUES(?,?)", arrayOf(i + 1, "tag$i"))
        }
        for ((k, v) in media) db.execSQL("INSERT INTO media(entry_id,path,kind,name,created) VALUES(1,?,?,?,5)", arrayOf(v.path, "image", k))
        db.version = 4; db.close()
    }

    @Test fun t6_legacyZipNoDuplicates() {
        val r = MemRemote()
        val tmp = File(ctx.filesDir, "lg").apply { mkdirs() }
        val lf = File(tmp, "legacy.db"); lf.delete()
        val img = File(tmp, "pic.jpg").apply { writeBytes(ByteArray(2000) { it.toByte() }) }
        val shared = listOf(Triple("one", 1000L, "يومياتي"), Triple("two", 2000L, "Work"), Triple("three", 3000L, "يومياتي"))
        legacyDb(lf, shared, mapOf("pic.jpg" to img))
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z -> z.putNextEntry(ZipEntry("db")); z.write(lf.readBytes()); z.closeEntry(); z.putNextEntry(ZipEntry("media/pic.jpg")); z.write(img.readBytes()); z.closeEntry() }
        r.put(SYNC_LEGACY, bo.toByteArray())
        val a = Dev("a6", r, lf); val b = Dev("b6", r, lf) // both phones restored from the same legacy zip
        a.add("new on A"); b.add("new on B")
        assertEquals("ok", a.sync()); assertEquals("ok", b.sync()); a.sync()
        println("T6 A " + a.titles() + " B " + b.titles())
        assertEquals(listOf("new on A", "new on B", "one", "three", "two"), a.titles()); assertEquals(a.titles(), b.titles())
        assertNotNull(r.files[SYNC_LEGACY]); assertTrue(r.files.containsKey(SYNC_MANIFEST))
    }

    @Test fun t7_migrationV4toV5KeepsEverything() {
        val f = File(ctx.filesDir, "mig.db"); f.delete()
        val img = File(ctx.filesDir, "m1.jpg").apply { writeBytes(ByteArray(500) { (it * 7).toByte() }) }
        val rows = (1..300).map { Triple("entry $it", 1_700_000_000_000L + it * 3_600_000L, if (it % 3 == 0) "Work" else "يومياتي") }
        legacyDb(f, rows, mapOf("m1.jpg" to img))
        val s = Store(ctx, f.path)
        val es = s.entries(null, false)
        assertEquals(300, es.size)
        assertEquals(5, s.readableDatabase.version)
        assertTrue(es.all { it.uid.length == 32 }); assertEquals(300, es.map { it.uid }.toSet().size)
        assertEquals(1, s.media(null).size); assertEquals(300, s.readableDatabase.rawQuery("SELECT count(*) FROM tags", null).use { it.moveToFirst(); it.getInt(0) })
        assertEquals(2, s.journals().size)
        val e5 = es.first { it.title == "entry 5" }
        assertEquals(Uid.forEntry(e5.created, "يومياتي"), e5.uid)
        assertEquals("body of entry 5", e5.body); assertEquals("Cairo", e5.place)
        s.close()
        val s2 = Store(ctx, f.path); assertEquals(es.map { it.uid }.toSet(), s2.entries(null, false).map { it.uid }.toSet()) // reopening changes nothing
    }
}
