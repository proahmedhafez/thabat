package com.ahmed.yawmiyati

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// =====================================================================================
// Merge sync, format v1 (SYNC-SPEC.md, shared with the Windows app).
// Nothing is lost: per-entry uid + updated stamp, tombstones for permanent deletes,
// both-sides edits kept as a "[conflict]" copy, safety zip before anything is removed.
// =====================================================================================

data class LocalMedia(val sha: String, val name: String, val kind: String, val size: Long, val path: String = "")
data class LocalEntry(
    val uid: String, val journalUid: String, val title: String, val body: String, val spans: String,
    val created: Long, val u: Long, val fav: Boolean, val arch: Boolean, val trash: Boolean, val place: String,
    val tags: List<String>, val media: List<LocalMedia>, val conflictOf: String = "", val d: Boolean = false,
    val localId: Long = 0L
)

object Jw {
    fun esc(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (ch in s) when {
            ch == '"' -> sb.append("\\\"")
            ch == '\\' -> sb.append("\\\\")
            ch == '\n' -> sb.append("\\n")
            ch == '\r' -> sb.append("\\r")
            ch == '\t' -> sb.append("\\t")
            ch.code < 0x20 -> sb.append(String.format("\\u%04x", ch.code))
            else -> sb.append(ch)
        }
        return sb.append('"').toString()
    }
}

const val SYNC_MANIFEST = "manifest.json"
const val SYNC_JOURNALS = "journals.json"
const val SYNC_SETTINGS = "settings.json"
const val SYNC_LEGACY = "yawmiyati-backup.zip"
const val LEASE_PREFIX = "lock__"
const val LEASE_TTL_MS = 300_000L      // a lock older than this is dead and may be deleted by the next winner
const val LEASE_RENEW_MS = 90_000L     // renew while a long merge (big media) is still running

fun entryJson(e: LocalEntry, withU: Boolean = true): String {
    val sb = StringBuilder(256)
    sb.append("{\"uid\":").append(Jw.esc(e.uid))
    sb.append(",\"j\":").append(Jw.esc(e.journalUid))
    sb.append(",\"title\":").append(Jw.esc(e.title))
    sb.append(",\"body\":").append(Jw.esc(e.body))
    sb.append(",\"spans\":").append(Jw.esc(e.spans))
    sb.append(",\"created\":").append(e.created)
    sb.append(",\"fav\":").append(if (e.fav) 1 else 0)
    sb.append(",\"arch\":").append(if (e.arch) 1 else 0)
    sb.append(",\"trash\":").append(if (e.trash) 1 else 0)
    sb.append(",\"place\":").append(Jw.esc(e.place))
    sb.append(",\"tags\":[").append(e.tags.sorted().joinToString(",") { Jw.esc(it) }).append("]")
    sb.append(",\"media\":[").append(e.media.sortedBy { it.sha }.joinToString(",") {
        "{\"sha\":" + Jw.esc(it.sha) + ",\"name\":" + Jw.esc(it.name) + ",\"kind\":" + Jw.esc(it.kind) + ",\"size\":0}"
    }).append("]")
    sb.append(",\"conflictOf\":").append(Jw.esc(e.conflictOf))
    sb.append(",\"d\":").append(if (e.d) 1 else 0)
    if (withU) sb.append(",\"u\":").append(e.u)   // u last, as the Windows app writes it
    return sb.append("}").toString()
}
fun entryHash(e: LocalEntry): String = Uid.sha1(entryJson(e, false))
fun tombJson(uid: String, u: Long): String = "{\"uid\":" + Jw.esc(uid) + ",\"u\":" + u + ",\"d\":1}"
fun tombHash(uid: String): String = "T"   // interop with the Windows app: tombstone manifest entries carry h = "T"
fun journalJson(uid: String, name: String, color: Long, sort: Int, withU: Boolean, u: Long): String {
    val sb = StringBuilder("{\"uid\":").append(Jw.esc(uid)).append(",\"name\":").append(Jw.esc(name))
    sb.append(",\"color\":").append(color).append(",\"sort\":").append(sort)
    if (withU) sb.append(",\"u\":").append(u)
    return sb.append(",\"d\":0}").toString()
}
fun journalHash(j: J, sort: Int): String = Uid.sha1(journalJson(j.uid, j.name, j.color, sort, false, 0))

data class MEntry(val u: Long, val h: String, val d: Boolean)
data class RemoteJournal(val uid: String, val name: String, val color: Long, val sort: Int, val u: Long, val d: Boolean)

class Manifest(
    var rev: Long = 0,
    var updated: Long = 0,
    var device: String = "",
    val entries: LinkedHashMap<String, MEntry> = LinkedHashMap(),
    var journalsHash: String = "",
    var journalsU: Long = 0,
    var settingsHash: String = "",
    var settingsU: Long = 0,
    val media: LinkedHashMap<String, Long> = LinkedHashMap()
) {
    fun json(): String {
        val sb = StringBuilder(512)
        sb.append("{\"schema\":1,\"rev\":").append(rev).append(",\"updated\":").append(updated)
        sb.append(",\"device\":").append(Jw.esc(device)).append(",\"entries\":{")
        sb.append(entries.keys.sorted().joinToString(",") { k -> Jw.esc(k) + ":{\"u\":" + entries[k]!!.u + ",\"h\":" + Jw.esc(entries[k]!!.h) + ",\"d\":" + (if (entries[k]!!.d) 1 else 0) + "}" })
        sb.append("},\"journals\":{\"hash\":").append(Jw.esc(journalsHash)).append(",\"u\":").append(journalsU)
        sb.append("},\"settings\":{\"hash\":").append(Jw.esc(settingsHash)).append(",\"u\":").append(settingsU)
        sb.append("},\"media\":{")
        sb.append(media.keys.sorted().joinToString(",") { k -> Jw.esc(k) + ":" + media[k] })
        return sb.append("}}").toString()
    }
    companion object {
        fun parse(s: String): Manifest {
            val o = JSONObject(s)
            val m = Manifest(o.optLong("rev", 0), o.optLong("updated", 0), o.optString("device", ""))
            o.optJSONObject("entries")?.let { e ->
                for (k in e.keys()) {
                    val v = e.getJSONObject(k)
                    m.entries[k] = MEntry(v.optLong("u"), v.optString("h"), v.optInt("d") == 1)
                }
            }
            o.optJSONObject("journals")?.let { m.journalsHash = it.optString("hash"); m.journalsU = it.optLong("u") }
            o.optJSONObject("settings")?.let { m.settingsHash = it.optString("hash"); m.settingsU = it.optLong("u") }
            o.optJSONObject("media")?.let { mm -> for (k in mm.keys()) m.media[k] = mm.optLong(k) }
            return m
        }
    }
}

/** One file in the remote folder. `modified` is the server modifiedTime in ms. */
class RemoteFile(val name: String, val id: String, val modified: Long, val size: Long = 0L)

/** RFC3339 (Drive modifiedTime) to ms. Unparseable counts as "just now", never as ancient. */
fun rfcMs(s: String): Long {
    if (s.isEmpty()) return Long.MAX_VALUE / 2
    for (pat in arrayOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")) {
        try {
            val f = java.text.SimpleDateFormat(pat, java.util.Locale.US)
            f.timeZone = java.util.TimeZone.getTimeZone("UTC")
            return f.parse(s)!!.time
        } catch (e: Throwable) {}
    }
    return Long.MAX_VALUE / 2
}

/** The remote side: a Drive appDataFolder in the app, an in-memory store in tests. */
interface Remote {
    fun meta(name: String): Pair<String, String>?      // modifiedTime to fileId
    fun get(name: String): ByteArray?
    fun put(name: String, data: ByteArray, mime: String = "application/json")
    /** Write, then return the metadata of the file this device actually wrote, never a name lookup. */
    fun putMeta(name: String, data: ByteArray, mime: String = "application/json"): Pair<String, String>? {
        put(name, data, mime); return meta(name)
    }
    /** Read one specific file by its id, not the newest one with that name. */
    fun getById(id: String): ByteArray? = null
    fun deleteById(id: String): Boolean = false
    /** Files whose name starts with `prefix`, newest first. Empty when the backend cannot list. */
    fun list(prefix: String): List<RemoteFile> = emptyList()
    fun delete(name: String): Boolean = false
}

class DriveRemote(private val token: String, private val cache: SharedPreferences? = null) : Remote {
    private val ids = HashMap<String, String>()
    private fun url(s: String) = URL(s)
    @Synchronized override fun meta(name: String): Pair<String, String>? {
        val q = URLEncoder.encode("name='$name' and trashed=false", "UTF-8")
        val r = String(http("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&orderBy=modifiedTime%20desc&pageSize=10&fields=files(id,name,modifiedTime)", "GET", token))
        val a = JSONObject(r).optJSONArray("files")
        if (a != null && a.length() > 0) {
            val o = a.getJSONObject(0)                       // newest wins when Drive's list shows duplicates
            val id = o.getString("id")
            ids[name] = id; cache?.edit()?.putString("drive_id_$name", id)?.apply()
            return o.getString("modifiedTime") to id
        }
        // the list can lag right after a create: fall back to the id we remember, and verify it still exists
        val cached = ids[name] ?: cache?.getString("drive_id_$name", null)
        if (cached != null) {
            try {
                val o = JSONObject(String(http("https://www.googleapis.com/drive/v3/files/$cached?fields=id,modifiedTime,trashed", "GET", token)))
                if (!o.optBoolean("trashed")) { ids[name] = cached; return o.getString("modifiedTime") to cached }
            } catch (e: Throwable) {}
            ids.remove(name); cache?.edit()?.remove("drive_id_$name")?.apply()
        }
        return null
    }
    @Synchronized override fun get(name: String): ByteArray? {
        val id = ids[name] ?: meta(name)?.second ?: return null
        return http("https://www.googleapis.com/drive/v3/files/$id?alt=media", "GET", token)   // errors propagate: a failed read must fail the sync, never look like "no file"
    }
    /** What this Google account/app can see in its appDataFolder, for the Settings screen. */
    fun diag(): String {
        val r = String(http("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&pageSize=1000&fields=files(name)", "GET", token))
        val names = JSONObject(r).optJSONArray("files")?.let { arr -> (0 until arr.length()).map { arr.getJSONObject(it).optString("name") } } ?: emptyList()
        val ent = names.count { it.startsWith("entries__") }
        val media = names.count { it.startsWith("media__") }
        val dups = names.groupBy { it }.count { it.value.size > 1 }
        var man = "manifest no"
        try {
            if (SYNC_MANIFEST in names) { val mf = Manifest.parse(String(get(SYNC_MANIFEST) ?: ByteArray(0))); man = "manifest rev " + mf.rev + " by " + mf.device + ", " + mf.entries.size + " listed" }
        } catch (e: Throwable) { man = "manifest unreadable" }
        var who = ""
        try { who = JSONObject(String(http("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)", "GET", token))).optJSONObject("user")?.optString("emailAddress") ?: "" } catch (e: Throwable) {}
        return "Drive" + (if (who.isNotEmpty()) " ($who)" else "") + ": " + names.size + " files, " + ent + " entries, " + media + " media, " + man + ", legacy zip " + (if (SYNC_LEGACY in names) "yes" else "no") + (if (dups > 0) ", DUPLICATE NAMES: $dups" else "")
    }
    @Synchronized override fun put(name: String, data: ByteArray, mime: String) {
        val id = ids[name] ?: meta(name)?.second
        if (id != null) {
            http("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", "POST", token, data, mime, mapOf("X-HTTP-Method-Override" to "PATCH"))
        } else if (data.size > 4 * 1024 * 1024) {
            ids[name] = resumable(name, data, mime); cache?.edit()?.putString("drive_id_$name", ids[name])?.apply()
        } else {
            val b = "thabatBoundary"
            val meta = "{\"name\":" + Jw.esc(name) + ",\"parents\":[\"appDataFolder\"]}"
            val bo = ByteArrayOutputStream()
            bo.write(("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: $mime\r\n\r\n").toByteArray())
            bo.write(data)
            bo.write("\r\n--$b--".toByteArray())
            val out = http("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id", "POST", token, bo.toByteArray(), "multipart/related; boundary=$b")
            ids[name] = JSONObject(String(out)).optString("id", ""); cache?.edit()?.putString("drive_id_$name", ids[name])?.apply()
        }
    }
    /** G1: write and return the metadata of the file this device actually wrote. */
    @Synchronized override fun putMeta(name: String, data: ByteArray, mime: String): Pair<String, String>? {
        val id = ids[name] ?: meta(name)?.second
        if (id == null && data.size > 4 * 1024 * 1024) {
            val (fid, mt) = resumableMeta(name, data, mime)
            ids[name] = fid; cache?.edit()?.putString("drive_id_$name", fid)?.apply()
            return mt to fid
        }
        val out: String = if (id != null) {
            String(http("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media&fields=id,modifiedTime", "POST", token, data, mime, mapOf("X-HTTP-Method-Override" to "PATCH")))
        } else {
            val b = "thabatBoundary"
            val meta = "{\"name\":" + Jw.esc(name) + ",\"parents\":[\"appDataFolder\"]}"
            val bo = ByteArrayOutputStream()
            bo.write(("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: $mime\r\n\r\n").toByteArray())
            bo.write(data)
            bo.write("\r\n--$b--".toByteArray())
            String(http("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime", "POST", token, bo.toByteArray(), "multipart/related; boundary=$b"))
        }
        val o = JSONObject(out)
        val fid = o.optString("id", id ?: "")
        if (fid.isNotEmpty()) { ids[name] = fid; cache?.edit()?.putString("drive_id_$name", fid)?.apply() }
        return o.optString("modifiedTime", "") to fid
    }

    @Synchronized override fun getById(id: String): ByteArray? =
        http("https://www.googleapis.com/drive/v3/files/$id?alt=media", "GET", token)

    @Synchronized override fun deleteById(id: String): Boolean = try {
        http("https://www.googleapis.com/drive/v3/files/$id", "DELETE", token); true
    } catch (e: Throwable) { (e.message ?: "").contains("HTTP 404") }

    /** Every file whose name starts with prefix: the lease needs this, nothing else does. */
    @Synchronized override fun list(prefix: String): List<RemoteFile> {
        val q = URLEncoder.encode("name contains '" + prefix + "' and trashed=false", "UTF-8")
        val r = String(http("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&orderBy=modifiedTime%20desc&pageSize=1000&fields=files(id,name,modifiedTime,size)", "GET", token))
        val a = JSONObject(r).optJSONArray("files") ?: return emptyList()
        val out = ArrayList<RemoteFile>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val n = o.optString("name", "")
            if (!n.startsWith(prefix)) continue
            out.add(RemoteFile(n, o.optString("id", ""), rfcMs(o.optString("modifiedTime", "")), o.optLong("size", 0)))
        }
        out.sortByDescending { it.modified }
        return out
    }

    @Synchronized override fun delete(name: String): Boolean {
        val id = ids[name] ?: meta(name)?.second ?: return false
        return try {
            http("https://www.googleapis.com/drive/v3/files/$id", "DELETE", token)
            ids.remove(name); cache?.edit()?.remove("drive_id_$name")?.apply()
            true
        } catch (e: Throwable) {
            if ((e.message ?: "").contains("HTTP 404")) { ids.remove(name); cache?.edit()?.remove("drive_id_$name")?.apply(); true } else false
        }
    }

    private fun resumable(name: String, data: ByteArray, mime: String): String = resumableMeta(name, data, mime).second

    @Synchronized private fun resumableMeta(name: String, data: ByteArray, mime: String): Pair<String, String> {
        val init = url("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,modifiedTime").openConnection() as HttpURLConnection
        init.requestMethod = "POST"; init.doOutput = true
        init.connectTimeout = 30000; init.readTimeout = 180000
        init.setRequestProperty("Authorization", "Bearer $token")
        init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        init.setRequestProperty("X-Upload-Content-Type", mime)
        init.setRequestProperty("X-Upload-Content-Length", data.size.toString())
        init.outputStream.use { it.write(("{\"name\":" + Jw.esc(name) + ",\"parents\":[\"appDataFolder\"]}").toByteArray()) }
        val code = init.responseCode
        if (code !in 200..299) throw RuntimeException("HTTP $code (resumable init)")
        val loc = init.getHeaderField("Location") ?: throw RuntimeException("no upload location")
        val put = url(loc).openConnection() as HttpURLConnection
        put.requestMethod = "PUT"; put.doOutput = true
        put.connectTimeout = 30000; put.readTimeout = 600000
        put.setRequestProperty("Content-Type", mime)
        put.setRequestProperty("Content-Length", data.size.toString())
        put.outputStream.use { it.write(data) }
        val c2 = put.responseCode
        val body = (if (c2 in 200..299) put.inputStream else put.errorStream)?.readBytes() ?: ByteArray(0)
        if (c2 !in 200..299) throw RuntimeException("HTTP $c2 (resumable upload)")
        val o = JSONObject(String(body))
        return o.optString("id", "") to o.optString("modifiedTime", "")
    }
}

/** Settings that take part in sync: everything the legacy backup synced except device-local secrets and state. */
val NO_SYNC_KEYS = setOf("pin", "bio", "locked", "place_asked", "welcome_done", "lang_chosen", "tour_done", "device_id", "sync_settings_base", "sync_settings_u")
fun syncableKey(k: String) = k !in NO_SYNC_KEYS && !k.startsWith("last_") && !k.startsWith("pend_") && !k.startsWith("web_") && !k.startsWith("sync_") && !k.startsWith("base_")

data class PrefVal(val t: String, val v: Any, val u: Long)

class MergeEngine(val ctx: Context, val store: Store, private val realRemote: Remote, val en: Boolean, val log: (String) -> Unit = {},
                  prefsOverride: SharedPreferences? = null, private val baseDir: File? = null,
                  val leaseSettleMs: Long = 300L) {
    private var remote: Remote = realRemote
    private var legacyMode = false
    private var legacyDir: File? = null
    val p: SharedPreferences = prefsOverride ?: prefs(ctx)
    val mediaDir: File = File(baseDir ?: ctx.filesDir, "media").apply { mkdirs() }
    val safetyDir: File = File(baseDir ?: ctx.filesDir, "safety").apply { mkdirs() }
    var pushedBytes = 0L
    var pulledBytes = 0L

    fun deviceId(): String {
        var d = p.getString("device_id", null)
        if (d == null) { d = Uid.rand().substring(0, 8); p.edit().putString("device_id", d).apply() }
        return d
    }

    // ---------------- upgrade safety: repair what the 1.8.1 race left behind ----------------
    private fun note(s: String) { SyncInfo.diag = (SyncInfo.diag + " | " + s).trim(' ', '|') }

    /** What a scan of every manifest.json on the remote found. */
    class ManifestScan(val count: Int, val parsed: List<Pair<String, Manifest>>, val allRead: Boolean)

    /**
     * Read EVERY manifest.json and union them into [m]: a duplicate may index a uid the newest one dropped.
     * Larger u wins, tombstones are kept. Nothing is deleted here.
     */
    private fun unionManifests(m: Manifest): ManifestScan {
        val files = try { realRemote.list(SYNC_MANIFEST) } catch (e: Throwable) { return ManifestScan(1, emptyList(), false) }
        if (files.size <= 1) return ManifestScan(files.size, emptyList(), true)
        var merged = 0
        var allRead = true
        val parsed = ArrayList<Pair<String, Manifest>>()
        for (f in files) {
            val bytes = try { realRemote.getById(f.id) } catch (e: Throwable) { null }
            val other = if (bytes == null) null else try { Manifest.parse(String(bytes, Charsets.UTF_8)) } catch (e: Throwable) { null }
            if (other == null) { allRead = false; log("manifest " + f.id + " unreadable"); continue }
            parsed.add(f.id to other)
            for ((uid, me) in other.entries) {
                val have = m.entries[uid]
                if (have == null || me.u > have.u) { m.entries[uid] = me; merged++ }
            }
            for ((sha, size) in other.media) if (m.media[sha] == null) m.media[sha] = size
        }
        log("duplicate manifests: " + files.size + ", merged " + merged + " entries, all readable=" + allRead)
        if (merged > 0) note("merged " + merged + " entries from " + files.size + " manifests")
        return ManifestScan(files.size, parsed, allRead)
    }

    /**
     * Delete redundant manifest.json files ONLY after the merged manifest was written and re-read, and only
     * when it covers every uid each duplicate indexed. An unreadable duplicate means no deletes at all.
     */
    private fun dropDuplicates(scan: ManifestScan, writtenId: String?) {
        if (scan.count <= 1) return
        if (!scan.allRead) { log("duplicate manifests kept: at least one is unreadable"); return }
        if (writtenId == null) { log("duplicate manifests kept: the file we wrote has no id"); return }
        val written = try { realRemote.getById(writtenId)?.let { Manifest.parse(String(it, Charsets.UTF_8)) } } catch (e: Throwable) { null }
        if (written == null) { log("duplicate manifests kept: the manifest we wrote could not be re-read"); return }
        var dropped = 0
        for ((id, m) in scan.parsed) {
            if (id == writtenId) continue
            var covered = true
            for ((uid, me) in m.entries) {
                val w = written.entries[uid]
                if (w == null || w.u < me.u) { covered = false; break }
            }
            if (!covered) { log("duplicate manifest " + id + " kept: not every uid is covered"); continue }
            if (realRemote.deleteById(id)) dropped++
        }
        if (dropped > 0) note("removed " + dropped + " redundant duplicate manifest(s)")
        log("duplicate manifests: dropped " + dropped)
    }

    /** Adopt entry files that no manifest indexes: written before a crash, or clobbered by the 1.8.1 race. */
    private fun adoptOrphans(m: Manifest) {
        val files = try { realRemote.list("entries__") } catch (e: Throwable) { return }
        var added = 0
        for (f in files) {
            val uid = f.name.removePrefix("entries__").removeSuffix(".json")
            if (uid.isEmpty() || m.entries.containsKey(uid)) continue
            val bytes = try { realRemote.getById(f.id) } catch (e: Throwable) { null } ?: continue
            val le = try { parseEntry(uid, String(bytes, Charsets.UTF_8)) } catch (e: Throwable) { continue }
            m.entries[uid] = MEntry(le.u, if (le.d) tombHash(uid) else entryHash(le), le.d)
            added++
        }
        log("orphan scan: " + files.size + " entry files, " + added + " not indexed")
        if (added > 0) note("recovered " + added + " unindexed entries")
    }

    // ---------------- single writer: the lease (SYNC-SPEC addendum A1) ----------------
    class Lease(val name: String, val token: String) { @Volatile var done = false }

    private fun lockJson(token: String, exp: Long) = "{\"token\":" + Jw.esc(token) + ",\"device\":" + Jw.esc(deviceId()) +
        ",\"at\":" + System.currentTimeMillis() + ",\"exp\":" + exp + "}"

    /**
     * One writer at a time. Creates lock__<token>.json, waits for the listing to settle, and wins only if it
     * holds the oldest live lock. Returns null when another device is syncing: busy, nothing else written.
     */
    private fun acquireLease(): Lease? {
        val token = Uid.rand()
        val name = LEASE_PREFIX + token + ".json"
        realRemote.put(name, lockJson(token, System.currentTimeMillis() + LEASE_TTL_MS).toByteArray(Charsets.UTF_8))
        try { Thread.sleep(leaseSettleMs) } catch (e: InterruptedException) {}
        val now = System.currentTimeMillis()
        val locks = try { realRemote.list(LEASE_PREFIX) } catch (e: Throwable) {
            // no confirmed lease, so no write: drop our lock and fail the sync honestly
            try { realRemote.delete(name) } catch (e2: Throwable) {}
            log("lease list failed: " + e.message)
            throw e
        }
        val live = locks.filter { it.modified + LEASE_TTL_MS > now }
        val winner = live.minWithOrNull(compareBy<RemoteFile>({ it.modified }, { it.name }))
        if (winner != null && winner.name != name) {
            try { realRemote.delete(name) } catch (e: Throwable) {}
            log("lease busy: another device holds " + winner.name)
            return null
        }
        for (l in locks) if (l.name != name && l.modified + LEASE_TTL_MS <= now) { try { realRemote.delete(l.name) } catch (e: Throwable) {} }
        val lease = Lease(name, token)
        val t = Thread {
            while (!lease.done) {
                try { Thread.sleep(LEASE_RENEW_MS) } catch (e: InterruptedException) { return@Thread }
                if (lease.done) return@Thread
                try { realRemote.put(lease.name, lockJson(lease.token, System.currentTimeMillis() + LEASE_TTL_MS).toByteArray(Charsets.UTF_8)) }
                catch (e: Throwable) { log("lease renew failed: " + e.message) }
            }
        }
        t.isDaemon = true; t.name = "sync-lease"; t.start()
        return lease
    }

    private fun releaseLease(lease: Lease) {
        lease.done = true
        try { realRemote.delete(lease.name) } catch (e: Throwable) { log("lease release failed: " + e.message) }
    }

    // ---------------- settings ----------------
    fun localSettings(): LinkedHashMap<String, PrefVal> {
        val out = LinkedHashMap<String, PrefVal>()
        val now = System.currentTimeMillis()
        for ((k, v) in p.all) {
            if (!syncableKey(k)) continue
            val t = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is String -> "s"; else -> null } ?: continue
            out[k] = PrefVal(t, v!!, now)
        }
        return out
    }
    private fun baseSettings(): MutableMap<String, PrefVal> {
        val out = HashMap<String, PrefVal>()
        val s = p.getString("sync_settings_base", null) ?: return out
        try {
            val o = JSONObject(s)
            for (k in o.keys()) {
                val a = o.getJSONObject(k)
                val t = a.getString("t")
                val v: Any = when (t) { "b" -> a.getBoolean("v"); "i" -> a.getInt("v"); "l" -> a.getLong("v"); "f" -> a.getDouble("v").toFloat(); else -> a.getString("v") }
                out[k] = PrefVal(t, v, a.optLong("u", 0))
            }
        } catch (e: Throwable) {}
        return out
    }
    private fun saveBaseSettings(m: Map<String, PrefVal>) {
        val o = JSONObject()
        for ((k, pv) in m) {
            val a = JSONObject()
            a.put("t", pv.t); a.put("u", pv.u)
            when (pv.t) { "b" -> a.put("v", pv.v as Boolean); "i" -> a.put("v", pv.v as Int); "l" -> a.put("v", pv.v as Long); "f" -> a.put("v", (pv.v as Float).toDouble()); else -> a.put("v", pv.v as String) }
            o.put(k, a)
        }
        p.edit().putString("sync_settings_base", o.toString()).apply()
    }
    private fun uMap(): HashMap<String, Long> {
        val out = HashMap<String, Long>()
        try {
            val o = JSONObject(p.getString("sync_settings_u", "{}") ?: "{}")
            for (k in o.keys()) out[k] = o.getLong(k)
        } catch (e: Throwable) {}
        return out
    }
    private fun saveUMap(m: Map<String, Long>) {
        val o = JSONObject(); for ((k, v) in m) o.put(k, v)
        p.edit().putString("sync_settings_u", o.toString()).apply()
    }

    // ---------------- safety ----------------
    fun safetyBackup(): File? {
        return try {
            try { store.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).close() } catch (e: Throwable) {}
            val f = File(safetyDir, java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + "-before-merge.zip")
            ZipOutputStream(f.outputStream()).use { z ->
                z.putNextEntry(ZipEntry("settings.json")); z.write(settingsJson(ctx).toByteArray()); z.closeEntry()
                val db = File(store.readableDatabase.path)
                if (db.exists()) { z.putNextEntry(ZipEntry("db")); db.inputStream().use { it.copyTo(z) }; z.closeEntry() }
            }
            safetyDir.listFiles()?.sortedByDescending { it.name }?.drop(5)?.forEach { it.delete() }
            f
        } catch (e: Throwable) { log("safety backup failed: " + e.message); null }
    }

    // ---------------- main ----------------
    fun run(): String {
        try { (realRemote as? DriveRemote)?.let { SyncInfo.diag = it.diag() } } catch (e: Throwable) { SyncInfo.diag = "" }
        var attempt = 0
        var lastErr = ""
        while (attempt < 3) {
            attempt++
            try {
                val r = onePass(attempt)
                if (r != "retry") return r
            } catch (e: Throwable) {
                lastErr = e.message ?: e.javaClass.simpleName
                log("sync attempt $attempt failed: $lastErr")
                if (attempt >= 3) throw RuntimeException(lastErr)
            }
        }
        return "failed"
    }

    private fun onePass(attempt: Int): String {
        remote = realRemote; legacyMode = false
        val manifestMeta = remote.meta(SYNC_MANIFEST)
        if (manifestMeta == null && realRemote.meta(SYNC_LEGACY) != null) {
            val ov = try { buildLegacyOverlay() } catch (e: Throwable) { log("legacy import failed: " + e.message); null }
            if (ov == null) return "failed"
            remote = ov; legacyMode = true
        }
        val baseMt = p.getString("sync_mt", null)
        val local = store.syncRows()
        val base = store.baseMap()
        val tombs = store.tombMap()
        val localMap = LinkedHashMap<String, LocalEntry>()
        for (e in local) localMap[e.uid] = e
        val journals = store.journals()
        val jSort = HashMap<Long, Int>(); journals.forEachIndexed { i, j -> jSort[j.id] = i }
        val jBase = HashMap<String, String>()
        val jBases = p.getString("sync_journal_base", null)
        if (jBases != null) try { val o = JSONObject(jBases); for (k in o.keys()) jBase[k] = o.getString(k) } catch (e: Throwable) {}

        val entriesDirty = local.any { base[it.uid] != entryHash(it) } || tombs.any { base[it.key] != tombHash(it.key) }
        val journalsDirty = journals.any { jj -> jBase[jj.uid] != journalHash(jj, jSort[jj.id] ?: 0) }
        val settingsLocal = localSettings()
        val baseS = baseSettings()
        val settingsDirty = settingsLocal.any { (k, v) -> baseS[k] == null || baseS[k]!!.v != v.v }

        if (manifestMeta == null && !legacyMode && local.isEmpty() && tombs.isEmpty()) {
            // nothing here and nothing in the new format: only the legacy zip can help, and that is the restore screen's job
            return "empty"
        }
        // the up-to-date shortcut must not hide a damaged remote: more than one manifest.json means repair
        if (manifestMeta?.first == baseMt && !entriesDirty && !journalsDirty && !settingsDirty) {
            val dupes = try { realRemote.list(SYNC_MANIFEST).size } catch (e: Throwable) { 1 }
            if (dupes <= 1) return "idle"
        }

        // ---- single writer from here on: nothing is written before the lease is won ----
        val lease = acquireLease() ?: return "busy"
        try {
            return lockedPass(manifestMeta, local, localMap, base, tombs, journals, jSort, jBase, settingsLocal, baseS)
        } finally { releaseLease(lease) }
    }

    /** The merge itself. Only the lease holder ever runs this. */
    private fun lockedPass(manifestMeta: Pair<String, String>?, local: List<LocalEntry>, localMap: LinkedHashMap<String, LocalEntry>,
                           base: HashMap<String, String>, tombs: HashMap<String, Long>, journals: List<J>, jSort: HashMap<Long, Int>,
                           jBase: HashMap<String, String>, settingsLocal: LinkedHashMap<String, PrefVal>,
                           baseS: MutableMap<String, PrefVal>): String {
        val manifest = remote.get(SYNC_MANIFEST)?.let { try { Manifest.parse(String(it, Charsets.UTF_8)) } catch (e: Throwable) { null } } ?: Manifest()
        // Upgrade safety: 1.8.1 could leave a duplicate manifest.json and entry files no manifest indexes.
        // Merge first, never delete: the union below is what gets committed at the end of this pass.
        val scan = unionManifests(manifest)
        val orphanScan = !p.getBoolean("sync_repair_done", false)
        // scan for unindexed entry files once per install, and again whenever the remote still has duplicates
        if (orphanScan || scan.count > 1) adoptOrphans(manifest)
        val remoteJournals = readRemoteJournals()
        val remoteSettings = readRemoteSettings()

        // ---------- decide per entry ----------
        val pull = LinkedHashMap<String, MEntry>()
        val push = LinkedHashMap<String, LocalEntry>()
        val pushTomb = LinkedHashMap<String, Long>()
        val del = ArrayList<String>()
        val conflictFromRemote = ArrayList<String>()
        val conflictFromLocal = ArrayList<LocalEntry>()
        val uids = LinkedHashSet<String>()
        uids.addAll(localMap.keys); uids.addAll(tombs.keys); uids.addAll(manifest.entries.keys); uids.addAll(base.keys)

        for (uid in uids) {
            val L = localMap[uid]
            val Lu = tombs[uid]
            val R = manifest.entries[uid]
            val B = base[uid]
            val lHash = if (L != null) entryHash(L) else if (Lu != null) tombHash(uid) else null
            if (lHash != null && R != null && R.h == lHash) continue                       // already the same
            if (lHash == null && R == null) continue
            if (lHash == null && R != null) {                                               // remote only
                if (!R.d) pull[uid] = R
                continue
            }
            if (lHash != null && R == null) {                                               // local only: never drop it
                if (L != null) push[uid] = L else pushTomb[uid] = Lu!!
                continue
            }
            val localChanged = B != lHash
            val remoteChanged = B != R!!.h
            if (!localChanged) {                                                            // only remote changed
                if (R.d) del.add(uid) else pull[uid] = R
                continue
            }
            if (!remoteChanged) {                                                           // only local changed
                if (L != null) push[uid] = L else pushTomb[uid] = Lu!!
                continue
            }
            // both sides changed since the last sync
            if (L == null) {                                                                // local tombstone vs remote edit
                if (Lu!! >= R.u) pushTomb[uid] = Lu
                else { pull[uid] = R; store.clearTomb(uid) }
            } else if (R.d) {                                                               // remote tombstone vs local edit
                if (R.u > L.u) del.add(uid) else push[uid] = L
            } else if (L.u >= R.u) {                                                        // both live: bigger u keeps the uid
                push[uid] = L
                conflictFromRemote.add(uid)
            } else {
                pull[uid] = R
                conflictFromLocal.add(L)
            }
        }

        val firstMerge = p.getBoolean("sync_first_done", false).not()
        val willOverwrite = del.isNotEmpty() || pull.keys.any { localMap.containsKey(it) }
        if (firstMerge || willOverwrite) {
            val f = safetyBackup()
            if (f == null) return "failed"
            log("safety: " + f.name)
        }

        // ---------- apply remote -> local ----------
        for ((uid, me) in pull) {
            val bytes = remote.get(entryName(uid)) ?: continue
            pulledBytes += bytes.size
            val le = parseEntry(uid, String(bytes, Charsets.UTF_8))
            val withPaths = resolveMedia(le)
            store.syncUpsert(withPaths)
            store.clearTomb(uid)
        }
        for (uid in del) store.hardDeleteUid(uid)

        // ---------- conflicts ----------
        for (uid in conflictFromRemote) {
            val bytes = remote.get(entryName(uid)) ?: continue
            val rle = resolveMedia(parseEntry(uid, String(bytes, Charsets.UTF_8)))
            val copy = conflictCopy(rle)
            store.syncUpsert(copy)
            push[copy.uid] = copy
        }
        for (l in conflictFromLocal) {
            val copy = conflictCopy(l)
            store.syncUpsert(copy)
            push[copy.uid] = copy
        }

        // first merge against the legacy zip: the new-format files do not exist yet, so everything goes up once
        if (legacyMode) for (e in store.syncRows()) push[e.uid] = e

        // ---------- push local -> remote ----------
        val newMedia = LinkedHashMap<String, Long>()
        for ((uid, e) in push) {
            for (m in e.media) if (manifest.media[m.sha] == null && newMedia[m.sha] == null) {
                val f = File(m.path)
                if (f.exists()) {
                    remote.put("media__${m.sha}.bin", f.readBytes(), "application/octet-stream")
                    pushedBytes += f.length()
                    newMedia[m.sha] = f.length()
                }
            }
            val body = entryJson(e).toByteArray(Charsets.UTF_8)
            remote.put(entryName(uid), body)
            pushedBytes += body.size
        }
        for ((uid, at) in pushTomb) remote.put(entryName(uid), tombJson(uid, at).toByteArray(Charsets.UTF_8))

        // ---------- journals ----------
        val mergedJournals = mergeJournals(journals, jSort, remoteJournals)
        val journalsJson = journalsToJson(mergedJournals)
        val jHash = Uid.sha1(journalsJson)
        if (jHash != manifest.journalsHash) {
            remote.put(SYNC_JOURNALS, journalsJson.toByteArray(Charsets.UTF_8))
            manifest.journalsHash = jHash
            manifest.journalsU = System.currentTimeMillis()
        }
        applyJournals(mergedJournals)
        val jb = JSONObject()
        for (j in store.journals()) jb.put(j.uid, journalHash(j, store.journals().indexOfFirst { it.id == j.id }))

        // ---------- settings ----------
        val mergedSettings = mergeSettings(settingsLocal, baseS, remoteSettings)
        val settingsOut = settingsToJson(mergedSettings)
        val sHash = Uid.sha1(settingsOut)
        if (sHash != manifest.settingsHash) {
            remote.put(SYNC_SETTINGS, settingsOut.toByteArray(Charsets.UTF_8))
            manifest.settingsHash = sHash
            manifest.settingsU = System.currentTimeMillis()
        }
        applySettingsMerged(mergedSettings)
        saveBaseSettings(mergedSettings)

        // ---------- manifest (the commit point) ----------
        val after = store.syncRows()
        val finalEntries = LinkedHashMap<String, MEntry>(manifest.entries)
        for (e in after) finalEntries[e.uid] = MEntry(e.u, entryHash(e), false)
        for ((uid, at) in store.tombMap()) finalEntries[uid] = MEntry(at, tombHash(uid), true)
        for (uid in del) if (finalEntries[uid] != null) finalEntries[uid] = MEntry(finalEntries[uid]!!.u, finalEntries[uid]!!.h, true)

        val nowMt = remote.meta(SYNC_MANIFEST)?.first
        if (nowMt != manifestMeta?.first) return "retry"                     // another device committed meanwhile

        manifest.entries.clear(); manifest.entries.putAll(finalEntries)
        for ((sha, size) in newMedia) manifest.media[sha] = size
        for ((sha, size) in remoteMediaSizes()) if (manifest.media[sha] == null) manifest.media[sha] = size
        manifest.rev = manifest.rev + 1
        manifest.updated = System.currentTimeMillis()
        manifest.device = deviceId()
        // G1: baseMan is the metadata of the file this device wrote, never the result of a name lookup
        val wrote = remote.putMeta(SYNC_MANIFEST, manifest.json().toByteArray(Charsets.UTF_8))
        val wroteMt = wrote?.first?.takeIf { it.isNotEmpty() }
        if (orphanScan) p.edit().putBoolean("sync_repair_done", true).apply()
        // only now, with the merged manifest written and re-read, may redundant duplicates go
        dropDuplicates(scan, wrote?.second)

        // ---------- local sync state ----------
        for ((uid, me) in finalEntries) store.setBase(uid, me.h)
        for (uid in base.keys) if (!finalEntries.containsKey(uid)) store.clearBase(uid)
        p.edit().putString("sync_mt", wroteMt ?: nowMt ?: "")
            .putLong("sync_rev", manifest.rev)
            .putString("sync_journal_base", jb.toString())
            .putBoolean("sync_first_done", true)
            .putLong("last_sync", System.currentTimeMillis())
            .apply()
        return "ok"
    }

    private fun remoteMediaSizes(): Map<String, Long> = emptyMap()

    /** SYNC-SPEC section 6: the legacy zip, imported into a temp store, acts as the remote snapshot. */
    private fun buildLegacyOverlay(): Remote? {
        val zipBytes = realRemote.get(SYNC_LEGACY) ?: return null
        pulledBytes += zipBytes.size
        val dir = File(ctx.cacheDir, "legacy-import").apply { deleteRecursively(); mkdirs() }
        val md = File(dir, "media").apply { mkdirs() }
        val dbf = File(dir, "legacy.db")
        java.util.zip.ZipInputStream(zipBytes.inputStream()).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name == "db") dbf.outputStream().use { z.copyTo(it) }
                else if (e.name.startsWith("media/")) File(md, File(e.name).name).outputStream().use { z.copyTo(it) }
                e = z.nextEntry
            }
        }
        if (!dbf.exists()) return null
        val ls = Store(ctx, dbf.path)
        try {
            for (m in ls.media(null)) ls.fixMediaPath(m.id, File(md, File(m.path).name).absolutePath)
            val rows = ls.syncRows()
            val man = Manifest()
            val files = HashMap<String, ByteArray>()
            for (e in rows) {
                man.entries[e.uid] = MEntry(e.u, entryHash(e), false)
                files[entryName(e.uid)] = entryJson(e).toByteArray(Charsets.UTF_8)
                for (m in e.media) files["media__${m.sha}.bin"] = File(m.path).readBytes()
            }
            val js = ls.journals().mapIndexed { i, j -> RemoteJournal(j.uid, j.name, j.color, i, j.u, false) }
            files[SYNC_JOURNALS] = journalsToJson(js).toByteArray(Charsets.UTF_8)
            files[SYNC_MANIFEST] = man.json().toByteArray(Charsets.UTF_8)
            return object : Remote {
                override fun meta(name: String) = if (name == SYNC_MANIFEST) null else realRemote.meta(name)
                override fun get(name: String): ByteArray? = if (name == SYNC_SETTINGS) null else (files[name] ?: realRemote.get(name))
                override fun put(name: String, data: ByteArray, mime: String) = realRemote.put(name, data, mime)
            }
        } finally { ls.close(); legacyDir = dir }
    }

    private fun entryName(uid: String) = "entries__$uid.json"

    fun parseEntry(uid: String, s: String): LocalEntry {
        val o = JSONObject(s)
        val media = ArrayList<LocalMedia>()
        o.optJSONArray("media")?.let { a ->
            for (i in 0 until a.length()) {
                val m = a.getJSONObject(i)
                media.add(LocalMedia(m.optString("sha"), m.optString("name"), m.optString("kind"), m.optLong("size")))
            }
        }
        val tags = ArrayList<String>()
        o.optJSONArray("tags")?.let { a -> for (i in 0 until a.length()) tags.add(a.getString(i)) }
        return LocalEntry(uid, o.optString("j"), o.optString("title"), o.optString("body"), o.optString("spans"),
            o.optLong("created"), o.optLong("u"), o.optInt("fav") == 1, o.optInt("arch") == 1, o.optInt("trash") == 1,
            o.optString("place"), tags, media, o.optString("conflictOf"), o.optInt("d") == 1)
    }

    /** Make sure every media sha in an entry exists on this device, downloading what is missing. */
    private fun resolveMedia(le: LocalEntry): LocalEntry {
        if (le.media.isEmpty()) return le
        val out = ArrayList<LocalMedia>(le.media.size)
        for (m in le.media) {
            val ext = m.name.substringAfterLast('.', "").ifEmpty { "bin" }
            val f = File(mediaDir, "${m.sha}.$ext")
            if (!f.exists()) {
                val bytes = remote.get("media__${m.sha}.bin")
                if (bytes != null) { f.outputStream().use { it.write(bytes) }; pulledBytes += bytes.size }
            }
            out.add(m.copy(path = if (f.exists()) f.absolutePath else ""))
        }
        return le.copy(media = out.filter { it.path.isNotEmpty() })
    }

    private fun conflictCopy(src: LocalEntry): LocalEntry {
        val prefix = if (en) "[conflict] " else "[تعارض] "
        val now = maxOf(System.currentTimeMillis(), src.u + 1)
        return src.copy(
            uid = Uid.rand(), title = if (src.title.startsWith(prefix)) src.title else prefix + src.title,
            tags = (src.tags + "conflict").distinct(), conflictOf = src.uid, u = now, localId = 0L
        )
    }

    // ---------------- journals ----------------
    private fun readRemoteJournals(): List<RemoteJournal> {
        val b = remote.get(SYNC_JOURNALS) ?: return emptyList()
        val out = ArrayList<RemoteJournal>()
        try {
            val a = JSONObject(String(b, Charsets.UTF_8)).optJSONArray("journals") ?: return emptyList()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(RemoteJournal(o.optString("uid"), o.optString("name"), o.optLong("color"), o.optInt("sort"), o.optLong("u"), o.optInt("d") == 1))
            }
        } catch (e: Throwable) {}
        return out
    }
    private fun journalsToJson(l: List<RemoteJournal>): String {
        val sb = StringBuilder("{\"journals\":[")
        sb.append(l.joinToString(",") { j ->
            "{\"uid\":" + Jw.esc(j.uid) + ",\"name\":" + Jw.esc(j.name) + ",\"color\":" + j.color + ",\"sort\":" + j.sort + ",\"u\":" + j.u + ",\"d\":" + (if (j.d) 1 else 0) + "}"
        })
        return sb.append("]}").toString()
    }
    private fun mergeJournals(local: List<J>, sort: Map<Long, Int>, remoteJ: List<RemoteJournal>): List<RemoteJournal> {
        val byUid = LinkedHashMap<String, RemoteJournal>()
        val liveUids = store.syncRows().map { it.journalUid }.toSet()
        for (j in local) byUid[j.uid] = RemoteJournal(j.uid, j.name, j.color, sort[j.id] ?: 0, j.u, false)
        for (r in remoteJ) {
            val have = byUid[r.uid]
            if (have == null) { if (!(r.d && r.uid !in liveUids)) byUid[r.uid] = r }
            else if (r.u > have.u) { if (r.d && r.uid !in liveUids) byUid.remove(r.uid) else byUid[r.uid] = r }
        }
        return byUid.values.sortedBy { it.sort }
    }
    private fun applyJournals(l: List<RemoteJournal>) {
        for (j in l) {
            val have = store.journals().firstOrNull { it.uid == j.uid }
            if (have == null) store.journalIdForUid(j.uid, j.name, j.color)
            else if (have.name != j.name || have.color != j.color) store.setJournalMeta(have.id, j.name, j.color, j.u)
        }
    }

    // ---------------- settings merge ----------------
    private fun readRemoteSettings(): Map<String, PrefVal> {
        val out = HashMap<String, PrefVal>()
        val b = remote.get(SYNC_SETTINGS) ?: return out
        try {
            val o = JSONObject(String(b, Charsets.UTF_8)).optJSONObject("prefs") ?: return out
            for (k in o.keys()) {
                val a = o.getJSONObject(k)
                val t = a.optString("t", "s")
                val v: Any = when (t) { "b" -> a.optBoolean("v"); "i" -> a.optInt("v"); "l" -> a.optLong("v"); "f" -> a.optDouble("v").toFloat(); else -> a.optString("v") }
                out[k] = PrefVal(t, v, a.optLong("u", 0))
            }
        } catch (e: Throwable) {}
        return out
    }
    private fun settingsToJson(m: Map<String, PrefVal>): String {
        val sb = StringBuilder("{\"prefs\":{")
        sb.append(m.keys.sorted().joinToString(",") { k ->
            val pv = m[k]!!
            val v = when (pv.t) { "b" -> pv.v.toString(); "i", "l" -> pv.v.toString(); "f" -> pv.v.toString(); else -> Jw.esc(pv.v as String) }
            Jw.esc(k) + ":{\"t\":" + Jw.esc(pv.t) + ",\"v\":" + v + ",\"u\":" + pv.u + "}"
        })
        return sb.append("}}").toString()
    }
    private fun mergeSettings(local: Map<String, PrefVal>, base: Map<String, PrefVal>, remoteS: Map<String, PrefVal>): LinkedHashMap<String, PrefVal> {
        val us = uMap()
        val out = LinkedHashMap<String, PrefVal>()
        val keys = LinkedHashSet<String>(); keys.addAll(local.keys); keys.addAll(remoteS.keys); keys.addAll(base.keys)
        for (k in keys) {
            val L = local[k]; val B = base[k]; val R = remoteS[k]
            val localChanged = L != null && (B == null || B.v != L.v)
            val uL = if (localChanged) maxOf(System.currentTimeMillis(), (us[k] ?: 0L) + 1, R?.u ?: 0L) else (B?.u ?: 0L)
            if (localChanged) us[k] = uL
            val winner = when {
                L == null -> R
                R == null -> L.copy(u = uL)
                !localChanged -> R
                else -> if (uL > R.u) L.copy(u = uL) else R
            } ?: continue
            out[k] = winner
        }
        saveUMap(us)
        return out
    }
    private fun applySettingsMerged(m: Map<String, PrefVal>) {
        val e = p.edit()
        val cur = localSettings()
        for ((k, pv) in m) {
            val have = cur[k]
            if (have != null && have.v == pv.v && have.t == pv.t) continue
            when (pv.t) {
                "b" -> e.putBoolean(k, pv.v as Boolean)
                "i" -> e.putInt(k, (pv.v as Number).toInt())
                "l" -> e.putLong(k, (pv.v as Number).toLong())
                "f" -> e.putFloat(k, (pv.v as Number).toFloat())
                else -> e.putString(k, pv.v as String)
            }
        }
        e.commit()
    }
}

/** Size report for the settings screen: how much the last sync moved. */
object SyncInfo {
    var lastPushed = 0L
    var lastPulled = 0L
    var lastResult = ""
    var diag = ""
    var lastError by mutableStateOf("")
}
