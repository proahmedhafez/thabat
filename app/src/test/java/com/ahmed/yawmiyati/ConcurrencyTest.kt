package com.ahmed.yawmiyati

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// =============================================================================
// Internal regression check: two independent writers on ONE disposable remote.
// Mock data only: no network, no Google Drive, no real journal.
//   writer A = the Android MergeEngine (production code)
//   writer B = a model of the Windows app: identical file format and lease,
//              the algorithm of SYNC-SPEC sections 4/7 + addendum A1 implemented
//              independently (no shared merge or lease code with writer A).
// The fake Drive allows two files with the same name, exactly like the real one,
// and returns the newest by modifiedTime, exactly like the real listing does.
// =============================================================================

val DBG = java.util.Collections.synchronizedList(ArrayList<String>())

class Findings {
    val list = ArrayList<String>()
    fun check(ok: Boolean, msg: String) {
        println((if (ok) "PASS  " else "FAIL  ") + msg)
        if (!ok) list.add(msg)
    }
    fun done() = assertEquals("failures:\n" + list.joinToString("\n") { "  - $it" }, 0, list.size)
}

/** One appDataFolder. Name-keyed the way Drive is: duplicates are possible. modifiedTime is real ms. */
class DriveSim {
    class F(val id: Int, val name: String, var data: ByteArray, var mt: Long)
    private var nextId = 100
    private var clock = System.currentTimeMillis()
    private val files = ArrayList<F>()

    @Synchronized fun newest(name: String): F? = files.filter { it.name == name }.maxByOrNull { it.mt }
    @Synchronized fun all(name: String): List<F> = files.filter { it.name == name }.sortedByDescending { it.mt }
    @Synchronized fun byId(id: Int): F? = files.firstOrNull { it.id == id }
    @Synchronized fun create(name: String, data: ByteArray): F { val f = F(++nextId, name, data, ++clock); files.add(f); return f }
    @Synchronized fun update(f: F, data: ByteArray) { f.data = data; f.mt = ++clock }
    @Synchronized fun backdate(f: F, byMs: Long) { f.mt -= byMs }
    @Synchronized fun remove(f: F): Boolean = files.remove(f)
    val manifestWrites = ArrayList<Triple<Long, String, String>>()   // rev, device, writer
    @Synchronized fun noteManifest(who: String, data: ByteArray) {
        try { val o = JSONObject(String(data, Charsets.UTF_8)); manifestWrites.add(Triple(o.optLong("rev"), o.optString("device"), who)) } catch (e: Throwable) {}
    }
    @Synchronized fun clearWrites() = manifestWrites.clear()
    @Synchronized fun writes(): List<Triple<Long, String, String>> = ArrayList(manifestWrites)
    @Synchronized fun count(name: String) = files.count { it.name == name }
    @Synchronized fun names() = files.map { it.name }.sorted()
    @Synchronized fun snapshot(): List<F> = ArrayList(files)
    @Synchronized fun lockFiles() = files.filter { it.name.startsWith(LEASE_PREFIX) }.map { it.name }
    @Synchronized fun payloadNames() = files.filter { !it.name.startsWith(LEASE_PREFIX) }.map { it.name }.sorted()
    @Synchronized fun entryFiles() = files.filter { it.name.startsWith("entries__") }.map { it.name }.sorted()
    @Synchronized fun dump() = files.joinToString("\n") { "    #${it.id} ${it.name} mt=${it.mt} ${it.data.size}B" }
    @Synchronized fun text(name: String) = newest(name)?.let { String(it.data, Charsets.UTF_8) } ?: ""
    @Synchronized fun allEntryText() = files.filter { it.name.startsWith("entries__") }.joinToString("\n") { String(it.data, Charsets.UTF_8) }
    fun manifestText(): String = text(SYNC_MANIFEST)
}

/** A client's view of the DriveSim: per-client id cache, newest-by-modifiedTime lookup, like DriveRemote. */
class SimRemote(val sim: DriveSim, val who: String) : Remote {
    val ids = HashMap<String, Int>()
    var hook: ((String, String) -> Unit)? = null

    override fun meta(name: String): Pair<String, String>? {
        hook?.invoke("meta", name)
        val f = sim.newest(name)
        if (f != null) { ids[name] = f.id; return "mt-${f.mt}" to f.id.toString() }
        val cached = ids[name]
        if (cached != null) { val c = sim.byId(cached); if (c != null) return "mt-${c.mt}" to cached.toString(); ids.remove(name) }
        return null
    }
    override fun get(name: String): ByteArray? {
        hook?.invoke("get", name)
        val id = ids[name] ?: meta(name)?.second?.toInt() ?: return null
        return sim.byId(id)?.data
    }
    override fun put(name: String, data: ByteArray, mime: String) {
        if (name.startsWith(LEASE_PREFIX)) DBG.add("$who create " + name.takeLast(12))
        if (name == SYNC_MANIFEST) sim.noteManifest(who, data)
        hook?.invoke("put", name)
        val id = ids[name] ?: meta(name)?.second?.toInt()
        val f = if (id != null) sim.byId(id) else null
        if (f != null) sim.update(f, data) else ids[name] = sim.create(name, data).id
    }
    /** G1: metadata of the file this writer actually wrote. */
    override fun putMeta(name: String, data: ByteArray, mime: String): Pair<String, String>? {
        if (name == SYNC_MANIFEST) sim.noteManifest(who, data)
        hook?.invoke("put", name)
        val id = ids[name] ?: meta(name)?.second?.toInt()
        val f = if (id != null) sim.byId(id) else null
        val target = if (f != null) { sim.update(f, data); f } else sim.create(name, data).also { ids[name] = it.id }
        return "mt-${target.mt}" to target.id.toString()
    }
    override fun getById(id: String): ByteArray? = sim.byId(id.toIntOrNull() ?: -1)?.data
    override fun deleteById(id: String): Boolean { val f = sim.byId(id.toIntOrNull() ?: -1) ?: return false; return sim.remove(f) }
    override fun list(prefix: String): List<RemoteFile> {
        hook?.invoke("list", prefix)
        // one entry per FILE, not per name: two files may share the name manifest.json
        val out = sim.snapshot().filter { it.name.startsWith(prefix) }.map { f -> RemoteFile(f.name, f.id.toString(), f.mt, f.data.size.toLong()) }.sortedByDescending { it.modified }
        if (prefix == LEASE_PREFIX) DBG.add("$who list -> " + out.joinToString(",") { it.name.takeLast(8) + "@" + it.modified })
        return out
    }
    override fun delete(name: String): Boolean {
        if (name.startsWith(LEASE_PREFIX)) DBG.add("$who delete " + name.takeLast(12))
        hook?.invoke("delete", name)
        val f = sim.newest(name) ?: return false
        sim.remove(f); ids.remove(name); return true
    }
}

/** Lets the test stop a writer at a named point until it says go. */
class Ctl {
    private val arrived = HashMap<String, CountDownLatch>()
    private val go = HashMap<String, CountDownLatch>()
    @Synchronized private fun pair(k: String): Pair<CountDownLatch, CountDownLatch> =
        arrived.getOrPut(k) { CountDownLatch(1) } to go.getOrPut(k) { CountDownLatch(1) }
    fun at(k: String) { val (a, g) = pair(k); a.countDown(); if (!g.await(30, TimeUnit.SECONDS)) throw RuntimeException("stuck at $k") }
    fun wait(k: String) { val (a, _) = pair(k); if (!a.await(30, TimeUnit.SECONDS)) throw RuntimeException("never reached $k") }
    fun release(k: String) { val (_, g) = pair(k); g.countDown() }
}

fun waitFor(what: String, cond: () -> Boolean) {
    val end = System.currentTimeMillis() + 10000
    while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(2) }
    throw RuntimeException("timed out waiting for $what")
}

fun winJournalsJson(l: List<RemoteJournal>): String {
    val sb = StringBuilder("{\"journals\":[")
    sb.append(l.joinToString(",") { j ->
        "{\"uid\":" + Jw.esc(j.uid) + ",\"name\":" + Jw.esc(j.name) + ",\"color\":" + j.color +
            ",\"sort\":" + j.sort + ",\"u\":" + j.u + ",\"d\":" + (if (j.d) 1 else 0) + "}"
    })
    return sb.append("]}").toString()
}

fun winSettingsJson(m: Map<String, PrefVal>): String {
    val sb = StringBuilder("{\"prefs\":{")
    sb.append(m.keys.sorted().joinToString(",") { k ->
        val pv = m[k]!!
        val v = when (pv.t) { "b", "i", "l", "f" -> pv.v.toString(); else -> Jw.esc(pv.v as String) }
        Jw.esc(k) + ":{\"t\":" + Jw.esc(pv.t) + ",\"v\":" + v + ",\"u\":" + pv.u + "}"
    })
    return sb.append("}}").toString()
}

fun winParse(uid: String, s: String): LocalEntry {
    val o = JSONObject(s)
    val media = ArrayList<LocalMedia>()
    o.optJSONArray("media")?.let { a -> for (i in 0 until a.length()) { val m = a.getJSONObject(i); media.add(LocalMedia(m.optString("sha"), m.optString("name"), m.optString("kind"), m.optLong("size"))) } }
    val tags = ArrayList<String>()
    o.optJSONArray("tags")?.let { a -> for (i in 0 until a.length()) tags.add(a.getString(i)) }
    return LocalEntry(uid, o.optString("j"), o.optString("title"), o.optString("body"), o.optString("spans"),
        o.optLong("created"), o.optLong("u"), o.optInt("fav") == 1, o.optInt("arch") == 1, o.optInt("trash") == 1,
        o.optString("place"), tags, media, o.optString("conflictOf"), o.optInt("d") == 1)
}

/**
 * The Windows app as SYNC-SPEC + addendum A1 describe it: idle check, lease, merge, entry files,
 * journals, settings, manifest last with rev+1 and the pre-commit metadata check.
 * Local state lives in plain maps, the way Windows keeps it in its state file.
 */
class WinDev(val remote: Remote, val deviceId: String = "windows", val settleMs: Long = 15L) {
    val local = LinkedHashMap<String, LocalEntry>()
    val tombs = LinkedHashMap<String, Long>()
    val base = HashMap<String, String>()
    var journals: List<RemoteJournal> = emptyList()
    var settings: LinkedHashMap<String, PrefVal> = LinkedHashMap()
    var baseMt: String? = null
    var result = ""
    val logs = ArrayList<String>()
    var pushed = 0L
    var pulled = 0L

    fun hashOf(uid: String): String? = local[uid]?.let { entryHash(it) } ?: tombs[uid]?.let { tombHash(uid) }
    fun titles(): List<String> = local.values.map { it.title }.sorted()

    fun sync(): String {
        var n = 0
        while (n < 3) {
            n++
            val r = pass()
            if (r != "retry") return r
        }
        result = "failed"; return "failed"
    }

    private fun lockJson(token: String, exp: Long) =
        "{\"token\":" + Jw.esc(token) + ",\"device\":" + Jw.esc(deviceId) + ",\"at\":" + System.currentTimeMillis() + ",\"exp\":" + exp + "}"

    private fun acquire(): String? {
        val token = Uid.rand()
        val name = LEASE_PREFIX + token + ".json"
        remote.put(name, lockJson(token, System.currentTimeMillis() + LEASE_TTL_MS).toByteArray(Charsets.UTF_8))
        try { Thread.sleep(settleMs) } catch (e: InterruptedException) {}
        val now = System.currentTimeMillis()
        val locks = remote.list(LEASE_PREFIX)
        val live = locks.filter { it.modified + LEASE_TTL_MS > now }
        val winner = live.minWithOrNull(compareBy<RemoteFile>({ it.modified }, { it.name }))
        if (winner != null && winner.name != name) { remote.delete(name); return null }
        for (l in locks) if (l.name != name && l.modified + LEASE_TTL_MS <= now) remote.delete(l.name)
        return name
    }

    private fun pass(): String {
        val mt = remote.meta(SYNC_MANIFEST)?.first
        val dirty = local.keys.any { base[it] != hashOf(it) } || tombs.keys.any { base[it] != hashOf(it) }
        if (mt == baseMt && !dirty) { result = "idle"; return "idle" }
        val lock = acquire() ?: run { result = "busy"; return "busy" }
        try {
            val m = remote.get(SYNC_MANIFEST)?.let { try { Manifest.parse(String(it, Charsets.UTF_8)) } catch (e: Throwable) { null } } ?: Manifest()
            val rj = readJournals(); val rs = readSettings()
            val pull = LinkedHashMap<String, MEntry>()
            val push = LinkedHashMap<String, LocalEntry>()
            val pushTomb = LinkedHashMap<String, Long>()
            val del = ArrayList<String>()
            val confRemote = ArrayList<String>()
            val confLocal = ArrayList<LocalEntry>()
            val uids = LinkedHashSet<String>()
            uids += local.keys; uids += tombs.keys; uids += m.entries.keys; uids += base.keys
            for (uid in uids) {
                val L = local[uid]; val Lu = tombs[uid]; val R = m.entries[uid]; val B = base[uid]
                val lh = hashOf(uid)
                if (lh != null && R != null && R.h == lh) continue
                if (lh == null && R == null) continue
                if (lh == null && R != null) { if (!R.d) pull[uid] = R; continue }
                if (lh != null && R == null) { if (L != null) push[uid] = L else pushTomb[uid] = Lu!!; continue }
                val localChanged = B != lh
                val remoteChanged = B != R!!.h
                if (!localChanged) { if (R.d) del.add(uid) else pull[uid] = R; continue }
                if (!remoteChanged) { if (L != null) push[uid] = L else pushTomb[uid] = Lu!!; continue }
                if (L == null) { if (Lu!! >= R.u) pushTomb[uid] = Lu else { pull[uid] = R; tombs.remove(uid) } }
                else if (R.d) { if (R.u > L.u) del.add(uid) else push[uid] = L }
                else if (L.u >= R.u) { push[uid] = L; confRemote.add(uid) }
                else { pull[uid] = R; confLocal.add(L) }
            }
            for ((uid, _) in pull) {
                val b = remote.get("entries__$uid.json") ?: continue
                pulled += b.size
                local[uid] = winParse(uid, String(b, Charsets.UTF_8)); tombs.remove(uid)
            }
            for (uid in del) { local.remove(uid); tombs.remove(uid) }
            for (uid in confRemote) {
                val b = remote.get("entries__$uid.json") ?: continue
                val c = conflictCopy(winParse(uid, String(b, Charsets.UTF_8)))
                local[c.uid] = c; push[c.uid] = c
            }
            for (l in confLocal) { val c = conflictCopy(l); local[c.uid] = c; push[c.uid] = c }
            for ((uid, e) in push) { val b = entryJson(e).toByteArray(Charsets.UTF_8); remote.put("entries__$uid.json", b); pushed += b.size }
            for ((uid, u) in pushTomb) { remote.put("entries__$uid.json", tombJson(uid, u).toByteArray(Charsets.UTF_8)) }
            val mergedJ = mergeJournals(rj)
            val jj = winJournalsJson(mergedJ); val jh = Uid.sha1(jj)
            if (jh != m.journalsHash) { remote.put(SYNC_JOURNALS, jj.toByteArray(Charsets.UTF_8)); m.journalsHash = jh; m.journalsU = System.currentTimeMillis() }
            journals = mergedJ
            val mergedS = mergeSettings(rs)
            val sj = winSettingsJson(mergedS); val sh = Uid.sha1(sj)
            if (sh != m.settingsHash) { remote.put(SYNC_SETTINGS, sj.toByteArray(Charsets.UTF_8)); m.settingsHash = sh; m.settingsU = System.currentTimeMillis() }
            settings = mergedS
            val nowMt = remote.meta(SYNC_MANIFEST)?.first
            if (nowMt != mt) return "retry"
            val finalE = LinkedHashMap<String, MEntry>(m.entries)
            for ((uid, e) in local) finalE[uid] = MEntry(e.u, entryHash(e), false)
            for ((uid, u) in tombs) finalE[uid] = MEntry(u, tombHash(uid), true)
            for (uid in del) finalE[uid]?.let { finalE[uid] = MEntry(it.u, it.h, true) }
            m.entries.clear(); m.entries.putAll(finalE)
            m.rev += 1; m.updated = System.currentTimeMillis(); m.device = deviceId
            remote.putMeta(SYNC_MANIFEST, m.json().toByteArray(Charsets.UTF_8))
            for ((uid, me) in finalE) base[uid] = me.h
            baseMt = remote.meta(SYNC_MANIFEST)?.first
            result = "ok"; return "ok"
        } finally { remote.delete(lock) }
    }

    private fun conflictCopy(src: LocalEntry): LocalEntry {
        val now = maxOf(System.currentTimeMillis(), src.u + 1)
        val t = if (src.title.startsWith("[conflict] ")) src.title else "[conflict] " + src.title
        return src.copy(uid = Uid.rand(), title = t, tags = (src.tags + "conflict").distinct(), conflictOf = src.uid, u = now, localId = 0)
    }
    private fun readJournals(): List<RemoteJournal> {
        val b = remote.get(SYNC_JOURNALS) ?: return emptyList()
        val out = ArrayList<RemoteJournal>()
        try {
            val a = JSONObject(String(b, Charsets.UTF_8)).optJSONArray("journals") ?: return emptyList()
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(RemoteJournal(o.optString("uid"), o.optString("name"), o.optLong("color"), o.optInt("sort"), o.optLong("u"), o.optInt("d") == 1)) }
        } catch (e: Throwable) {}
        return out
    }
    private fun readSettings(): Map<String, PrefVal> {
        val out = HashMap<String, PrefVal>()
        val b = remote.get(SYNC_SETTINGS) ?: return out
        try {
            val o = JSONObject(String(b, Charsets.UTF_8)).optJSONObject("prefs") ?: return out
            for (k in o.keys()) {
                val a = o.getJSONObject(k); val t = a.optString("t", "s")
                val v: Any = when (t) { "b" -> a.optBoolean("v"); "i" -> a.optInt("v"); "l" -> a.optLong("v"); "f" -> a.optDouble("v").toFloat(); else -> a.optString("v") }
                out[k] = PrefVal(t, v, a.optLong("u", 0))
            }
        } catch (e: Throwable) {}
        return out
    }
    private fun mergeJournals(rj: List<RemoteJournal>): List<RemoteJournal> {
        val byUid = LinkedHashMap<String, RemoteJournal>()
        for (j in journals) byUid[j.uid] = j
        for (r in rj) { val have = byUid[r.uid]; if (have == null || r.u > have.u) byUid[r.uid] = r }
        val used = local.values.map { it.journalUid }.toSet()
        return byUid.values.filter { !(it.d && it.uid !in used) }.sortedBy { it.sort }
    }
    private fun mergeSettings(rs: Map<String, PrefVal>): LinkedHashMap<String, PrefVal> {
        val out = LinkedHashMap<String, PrefVal>()
        for (k in (settings.keys + rs.keys).toSortedSet()) {
            val L = settings[k]; val R = rs[k]
            out[k] = when { L == null -> R!!; R == null -> L; L.u >= R.u -> L; else -> R }
        }
        return out
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ConcurrencyTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    inner class Dev(val name: String, val remote: Remote, val settle: Long = 15L) {
        val dir = File(ctx.filesDir, name).apply { mkdirs() }
        val pr = ctx.getSharedPreferences("p_$name", Context.MODE_PRIVATE)
        val store = Store(ctx, File(dir, "$name.db").path)
        init { store.writableDatabase.execSQL("UPDATE journals SET u=?", arrayOf(1700000000000L)) }
        val jid get() = store.journals().first().id
        val logs = ArrayList<String>()
        fun sync(): String = MergeEngine(ctx, store, remote, true, { logs.add(it) }, pr, dir, settle).run()
        fun add(title: String): Long {
            val id = store.insertEntry(jid, 1700000000000L + store.entries(null, false).size)
            store.updateEntry(id, title, "body $title", ""); return id
        }
        fun titles(): List<String> = store.entries(null, false).map { it.title }.sorted()
        fun setU(id: Long, u: Long) { store.writableDatabase.execSQL("UPDATE entries SET u=? WHERE id=?", arrayOf(u, id)) }
        fun rows(): List<LocalEntry> = store.syncRows()
    }

    private fun hook(c: Ctl, r: SimRemote, who: String, entry: String, keys: Set<String>) {
        r.hook = { op, name ->
            val k = when {
                op == "put" && name.startsWith(LEASE_PREFIX) -> "$who|lock"
                op == "list" && name == LEASE_PREFIX -> "$who|list"
                op == "put" && name == SYNC_MANIFEST -> "$who|mput"
                op == "get" && name == SYNC_MANIFEST -> "$who|mget"
                op == "put" && name == entry -> "$who|eput"
                else -> null
            }
            if (k != null && k in keys) c.at(k)
        }
    }
    private fun start(who: String, errs: MutableList<String>, body: () -> Unit): Thread =
        Thread({ try { body() } catch (t: Throwable) { errs.add("$who threw ${t.javaClass.simpleName}: ${t.message}") } }, who).also { it.start() }

    /** Every entry the newest manifest lists must match the bytes stored under that name. */
    private fun manifestMatchesFiles(sim: DriveSim, f: Findings, tag: String) {
        val txt = sim.manifestText()
        if (txt.isEmpty()) { f.check(false, "$tag: no manifest on the remote"); return }
        val m = Manifest.parse(txt)
        var bad = 0
        for ((uid, me) in m.entries) {
            val file = sim.newest("entries__$uid.json")
            if (file == null) { bad++; println("      $tag: manifest lists $uid but no entry file exists"); continue }
            if (me.d) { if (me.h != "T") { bad++; println("      $tag: tombstone $uid has h=${me.h}") }; continue }
            val h = entryHash(winParse(uid, String(file.data, Charsets.UTF_8)))
            if (h != me.h) { bad++; println("      $tag: $uid manifest h=${me.h.take(12)} but stored content hashes ${h.take(12)}") }
        }
        f.check(bad == 0, "$tag: every manifest entry matches the stored file (rev ${m.rev}, device '${m.device}', ${m.entries.size} entries)")
    }
    /** Two writers must never commit the same rev: the lease serializes them. */
    private fun serialized(sim: DriveSim, f: Findings, tag: String) {
        val w = sim.writes()
        val seq = w.joinToString(" ") { "rev${it.first}/${it.third}" }
        val dup = w.groupBy { it.first }.filter { (_, v) -> v.map { it.third }.distinct().size > 1 }
        f.check(dup.isEmpty(), "$tag no two writers committed the same rev [$seq]")
        var gaps = 0
        for (i in 1 until w.size) if (w[i].first != w[i - 1].first + 1) gaps++
        f.check(gaps == 0 && w.isNotEmpty(), "$tag every commit bumped rev by exactly one [$seq]")
    }

    private fun noLocks(sim: DriveSim, f: Findings, tag: String) = f.check(sim.lockFiles().isEmpty(), "$tag: no lock file left behind ${sim.lockFiles()}")
    private fun indexed(sim: DriveSim, f: Findings, tag: String) {
        val m = Manifest.parse(sim.manifestText())
        val orphans = sim.entryFiles().filter { n -> n.removePrefix("entries__").removeSuffix(".json") !in m.entries }
        f.check(orphans.isEmpty(), "$tag: no orphan entry file (manifest indexes all ${sim.entryFiles().size}) ${orphans}")
    }

    // ---------------------------------------------------------------- scenario 1
    @Test fun c1_twoWritersFromEmptyRemote() {
        DBG.clear()
        println("\n=== C1  two writers, empty remote, both held at the lease, then released together ===")
        val f = Findings()
        val sim = DriveSim(); val c = Ctl()
        val aR = SimRemote(sim, "A"); val bR = SimRemote(sim, "B")
        val a = Dev("c1a", aR); val b = Dev("c1b", bR)
        a.add("from A"); b.add("from B")
        val uidA = a.rows().single().uid; val uidB = b.rows().single().uid
        val keys = setOf("A|lock", "B|lock", "A|list", "B|list")
        hook(c, aR, "A", "entries__$uidA.json", keys); hook(c, bR, "B", "entries__$uidB.json", keys)
        val errs = CopyOnWriteArrayList<String>()
        val res = HashMap<String, String>()
        sim.clearWrites()
        val ta = start("A", errs) { res["A"] = a.sync() }
        val tb = start("B", errs) { res["B"] = b.sync() }
        c.wait("A|lock"); c.release("A|lock"); waitFor("A lock") { sim.lockFiles().size == 1 }
        c.wait("B|lock"); c.release("B|lock"); waitFor("B lock") { sim.lockFiles().size == 2 }
        c.wait("A|list"); c.wait("B|list")        // both are about to look at the same two locks
        c.release("A|list"); c.release("B|list")
        ta.join(30000); tb.join(30000)
        f.check(errs.isEmpty(), "C1 both writers finished without an exception $errs")
        println("  results: $res")
        println("  remote after the race:\n" + sim.dump())
        println("  A log: ${a.logs}  B log: ${b.logs}")
        f.check(res.values.all { it == "ok" || it == "busy" }, "C1 both writers either committed or reported busy: $res")
        serialized(sim, f, "C1")
        f.check(sim.count(SYNC_MANIFEST) == 1, "C1 exactly ONE manifest.json (found ${sim.count(SYNC_MANIFEST)})")
        val busyOnes = res.filterValues { it == "busy" }.keys
        if (busyOnes.isNotEmpty()) f.check(sim.entryFiles().size == 1, "C1 the busy writer wrote no entry file (${sim.entryFiles()})")
        noLocks(sim, f, "C1")
        manifestMatchesFiles(sim, f, "C1 after race")
        indexed(sim, f, "C1 after race")

        // The writer that was busy must now get the other device's entry, without reporting success earlier.
        if (busyOnes.isNotEmpty()) {
            val second = if (res["A"] == "busy") a.sync() else b.sync()
            val loser = if (res["A"] == "busy") a else b
            f.check(second != "busy", "C1 the busy writer's retry gets the lease and finishes: $second")
            f.check(loser.titles() == listOf("from A", "from B"), "C1 busy writer now sees both entries: ${loser.titles()}")
        }
        a.sync(); b.sync(); a.sync()
        f.check(a.titles() == listOf("from A", "from B"), "C1 A has both: ${a.titles()}")
        f.check(b.titles() == listOf("from A", "from B"), "C1 B has both: ${b.titles()}")
        f.check(sim.count(SYNC_MANIFEST) == 1, "C1 still one manifest (found ${sim.count(SYNC_MANIFEST)})")
        noLocks(sim, f, "C1 end")
        indexed(sim, f, "C1 end")
        f.done()
    }

    // ---------------------------------------------------------------- scenario 2
    /** Same existing manifest revision, both edit the same entry; `aFirst` decides who wins the lease. */
    private fun sameEntryRace(tag: String, aFirst: Boolean, aNewer: Boolean, windows: Boolean) {
        DBG.clear()
        println("\n=== $tag  both edit one entry (A wins lease=$aFirst, A newer=$aNewer, windows=$windows) ===")
        val f = Findings()
        val sim = DriveSim(); val c = Ctl()
        val aR = SimRemote(sim, "A"); val bR = SimRemote(sim, "B")
        val a = Dev("${tag}a", aR)
        val b = if (windows) null else Dev("${tag}b", bR)
        val w = if (windows) WinDev(bR, "windows", 15L) else null
        val id = a.add("orig")
        a.sync()
        if (b != null) b.sync() else { w!!.local[a.rows().single().uid] = a.rows().single(); w.sync() }
        val uid = a.rows().single().uid
        val u0 = a.rows().single().u
        a.store.updateEntry(id, "edit by A", "A", ""); a.setU(id, if (aNewer) u0 + 2000 else u0 + 1000)
        val uA = a.rows().single().u
        if (b != null) {
            b.store.updateEntry(b.rows().single().localId, "edit by B", "B", "")
            b.setU(b.rows().single().localId, if (aNewer) u0 + 1000 else u0 + 2000)
        } else {
            val e = w!!.local[uid]!!
            w.local[uid] = e.copy(title = "edit by B", body = "B", u = if (aNewer) u0 + 1000 else u0 + 2000)
        }
        val uB = if (b != null) b.rows().single().u else w!!.local[uid]!!.u
        println("  both start from the same manifest rev; uA=$uA uB=$uB (larger u keeps the uid)")
        val keys = setOf("A|lock", "B|lock", "A|list", "B|list")
        hook(c, aR, "A", "entries__$uid.json", keys); hook(c, bR, "B", "entries__$uid.json", keys)
        val errs = CopyOnWriteArrayList<String>()
        val res = HashMap<String, String>()
        sim.clearWrites()
        val ta = start("A", errs) { res["A"] = a.sync() }
        val tb = start("B", errs) { res["B"] = if (b != null) b.sync() else w!!.sync() }
        val first = if (aFirst) "A" else "B"; val second = if (aFirst) "B" else "A"
        c.wait("$first|lock"); c.release("$first|lock"); waitFor("$first lock") { sim.lockFiles().size == 1 }
        c.wait("$second|lock"); c.release("$second|lock"); waitFor("$second lock") { sim.lockFiles().size == 2 }
        c.wait("A|list"); c.wait("B|list")
        c.release("A|list"); c.release("B|list")
        ta.join(30000); tb.join(30000)
        f.check(errs.isEmpty(), "$tag both writers finished without an exception $errs")
        println("  lease trace: " + DBG.joinToString(" | "))
        DBG.clear()
        println("  results: $res")
        println("  remote after the race:\n" + sim.dump())
        println("  A log: ${a.logs}  B log: ${if (b != null) b.logs else w!!.logs}")
        f.check(res.values.all { it == "ok" || it == "busy" }, "$tag both writers either committed or reported busy: $res")
        serialized(sim, f, tag)
        f.check(sim.count(SYNC_MANIFEST) == 1, "$tag one manifest (found ${sim.count(SYNC_MANIFEST)})")
        noLocks(sim, f, tag)
        manifestMatchesFiles(sim, f, tag)
        indexed(sim, f, tag)

        repeat(2) { a.sync(); if (b != null) b.sync() else w!!.sync() }
        a.sync()
        val ta2 = a.titles(); val tb2 = if (b != null) b.titles() else w!!.titles()
        println("  after resync  A=$ta2  B=$tb2")
        f.check(ta2.any { it.contains("edit by A") } && ta2.any { it.contains("edit by B") }, "$tag A keeps BOTH versions: $ta2")
        f.check(tb2.any { it.contains("edit by A") } && tb2.any { it.contains("edit by B") }, "$tag B keeps BOTH versions: $tb2")
        val remoteText = sim.allEntryText()
        f.check(remoteText.contains("edit by A") && remoteText.contains("edit by B"), "$tag both versions exist as files on the remote")
        f.check(sim.count(SYNC_MANIFEST) == 1, "$tag one manifest at the end (found ${sim.count(SYNC_MANIFEST)})")
        noLocks(sim, f, "$tag end")
        indexed(sim, f, "$tag end")
        f.done()
    }

    @Test fun c2_sameEntry_androidBoth_aWins() { sameEntryRace("C2a", aFirst = true, aNewer = true, windows = false) }
    @Test fun c2b_sameEntry_androidBoth_bWins() { sameEntryRace("C2b", aFirst = false, aNewer = false, windows = false) }
    @Test fun c3_sameEntry_androidVsWindows_aWins() { sameEntryRace("C3a", aFirst = true, aNewer = true, windows = true) }
    @Test fun c3b_sameEntry_androidVsWindows_bWins() { sameEntryRace("C3b", aFirst = false, aNewer = false, windows = true) }

    // ---------------------------------------------------------------- scenario 4
    /** Free-running: no gates at all, both writers start together. */
    @Test fun c4_freeRunningStress() {
        println("\n=== C4  free-running stress: 20 rounds, both start together, no gating ===")
        var busy = 0; var twoManifests = 0; var lost = 0; var locks = 0; var runs = 0; var overlaps = 0
        for (i in 1..20) {
            val sim = DriveSim()
            val a = Dev("c4a$i", SimRemote(sim, "A")); val b = Dev("c4b$i", SimRemote(sim, "B"))
            a.add("A$i"); b.add("B$i")
            sim.clearWrites()
            val errs = CopyOnWriteArrayList<String>()
            val r = HashMap<String, String>()
            val ta = start("A", errs) { r["A"] = a.sync() }
            val tb = start("B", errs) { r["B"] = b.sync() }
            ta.join(30000); tb.join(30000)
            if (errs.isNotEmpty()) { println("  round $i threw: $errs"); continue }
            runs++
            if (r.values.contains("busy")) busy++
            val w = sim.writes()
            if (w.groupBy { it.first }.any { (_, v) -> v.map { it.third }.distinct().size > 1 }) { overlaps++; println("  round $i: two writers committed the same rev " + w.joinToString { "rev${it.first}/${it.third}" }) }
            if (sim.count(SYNC_MANIFEST) != 1) twoManifests++
            repeat(3) { a.sync(); b.sync() }
            if (!(a.titles() == listOf("A$i", "B$i") && b.titles() == listOf("A$i", "B$i"))) { lost++; println("  round $i: A=${a.titles()} B=${b.titles()}") }
            if (sim.lockFiles().isNotEmpty()) { locks++; println("  round $i: locks left ${sim.lockFiles()}") }
        }
        println("  rounds=$runs  busy results=$busy  same-rev commits=$overlaps  more than one manifest=$twoManifests  not converged=$lost  leftover locks=$locks")
        val f = Findings()
        f.check(overlaps == 0, "C4 never two writers committing the same rev ($overlaps/$runs)")
        f.check(twoManifests == 0, "C4 never more than one manifest ($twoManifests/$runs)")
        f.check(lost == 0, "C4 every round converged to both entries on both devices ($lost/$runs)")
        f.check(locks == 0, "C4 no lock file ever left behind ($locks/$runs)")
        f.done()
    }


    // ---------------------------------------------------------------- upgrade safety
    /** Builds the 1.8.1-era damage on a healthy remote: a duplicate manifest and an orphaned entry file. */
    private fun damage(sim: DriveSim, keep: LocalEntry, orphan: LocalEntry, orphanWins: Boolean = false) {
        val newest = sim.newest(SYNC_MANIFEST)!!
        val full = Manifest.parse(String(newest.data, Charsets.UTF_8))
        val dup = Manifest(full.rev, full.updated, "olddup", LinkedHashMap(), full.journalsHash, full.journalsU, full.settingsHash, full.settingsU)
        dup.entries[orphan.uid] = MEntry(if (orphanWins) orphan.u + 5000 else orphan.u, entryHash(orphan), false)
        if (orphanWins) {
            val ef = sim.newest("entries__${orphan.uid}.json")
            if (ef != null) sim.update(ef, entryJson(orphan.copy(u = orphan.u + 5000)).toByteArray(Charsets.UTF_8))
        }
        val dupFile = sim.create(SYNC_MANIFEST, dup.json().toByteArray(Charsets.UTF_8))
        sim.backdate(dupFile, 5000)
        val trimmed = Manifest.parse(String(newest.data, Charsets.UTF_8))
        trimmed.entries.clear()
        trimmed.entries[keep.uid] = MEntry(keep.u, entryHash(keep), false)
        sim.update(newest, trimmed.json().toByteArray(Charsets.UTF_8))
    }

    @Test fun u1_damagedRemote_orphanIsRecovered() {
        println("\n=== U1  remote already damaged by 1.8.1: duplicate manifest + an unindexed entry file ===")
        val f = Findings()
        val sim = DriveSim()
        val a = Dev("u1a", SimRemote(sim, "A"))
        a.add("entry X"); a.add("entry Y")
        a.sync()
        val rows = a.rows()
        val x = rows.first { it.title == "entry X" }; val y = rows.first { it.title == "entry Y" }
        damage(sim, keep = y, orphan = x)
        println("  remote before the upgrade:\n" + sim.dump())
        f.check(sim.count(SYNC_MANIFEST) == 2, "U1 seeded two manifest.json files (${sim.count(SYNC_MANIFEST)})")
        val visible = Manifest.parse(sim.manifestText())
        f.check(!visible.entries.containsKey(x.uid), "U1 seeded: the newest manifest does not index X")

        // a fresh 1.8.2 device: his Windows machine, or a new phone
        val b = Dev("u1b", SimRemote(sim, "B"))
        val r = b.sync()
        println("  fresh 1.8.2 device after one sync: result=$r titles=${b.titles()}")
        println("  remote after:\n" + sim.dump())
        f.check(b.titles().contains("entry Y"), "U1 the entry the newest manifest indexed is still there (${b.titles()})")
        f.check(b.titles().contains("entry X"), "U1 the entry only the duplicate manifest indexed is recovered (${b.titles()})")
        f.check(sim.entryFiles().size == 2, "U1 no entry file was deleted (${sim.entryFiles().size})")
        val m = Manifest.parse(sim.manifestText())
        f.check(m.entries.containsKey(x.uid) && m.entries.containsKey(y.uid), "U1 the authoritative manifest now indexes both uids (${m.entries.size})")
        f.check(sim.count(SYNC_MANIFEST) == 1, "U1 the duplicate is removed only after the merge (${sim.count(SYNC_MANIFEST)})")
        f.check(sim.lockFiles().isEmpty(), "U1 no lock left behind ${sim.lockFiles()}")
        // the device that owns X returns: nothing may be duplicated
        a.sync(); b.sync(); a.sync()
        f.check(a.titles().sorted() == listOf("entry X", "entry Y"), "U1 the owner device did not duplicate anything: ${a.titles()}")
        f.check(b.titles().sorted() == listOf("entry X", "entry Y"), "U1 the new device has both, once: ${b.titles()}")
        f.done()
    }

    @Test fun u2_duplicateWithNewerVersionWins() {
        println("\n=== U2  the duplicate holds a NEWER version of a uid than the surviving manifest ===")
        val f = Findings()
        val sim = DriveSim()
        val a = Dev("u2a", SimRemote(sim, "A"))
        a.add("entry X"); a.add("entry Y")
        a.sync()
        val rows = a.rows()
        val x = rows.first { it.title == "entry X" }; val y = rows.first { it.title == "entry Y" }
        damage(sim, keep = y, orphan = x, orphanWins = true)
        val b = Dev("u2b", SimRemote(sim, "B"))
        val r = b.sync()
        println("  fresh device: result=$r titles=${b.titles()}")
        f.check(b.titles().contains("entry X"), "U2 the orphan is recovered (${b.titles()})")
        val m = Manifest.parse(sim.manifestText())
        f.check((m.entries[x.uid]?.u ?: 0L) >= x.u + 5000, "U2 the higher u from the duplicate is kept (${m.entries[x.uid]?.u} vs ${x.u + 5000})")
        f.done()
    }

    @Test fun u3_duplicatePointingAtAMissingFile() {
        println("\n=== U3  a duplicate indexes a uid whose entry file is gone ===")
        val f = Findings()
        val sim = DriveSim()
        val a = Dev("u3a", SimRemote(sim, "A"))
        a.add("entry X"); a.add("entry Y")
        a.sync()
        val rows = a.rows()
        val x = rows.first { it.title == "entry X" }; val y = rows.first { it.title == "entry Y" }
        val ghost = LocalEntry(uid = "0123456789abcdef0123456789abcdef", journalUid = x.journalUid, title = "ghost", body = "gone",
            spans = "", created = 1L, u = 5L, fav = false, arch = false, trash = false, place = "", tags = emptyList(), media = emptyList())
        damage(sim, keep = y, orphan = ghost)
        val b = Dev("u3b", SimRemote(sim, "B"))
        val r = b.sync()
        println("  fresh device: result=$r titles=${b.titles()}")
        f.check(r == "ok" || r == "idle", "U3 a dangling reference does not fail the sync: $r")
        f.check(b.titles().contains("entry Y"), "U3 the healthy entry still arrives (${b.titles()})")
        f.check(sim.lockFiles().isEmpty(), "U3 no lock left behind")
        f.done()
    }


    @Test fun u4_entryIndexedByNeitherManifest() {
        println("\n=== U4  older manifest indexes A, newest indexes B, C is indexed by neither ===")
        val f = Findings()
        val sim = DriveSim()
        val a = Dev("u4a", SimRemote(sim, "A"))
        a.add("entry A"); a.add("entry B"); a.add("entry C")
        a.sync()
        val rows = a.rows()
        val ea = rows.first { it.title == "entry A" }; val eb = rows.first { it.title == "entry B" }; val ec = rows.first { it.title == "entry C" }
        val newest = sim.newest(SYNC_MANIFEST)!!
        val full = Manifest.parse(String(newest.data, Charsets.UTF_8))
        val old = Manifest(full.rev, full.updated, "olddup", LinkedHashMap(), full.journalsHash, full.journalsU, full.settingsHash, full.settingsU)
        old.entries[ea.uid] = MEntry(ea.u, entryHash(ea), false)
        sim.backdate(sim.create(SYNC_MANIFEST, old.json().toByteArray(Charsets.UTF_8)), 5000)
        val mid = Manifest(full.rev, full.updated, "newest", LinkedHashMap(), full.journalsHash, full.journalsU, full.settingsHash, full.settingsU)
        mid.entries[eb.uid] = MEntry(eb.u, entryHash(eb), false)
        sim.update(newest, mid.json().toByteArray(Charsets.UTF_8))
        println("  remote before the upgrade:\n" + sim.dump())
        f.check(sim.count(SYNC_MANIFEST) == 2, "U4 seeded two manifests (${sim.count(SYNC_MANIFEST)})")
        val b = Dev("u4b", SimRemote(sim, "B"))
        val r = b.sync()
        println("  fresh 1.8.2 device: result=$r titles=${b.titles()}")
        println("  remote after:\n" + sim.dump())
        f.check(b.titles().sorted() == listOf("entry A", "entry B", "entry C"), "U4 A, B and the unindexed C all arrive (${b.titles()})")
        f.check(sim.entryFiles().size == 3, "U4 no entry file deleted (${sim.entryFiles().size})")
        val m = Manifest.parse(sim.manifestText())
        f.check(m.entries.keys.containsAll(listOf(ea.uid, eb.uid, ec.uid)), "U4 the authoritative manifest indexes all three (${m.entries.size})")
        f.check(sim.count(SYNC_MANIFEST) == 1, "U4 the redundant duplicate is removed only after the merge (${sim.count(SYNC_MANIFEST)})")
        f.check(sim.lockFiles().isEmpty(), "U4 no lock left behind")
        a.sync(); b.sync()
        f.check(a.titles().sorted() == listOf("entry A", "entry B", "entry C") && b.titles().sorted() == a.titles().sorted(), "U4 both devices hold the same three entries: ${a.titles()} / ${b.titles()}")
        f.done()
    }

    @Test fun u5_unparseableDuplicateBlocksEveryDelete() {
        println("\n=== U5  a duplicate that cannot be parsed: nothing may be deleted ===")
        val f = Findings()
        val sim = DriveSim()
        val a = Dev("u5a", SimRemote(sim, "A"))
        a.add("entry A")
        a.sync()
        val bad = sim.create(SYNC_MANIFEST, "{ this is not json".toByteArray(Charsets.UTF_8))
        sim.backdate(bad, 5000)
        val before = sim.payloadNames()
        val b = Dev("u5b", SimRemote(sim, "B"))
        val r = b.sync()
        println("  fresh device: result=$r titles=${b.titles()}")
        f.check(r == "ok" || r == "idle", "U5 the sync still finishes: $r")
        f.check(sim.count(SYNC_MANIFEST) == 2, "U5 both manifests are still there (${sim.count(SYNC_MANIFEST)})")
        f.check(before.all { it in sim.payloadNames() }, "U5 no payload file was deleted")
        f.check(b.titles() == listOf("entry A"), "U5 the healthy entry still arrives (${b.titles()})")
        f.done()
    }

    @Test fun u6_uptodateDeviceStillRepairsDuplicates() {
        println("\n=== U6  an up-to-date device must not stop at the idle shortcut while duplicates exist ===")
        val f = Findings()
        val sim = DriveSim()
        val a = Dev("u6a", SimRemote(sim, "A"))
        a.add("entry A")
        a.sync()
        val cur = sim.newest(SYNC_MANIFEST)!!
        val copy = sim.create(SYNC_MANIFEST, cur.data.copyOf())
        sim.backdate(copy, 5000)
        println("  idle device with a stale duplicate:\n" + sim.dump())
        val r = a.sync()
        println("  result=$r titles=${a.titles()} manifests=${sim.count(SYNC_MANIFEST)}")
        f.check(r != "idle", "U6 the up-to-date device does not report idle while a duplicate exists: $r")
        f.check(sim.count(SYNC_MANIFEST) == 1, "U6 the stale duplicate is cleaned up (${sim.count(SYNC_MANIFEST)})")
        f.check(a.titles() == listOf("entry A"), "U6 nothing was duplicated or lost: ${a.titles()}")
        f.done()
    }

    // ---------------------------------------------------------------- scenario 5
    @Test fun c5_staleLockIsReclaimed() {
        DBG.clear()
        println("\n=== C5  a crashed writer's lock expires and is cleaned up ===")
        val f = Findings()
        val sim = DriveSim()
        val aR = SimRemote(sim, "A"); val a = Dev("c5a", aR)
        a.add("hello")
        val dead = sim.create(LEASE_PREFIX + "deadbeefdeadbeefdeadbeefdeadbeef.json", "{}".toByteArray())
        sim.backdate(dead, LEASE_TTL_MS + 60_000L)
        val r = a.sync()
        f.check(r != "busy", "C5 a lock older than the TTL does not block: $r")
        f.check(sim.lockFiles().isEmpty(), "C5 the stale lock is deleted ${sim.lockFiles()}")
        f.check(a.titles() == listOf("hello"), "C5 the sync still did its work: ${a.titles()}")
        noLocks(sim, f, "C5 end")
        f.done()
    }
}
