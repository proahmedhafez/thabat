package com.ahmed.yawmiyati

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

class J(val id: Long, val name: String, val color: Long, val uid: String = "", val u: Long = 0L)
class E(val id: Long, val journalId: Long, val title: String, val body: String, val created: Long, val edited: Long, val fav: Boolean, val deleted: Boolean, val spans: String = "", val archived: Boolean = false, val place: String = "", val uid: String = "", val u: Long = 0L)
class M(val id: Long, val entryId: Long, val path: String, val kind: String, val name: String, val created: Long)

/** Global ids used by merge sync (SYNC-SPEC v1). Local int ids stay local and are never sent. */
object Uid {
    private val rnd = SecureRandom()
    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun rand(): String { val b = ByteArray(16); rnd.nextBytes(b); return hex(b) }
    fun sha256(s: String): String = hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)))
    fun sha1(s: String): String = hex(MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8)))
    fun forEntry(created: Long, journalName: String) = sha256("e|" + created + "|" + journalName.lowercase()).substring(0, 32)
    fun forJournal(name: String) = sha256("j|" + name.lowercase()).substring(0, 32)
}

class Store(ctx: Context, dbName: String = "yawmiyati.db") : SQLiteOpenHelper(ctx, dbName, null, 5) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE journals(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL, sort INTEGER NOT NULL, uid TEXT NOT NULL DEFAULT '', u INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, journal_id INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, created INTEGER NOT NULL, edited INTEGER NOT NULL, fav INTEGER NOT NULL DEFAULT 0, deleted INTEGER NOT NULL DEFAULT 0, spans TEXT NOT NULL DEFAULT '', archived INTEGER NOT NULL DEFAULT 0, place TEXT NOT NULL DEFAULT '', uid TEXT NOT NULL DEFAULT '', u INTEGER NOT NULL DEFAULT 0, conflict_of TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE INDEX idx_entries_created ON entries(created)")
        db.execSQL("CREATE INDEX idx_entries_uid ON entries(uid)")
        db.execSQL("CREATE TABLE media(id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id INTEGER NOT NULL, path TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL, created INTEGER NOT NULL, sha TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE tags(entry_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(entry_id, tag))")
        db.execSQL("CREATE TABLE IF NOT EXISTS imported(src TEXT PRIMARY KEY)")
        syncTables(db)
        val name = "يومياتي"
        val cv = ContentValues().apply { put("name", name); put("color", 0xFFB36BFFL); put("sort", 0); put("uid", Uid.forJournal(name)); put("u", System.currentTimeMillis()) }
        db.insert("journals", null, cv)
    }
    private fun syncTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_base(uid TEXT PRIMARY KEY, hash TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_tomb(uid TEXT PRIMARY KEY, deleted_at INTEGER NOT NULL)")
    }
    private fun v2(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN spans TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE TABLE media(id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id INTEGER NOT NULL, path TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL, created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE tags(entry_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(entry_id, tag))")
    }
    private fun v3(db: SQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS imported(src TEXT PRIMARY KEY)") }
    private fun v4(db: SQLiteDatabase) { db.execSQL("ALTER TABLE entries ADD COLUMN archived INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE entries ADD COLUMN place TEXT NOT NULL DEFAULT ''") }

    /** v5: merge sync — global uids, per-row updated stamps, local sync state. Existing rows keep all their data. */
    private fun v5(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE entries ADD COLUMN u INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE entries ADD COLUMN conflict_of TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE journals ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE journals ADD COLUMN u INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE media ADD COLUMN sha TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_uid ON entries(uid)")
        syncTables(db)
        fillUids(db)
    }

    /**
     * Deterministic uids for rows that predate this feature: both devices derive the same value for the
     * same legacy row, so the first merge matches them instead of duplicating.
     */
    private fun fillUids(db: SQLiteDatabase) {
        val used = HashSet<String>()
        db.rawQuery("SELECT id,name,uid FROM journals", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0); val name = c.getString(1); val have = c.getString(2) ?: ""
                val uid = if (have.isNotEmpty()) have else Uid.forJournal(name)
                if (used.add(uid)) db.execSQL("UPDATE journals SET uid=?, u=CASE WHEN u=0 THEN ? ELSE u END WHERE id=?", arrayOf(uid, System.currentTimeMillis(), id))
                else db.execSQL("UPDATE journals SET uid=? WHERE id=?", arrayOf(Uid.rand(), id))
            }
        }
        val names = HashMap<Long, String>()
        db.rawQuery("SELECT id,name FROM journals", null).use { c -> while (c.moveToNext()) names[c.getLong(0)] = c.getString(1) }
        val rows = ArrayList<Triple<Long, Long, Long>>()
        db.rawQuery("SELECT id,created,journal_id FROM entries WHERE uid='' OR uid IS NULL", null).use { c ->
            while (c.moveToNext()) rows.add(Triple(c.getLong(0), c.getLong(1), c.getLong(2)))
        }
        for ((id, created, jid) in rows) {
            var uid = Uid.forEntry(created, names[jid] ?: "")
            if (!used.add(uid)) uid = Uid.rand()
            db.execSQL("UPDATE entries SET uid=?, u=CASE WHEN u=0 THEN edited ELSE u END WHERE id=?", arrayOf(uid, id))
        }
        db.rawQuery("SELECT id FROM entries WHERE uid='' OR uid IS NULL", null).use { c -> while (c.moveToNext()) { val id = c.getLong(0); db.execSQL("UPDATE entries SET uid=? WHERE id=?", arrayOf(Uid.rand(), id)) } }
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) { if (o < 2) v2(db); if (o < 3) v3(db); if (o < 4) v4(db); if (o < 5) v5(db) }

    /** Mark a row as changed now. Never goes backwards: a new stamp is always greater than the old one. */
    private fun bump(db: SQLiteDatabase, table: String, id: Long): Long {
        val prev = db.rawQuery("SELECT u FROM $table WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        val nu = maxOf(System.currentTimeMillis(), prev + 1)
        db.execSQL("UPDATE $table SET u=? WHERE id=?", arrayOf(nu, id))
        Sync.dirty()
        return nu
    }
    fun touchEntry(id: Long) { bump(writableDatabase, "entries", id) }

    fun setArchived(id: Long, a: Boolean) { writableDatabase.update("entries", ContentValues().apply { put("archived", if (a) 1 else 0) }, "id=?", arrayOf(id.toString())); touchEntry(id) }
    fun setPlace(id: Long, p: String) { writableDatabase.update("entries", ContentValues().apply { put("place", p) }, "id=?", arrayOf(id.toString())); touchEntry(id) }

    fun journals(): List<J> {
        val out = ArrayList<J>()
        readableDatabase.rawQuery("SELECT id,name,color,uid,u FROM journals ORDER BY sort,id", null).use { c ->
            while (c.moveToNext()) out.add(J(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3) ?: "", c.getLong(4)))
        }
        return out
    }
    fun deleteJournal(id: Long) { writableDatabase.delete("journals", "id=?", arrayOf(id.toString())) }
    fun insJournal(id: Long, name: String, color: Long, sort: Int) { writableDatabase.insert("journals", null, ContentValues().apply { put("id", id); put("name", name); put("color", color); put("sort", sort); put("uid", Uid.forJournal(name)); put("u", System.currentTimeMillis()) }) }
    fun addJournal(name: String, color: Long): Long {
        val cv = ContentValues().apply { put("name", name); put("color", color); put("sort", journals().size); put("uid", Uid.rand()); put("u", System.currentTimeMillis()) }
        val id = writableDatabase.insert("journals", null, cv)
        Sync.dirty()
        return id
    }
    fun entries(journalId: Long?, deleted: Boolean): List<E> {
        val out = ArrayList<E>()
        val where = (if (journalId != null) "journal_id=? AND " else "") + "deleted=?"
        val args = (if (journalId != null) listOf(journalId.toString()) else emptyList()) + (if (deleted) "1" else "0")
        readableDatabase.rawQuery("SELECT id,journal_id,title,body,created,edited,fav,deleted,spans,archived,place,uid,u FROM entries WHERE $where ORDER BY created DESC", args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(E(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getLong(4), c.getLong(5), c.getInt(6) == 1, c.getInt(7) == 1, c.getString(8), c.getInt(9) == 1, c.getString(10) ?: "", c.getString(11) ?: "", c.getLong(12)))
        }
        return out
    }
    fun entry(id: Long): E? = readableDatabase.rawQuery("SELECT id,journal_id,title,body,created,edited,fav,deleted,spans,archived,place,uid,u FROM entries WHERE id=?", arrayOf(id.toString())).use { c ->
        if (c.moveToFirst()) E(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getLong(4), c.getLong(5), c.getInt(6) == 1, c.getInt(7) == 1, c.getString(8), c.getInt(9) == 1, c.getString(10) ?: "", c.getString(11) ?: "", c.getLong(12)) else null
    }
    fun insertEntry(journalId: Long, created: Long): Long {
        val cv = ContentValues().apply { put("journal_id", journalId); put("title", ""); put("body", ""); put("created", created); put("edited", created); put("uid", Uid.rand()); put("u", System.currentTimeMillis()) }
        val id = writableDatabase.insert("entries", null, cv)
        Sync.dirty()
        return id
    }
    fun updateEntry(id: Long, title: String, body: String, spans: String) {
        val cv = ContentValues().apply { put("title", title); put("body", body); put("spans", spans); put("edited", System.currentTimeMillis()) }
        writableDatabase.update("entries", cv, "id=?", arrayOf(id.toString()))
        touchEntry(id)
    }
    fun setFav(id: Long, fav: Boolean) {
        val cv = ContentValues().apply { put("fav", if (fav) 1 else 0) }
        writableDatabase.update("entries", cv, "id=?", arrayOf(id.toString()))
        touchEntry(id)
    }
    fun setDeleted(id: Long, d: Boolean) {
        val cv = ContentValues().apply { put("deleted", if (d) 1 else 0) }
        writableDatabase.update("entries", cv, "id=?", arrayOf(id.toString()))
        touchEntry(id)
    }
    /** Permanent delete: records a sync tombstone (unless the row was never synced), then removes the row. */
    fun purge(id: Long) {
        val uid = readableDatabase.rawQuery("SELECT uid FROM entries WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getString(0) ?: "" else "" }
        if (uid.isNotEmpty() && isBase(uid)) writableDatabase.insertWithOnConflict("sync_tomb", null, ContentValues().apply { put("uid", uid); put("deleted_at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.delete("media", "entry_id=?", arrayOf(id.toString()))
        writableDatabase.delete("tags", "entry_id=?", arrayOf(id.toString()))
        writableDatabase.delete("entries", "id=?", arrayOf(id.toString()))
        Sync.dirty()
    }

    fun setJournal(id: Long, jid: Long) { writableDatabase.update("entries", ContentValues().apply { put("journal_id", jid) }, "id=?", arrayOf(id.toString())); touchEntry(id) }
    fun setCreated(id: Long, ms: Long) { writableDatabase.update("entries", ContentValues().apply { put("created", ms) }, "id=?", arrayOf(id.toString())); touchEntry(id) }
    fun media(entryId: Long?): List<M> {
        val out = ArrayList<M>()
        val q = "SELECT id,entry_id,path,kind,name,created FROM media" + (if (entryId != null) " WHERE entry_id=?" else "") + " ORDER BY created DESC,id"
        readableDatabase.rawQuery(q, if (entryId != null) arrayOf(entryId.toString()) else null).use { c ->
            while (c.moveToNext()) out.add(M(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5)))
        }
        return out
    }
    fun addMedia(entryId: Long, path: String, kind: String, name: String) {
        writableDatabase.insert("media", null, ContentValues().apply { put("entry_id", entryId); put("path", path); put("kind", kind); put("name", name); put("created", System.currentTimeMillis()) })
        touchEntry(entryId)
    }
    fun delMedia(id: Long) {
        val eid = readableDatabase.rawQuery("SELECT entry_id FROM media WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        writableDatabase.delete("media", "id=?", arrayOf(id.toString()))
        if (eid != 0L) touchEntry(eid)
    }
    fun tags(entryId: Long?): List<String> {
        val out = ArrayList<String>()
        val q = if (entryId != null) "SELECT DISTINCT tag FROM tags WHERE entry_id=? ORDER BY tag" else "SELECT DISTINCT tag FROM tags ORDER BY tag"
        readableDatabase.rawQuery(q, if (entryId != null) arrayOf(entryId.toString()) else null).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }
    fun addTag(entryId: Long, tag: String) { writableDatabase.insertWithOnConflict("tags", null, ContentValues().apply { put("entry_id", entryId); put("tag", tag) }, SQLiteDatabase.CONFLICT_IGNORE); touchEntry(entryId) }
    fun delTag(entryId: Long, tag: String) { writableDatabase.delete("tags", "entry_id=? AND tag=?", arrayOf(entryId.toString(), tag)); touchEntry(entryId) }
    fun entriesWithTag(tag: String): Set<Long> {
        val out = HashSet<Long>()
        readableDatabase.rawQuery("SELECT entry_id FROM tags WHERE tag=?", arrayOf(tag)).use { c -> while (c.moveToNext()) out.add(c.getLong(0)) }
        return out
    }
    fun fixMediaPath(id: Long, path: String) { writableDatabase.update("media", ContentValues().apply { put("path", path) }, "id=?", arrayOf(id.toString())) }
    fun wasImported(src: String): Boolean = readableDatabase.rawQuery("SELECT 1 FROM imported WHERE src=?", arrayOf(src)).use { it.moveToFirst() }
    fun markImported(src: String) { writableDatabase.insertWithOnConflict("imported", null, ContentValues().apply { put("src", src) }, SQLiteDatabase.CONFLICT_IGNORE) }
    fun addFull(journalId: Long, title: String, body: String, spans: String, created: Long, fav: Boolean): Long {
        val cv = ContentValues().apply { put("journal_id", journalId); put("title", title); put("body", body); put("spans", spans); put("created", created); put("edited", created); put("fav", if (fav) 1 else 0); put("uid", Uid.rand()); put("u", System.currentTimeMillis()) }
        val id = writableDatabase.insert("entries", null, cv)
        Sync.dirty()
        return id
    }
    fun journalByName(name: String, color: Long): Long = journals().firstOrNull { it.name == name }?.id ?: addJournal(name, color)
    fun updateJournal(id: Long, name: String, color: Long) {
        writableDatabase.update("journals", ContentValues().apply { put("name", name); put("color", color) }, "id=?", arrayOf(id.toString()))
        bump(writableDatabase, "journals", id)
    }
    fun reorderJournals(ids: List<Long>) { ids.forEachIndexed { i, id -> writableDatabase.update("journals", ContentValues().apply { put("sort", i) }, "id=?", arrayOf(id.toString())) } }

    // ---------------- sync support ----------------
    fun isBase(uid: String): Boolean = readableDatabase.rawQuery("SELECT 1 FROM sync_base WHERE uid=?", arrayOf(uid)).use { it.moveToFirst() }
    fun baseMap(): HashMap<String, String> {
        val m = HashMap<String, String>()
        readableDatabase.rawQuery("SELECT uid,hash FROM sync_base", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getString(1) }
        return m
    }
    fun setBase(uid: String, hash: String?) {
        if (hash == null) writableDatabase.delete("sync_base", "uid=?", arrayOf(uid))
        else writableDatabase.insertWithOnConflict("sync_base", null, ContentValues().apply { put("uid", uid); put("hash", hash) }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun tombMap(): HashMap<String, Long> {
        val m = HashMap<String, Long>()
        readableDatabase.rawQuery("SELECT uid,deleted_at FROM sync_tomb", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getLong(1) }
        return m
    }
    fun clearTomb(uid: String) { writableDatabase.delete("sync_tomb", "uid=?", arrayOf(uid)) }
    fun clearBase(uid: String) { writableDatabase.delete("sync_base", "uid=?", arrayOf(uid)) }

    fun journalIdForUid(uid: String, name: String, color: Long): Long {
        readableDatabase.rawQuery("SELECT id FROM journals WHERE uid=?", arrayOf(uid)).use { c -> if (c.moveToFirst()) return c.getLong(0) }
        val cv = ContentValues().apply { put("name", name); put("color", color); put("sort", journals().size); put("uid", uid); put("u", System.currentTimeMillis()) }
        return writableDatabase.insert("journals", null, cv)
    }
    fun journalUidOf(id: Long): String = readableDatabase.rawQuery("SELECT uid FROM journals WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getString(0) ?: "" else "" }
    fun journalUidMap(): HashMap<Long, String> {
        val m = HashMap<Long, String>()
        readableDatabase.rawQuery("SELECT id,uid FROM journals", null).use { c -> while (c.moveToNext()) m[c.getLong(0)] = c.getString(1) ?: "" }
        return m
    }
    fun setJournalMeta(id: Long, name: String, color: Long, u: Long) { writableDatabase.update("journals", ContentValues().apply { put("name", name); put("color", color); put("u", u) }, "id=?", arrayOf(id.toString())) }

    /** Every entry as it should look in the sync format, media shas filled in (and cached in the media row). */
    fun syncRows(): List<LocalEntry> {
        val db = readableDatabase
        val juid = journalUidMap()
        val tagMap = HashMap<Long, MutableList<String>>()
        db.rawQuery("SELECT entry_id,tag FROM tags", null).use { c -> while (c.moveToNext()) tagMap.getOrPut(c.getLong(0)) { ArrayList() }.add(c.getString(1)) }
        val mediaMap = HashMap<Long, MutableList<LocalMedia>>()
        val fixups = ArrayList<Pair<String, String>>()
        db.rawQuery("SELECT entry_id,path,kind,name,sha FROM media ORDER BY created,id", null).use { c ->
            while (c.moveToNext()) {
                val eid = c.getLong(0); val path = c.getString(1); val kind = c.getString(2); val name = c.getString(3)
                var sha = c.getString(4) ?: ""
                val f = File(path)
                if (!f.exists()) continue
                if (sha.isEmpty()) { sha = Uid.hex(MessageDigest.getInstance("SHA-256").also { md -> f.inputStream().use { ins -> val buf = ByteArray(65536); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } } }.digest()); fixups.add(path to sha) }
                mediaMap.getOrPut(eid) { ArrayList() }.add(LocalMedia(sha, name, kind, f.length(), path))
            }
        }
        for ((p, s) in fixups) db.execSQL("UPDATE media SET sha=? WHERE path=?", arrayOf(s, p))
        val out = ArrayList<LocalEntry>()
        db.rawQuery("SELECT id,journal_id,title,body,created,edited,fav,deleted,spans,archived,place,uid,u,conflict_of FROM entries", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0); val jid = c.getLong(1)
                out.add(LocalEntry(
                    uid = c.getString(11) ?: "", journalUid = juid[jid] ?: "", title = c.getString(2), body = c.getString(3),
                    spans = c.getString(8), created = c.getLong(4), u = c.getLong(12), fav = c.getInt(6) == 1, arch = c.getInt(9) == 1,
                    trash = c.getInt(7) == 1, place = c.getString(10) ?: "", tags = tagMap[id] ?: ArrayList(),
                    media = mediaMap[id] ?: ArrayList(), conflictOf = c.getString(13) ?: "", localId = id))
            }
        }
        return out
    }

    /** Insert or update one entry from the sync format, keyed by uid. */
    fun syncUpsert(le: LocalEntry) {
        val db = writableDatabase
        val jid = journalIdForUid(le.journalUid, if (le.journalUid.isEmpty()) "Imported" else "Imported", 0xFF4C8DFFL)
        val existing = db.rawQuery("SELECT id,u FROM entries WHERE uid=?", arrayOf(le.uid)).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        val cv = ContentValues().apply {
            put("journal_id", jid); put("title", le.title); put("body", le.body); put("spans", le.spans)
            put("created", le.created); put("edited", maxOf(le.u, le.created)); put("fav", if (le.fav) 1 else 0)
            put("deleted", if (le.trash) 1 else 0); put("archived", if (le.arch) 1 else 0); put("place", le.place)
            put("uid", le.uid); put("u", le.u); put("conflict_of", le.conflictOf)
        }
        val id = if (existing == 0L) db.insert("entries", null, cv) else { db.update("entries", cv, "id=?", arrayOf(existing.toString())); existing }
        db.delete("tags", "entry_id=?", arrayOf(id.toString()))
        for (t in le.tags) db.insertWithOnConflict("tags", null, ContentValues().apply { put("entry_id", id); put("tag", t) }, SQLiteDatabase.CONFLICT_IGNORE)
        // media rows: keep existing rows that still match a sha, replace the rest
        val keep = le.media.map { it.sha }.toSet()
        val old = ArrayList<Pair<Long, String>>()
        db.rawQuery("SELECT id,sha FROM media WHERE entry_id=?", arrayOf(id.toString())).use { c -> while (c.moveToNext()) old.add(c.getLong(0) to (c.getString(1) ?: "")) }
        for ((mid, sha) in old) if (sha !in keep) db.delete("media", "id=?", arrayOf(mid.toString()))
        val have = old.map { it.second }.toSet()
        for (m in le.media) if (m.sha !in have) db.insert("media", null, ContentValues().apply { put("entry_id", id); put("path", m.path); put("kind", m.kind); put("name", m.name); put("created", System.currentTimeMillis()); put("sha", m.sha) })
    }

    fun hardDeleteUid(uid: String) {
        val id = readableDatabase.rawQuery("SELECT id FROM entries WHERE uid=?", arrayOf(uid)).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        if (id != 0L) {
            writableDatabase.delete("media", "entry_id=?", arrayOf(id.toString()))
            writableDatabase.delete("tags", "entry_id=?", arrayOf(id.toString()))
            writableDatabase.delete("entries", "id=?", arrayOf(id.toString()))
        }
        clearBase(uid)
        Sync.dirty()
    }
}
