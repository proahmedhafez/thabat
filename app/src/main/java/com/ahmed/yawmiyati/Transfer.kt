package com.ahmed.yawmiyati

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.StyleSpan
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class Report { var entries = 0; var skipped = 0; var photos = 0; var missingPhotos = 0; val notes = ArrayList<String>()
    fun text(en: Boolean) = if (en) "Imported $entries entries, skipped $skipped (already imported or empty), $photos media files, $missingPhotos media not found." + (if (notes.isEmpty()) "" else "\n" + notes.take(8).joinToString("\n"))
        else "تم استيراد $entries مدخل، تم تخطي $skipped (مستورد قبل كده أو فاضي)، $photos ملف وسائط، $missingPhotos وسائط مش موجودة." + (if (notes.isEmpty()) "" else "\n" + notes.take(8).joinToString("\n")) }

object Transfer {
    val colors = palette
    fun safeName(n: String) = n.replace("\\", "/").split("/").filter { it != ".." && it.isNotEmpty() }.joinToString("/")

    /** Extract a zip (and nested zips) into dir. Returns list of files. */
    fun unzip(input: InputStream, dir: File) {
        dir.mkdirs()
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val name = safeName(e.name)
                if (!e.isDirectory && name.isNotEmpty() && !name.startsWith("__MACOSX")) {
                    val f = File(dir, name); f.parentFile?.mkdirs()
                    f.outputStream().use { z.copyTo(it) }
                    if (e.time > 0) f.setLastModified(e.time)
                    if (name.endsWith(".zip", true)) { unzip(f.inputStream(), File(dir, name.removeSuffix(".zip") + "_unzipped")); f.delete() }
                }
                e = z.nextEntry
            }
        }
    }
    fun md5(f: File): String = MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    fun kindOf(name: String) = when (name.substringAfterLast('.', "").lowercase()) { "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp" -> "photo"; "mp4", "mov", "m4v", "3gp" -> "video"; "m4a", "mp3", "aac", "wav", "caf" -> "audio"; "pdf" -> "pdf"; else -> "file" }

    fun copyMedia(ctx: Context, src: File, entryId: Long, kind: String? = null): Boolean {
        if (!src.exists()) return false
        val dir = File(ctx.filesDir, "media"); dir.mkdirs()
        val dest = File(dir, "${System.nanoTime()}_${src.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
        src.copyTo(dest, true)
        store.addMedia(entryId, dest.absolutePath, kind ?: kindOf(src.name), src.name)
        return true
    }

    private fun splitTitle(md: String): Pair<String, String> {
        val lines = md.replace("\r\n", "\n").split("\n").toMutableList()
        while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
        if (lines.isEmpty()) return "" to ""
        val first = lines.removeAt(0).replace(Regex("^#{1,6}\\s+"), "").trim()
        while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
        return first to lines.joinToString("\n")
    }

    // ---------------- Day One ----------------
    fun importDayOne(ctx: Context, input: InputStream, zipLabel: String, rep: Report) {
        val tmp = File(ctx.cacheDir, "import_${System.nanoTime()}")
        try {
            unzip(input, tmp)
            val jsons = tmp.walkTopDown().filter { it.isFile && it.extension.equals("json", true) }.toList()
            if (jsons.isEmpty()) { rep.notes.add("No .json file found in the zip / مفيش ملف JSON في الـ zip"); return }
            for (jf in jsons) {
                val root = try { JSONObject(jf.readText()) } catch (e: Throwable) { rep.notes.add("Cannot read ${jf.name}"); continue }
                val arr = root.optJSONArray("entries") ?: continue
                val base = jf.parentFile!!
                val stem = jf.nameWithoutExtension
                val jname = if (stem.equals("Journal", true)) "Day One" else stem
                val jid = store.journalByName(jname, colors[0])
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val uuid = o.optString("uuid", "")
                    val src = if (uuid.isNotEmpty()) "dayone:$jname:$uuid" else ""
                    if (src.isNotEmpty() && store.wasImported(src)) { rep.skipped++; continue }
                    val raw = o.optString("text", "")
                    val md = Md.toRich(splitTitle(raw).second)
                    val title = splitTitle(raw).first
                    if (title.isBlank() && md.text.isBlank() && (o.optJSONArray("photos")?.length() ?: 0) == 0) { rep.skipped++; continue }
                    val created = try { Instant.parse(o.getString("creationDate")).toEpochMilli() } catch (e: Throwable) { System.currentTimeMillis() }
                    val id = store.addFull(jid, title, md.text, Rich.ser(md.spans), created, o.optBoolean("starred", false))
                    o.optJSONArray("tags")?.let { t -> for (k in 0 until t.length()) store.addTag(id, t.getString(k).removePrefix("#")) }
                    for ((key, folder, kind) in listOf(Triple("photos", "photos", "photo"), Triple("videos", "videos", "video"), Triple("audios", "audios", "audio"), Triple("pdfAttachments", "pdfs", "pdf"))) {
                        val ma = o.optJSONArray(key) ?: continue
                        for (k in 0 until ma.length()) {
                            val m = ma.getJSONObject(k)
                            val md5 = m.optString("md5", ""); val ident = m.optString("identifier", ""); val type = m.optString("type", "")
                            val dir = File(base, folder)
                            val cands = listOf(File(dir, "$md5.$type"), File(dir, "$ident.$type")) + (dir.listFiles()?.filter { it.nameWithoutExtension == md5 || it.nameWithoutExtension == ident } ?: emptyList())
                            val f = cands.firstOrNull { (md5.isNotEmpty() || ident.isNotEmpty()) && it.exists() }
                            if (f != null && copyMedia(ctx, f, id, kind)) rep.photos++ else rep.missingPhotos++
                        }
                    }
                    if (src.isNotEmpty()) store.markImported(src)
                    rep.entries++
                }
            }
        } finally { tmp.deleteRecursively() }
    }

    // ---------------- Notion ----------------
    private val dateFmts = listOf("MMMM d, yyyy h:mm a", "MMMM d, yyyy H:mm", "MMMM d, yyyy", "yyyy-MM-dd HH:mm", "yyyy-MM-dd", "d MMMM yyyy", "MMM d, yyyy h:mm a", "MMM d, yyyy")
    fun parseDate(s: String): Long? {
        val t = s.trim().replace(Regex("\\s*(→|->).*$"), "").replace("@", "").replace(Regex("\\s+"), " ")
        for (f in dateFmts) {
            try {
                val fm = DateTimeFormatter.ofPattern(f, Locale.ENGLISH)
                val ta = fm.parse(t)
                val d = LocalDate.from(ta)
                val time = try { java.time.LocalTime.from(ta) } catch (e: Throwable) { java.time.LocalTime.NOON }
                return LocalDateTime.of(d, time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (e: Throwable) {}
        }
        return null
    }
    fun importNotion(ctx: Context, input: InputStream, name: String, rep: Report) {
        val tmp = File(ctx.cacheDir, "import_${System.nanoTime()}")
        try {
            if (name.endsWith(".zip", true)) unzip(input, tmp) else { tmp.mkdirs(); File(tmp, name).outputStream().use { input.copyTo(it) } }
            val mds = tmp.walkTopDown().filter { it.isFile && (it.extension.equals("md", true) || it.extension.equals("markdown", true)) }.toList()
            if (mds.isEmpty()) { rep.notes.add("No Markdown pages found / مفيش صفحات Markdown"); return }
            val csvCount = tmp.walkTopDown().count { it.isFile && it.extension.equals("csv", true) }
            if (csvCount > 0) rep.notes.add("CSV files ($csvCount) are not imported separately: page properties come from the .md pages / ملفات CSV بتتجاهل، خصائص الصفحات بتتاخد من ملفات md")
            val jid = store.journalByName("Notion", colors[1])
            for (f in mds) {
                val rel = f.relativeTo(tmp).path
                val src = "notion:" + md5(f)
                if (store.wasImported(src)) { rep.skipped++; continue }
                val lines = f.readText().replace("\r\n", "\n").split("\n").toMutableList()
                var title = ""
                while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
                if (lines.isNotEmpty() && lines.first().startsWith("# ")) title = lines.removeAt(0).removePrefix("# ").trim()
                if (title.isEmpty()) title = f.nameWithoutExtension.replace(Regex("\\s[0-9a-f]{32}$"), "")
                // property block: "Key: value" lines right after title until blank line
                val props = HashMap<String, String>()
                while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
                val propRe = Regex("^([A-Za-z][A-Za-z ]{0,30}):\\s(.+)$")
                var cnt = 0
                while (cnt < lines.size && propRe.matches(lines[cnt])) { val m = propRe.find(lines[cnt])!!; props[m.groupValues[1].lowercase()] = m.groupValues[2]; cnt++ }
                if (cnt > 0 && (cnt == lines.size || lines[cnt].isBlank())) repeat(cnt) { lines.removeAt(0) }
                else props.clear()
                val md = Md.toRich(lines.joinToString("\n").trim('\n'))
                val dateStr = props["created"] ?: props["date"] ?: props["created time"] ?: props["last edited time"]
                val created = (dateStr?.let { parseDate(it) }) ?: f.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
                val id = store.addFull(jid, title, md.text, Rich.ser(md.spans), created, false)
                props["tags"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { store.addTag(id, it) }
                for (ref in md.refs) {
                    if (ref.startsWith("http")) { rep.missingPhotos++; continue }
                    val dec = java.net.URLDecoder.decode(ref.replace("+", "%2B"), "UTF-8")
                    val mf = File(f.parentFile, dec)
                    if (copyMedia(ctx, mf, id)) rep.photos++ else rep.missingPhotos++
                }
                store.markImported(src)
                rep.entries++
            }
        } finally { tmp.deleteRecursively() }
    }

    // ---------------- Plain text / CSV export ----------------
    private fun fmtDate(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    fun exportText(out: OutputStream, entries: List<E>, journals: List<J>, tagsOf: (Long) -> List<String>): Int {
        val sb = StringBuilder()
        entries.sortedBy { it.created }.forEach { e ->
            sb.append(fmtDate(e.created)).append("  |  ").append(journals.firstOrNull { it.id == e.journalId }?.name ?: "").append(if (e.fav) "  *" else "").append("\n")
            if (e.title.isNotBlank()) sb.append(e.title).append("\n")
            sb.append(e.body).append("\n")
            val tg = tagsOf(e.id); if (tg.isNotEmpty()) sb.append(tg.joinToString(" ") { "#$it" }).append("\n")
            sb.append("\n----------\n\n")
        }
        out.write(sb.toString().toByteArray(Charsets.UTF_8)); out.flush()
        return entries.size
    }
    private fun csv(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    fun exportCsv(out: OutputStream, entries: List<E>, journals: List<J>, tagsOf: (Long) -> List<String>): Int {
        val sb = StringBuilder("\uFEFF").append("journal,date,title,body,favorite,tags\r\n")
        entries.sortedBy { it.created }.forEach { e ->
            sb.append(csv(journals.firstOrNull { it.id == e.journalId }?.name ?: "")).append(',').append(csv(fmtDate(e.created))).append(',').append(csv(e.title)).append(',').append(csv(e.body)).append(',').append(if (e.fav) "1" else "0").append(',').append(csv(tagsOf(e.id).joinToString(" "))).append("\r\n")
        }
        out.write(sb.toString().toByteArray(Charsets.UTF_8)); out.flush()
        return entries.size
    }

    // ---------------- Export ----------------
    fun exportZip(ctx: Context, out: OutputStream, journalId: Long?): Int {
        val js = store.journals().filter { journalId == null || it.id == journalId }
        var n = 0
        ZipOutputStream(out).use { z ->
            val written = HashSet<String>()
            for (j in js) {
                val arr = JSONArray()
                for (e in store.entries(j.id, false).sortedBy { it.created }) {
                    val sp = Rich.parse(e.spans)
                    val md = Md.fromRich(e.body, sp)
                    val o = JSONObject()
                    val uuid = java.util.UUID.nameUUIDFromBytes("yawmiyati-${e.id}-${e.created}".toByteArray()).toString().replace("-", "").uppercase()
                    o.put("uuid", uuid)
                    o.put("creationDate", Instant.ofEpochMilli(e.created).toString().replace(Regex("\\.\\d+Z$"), "Z"))
                    o.put("modifiedDate", Instant.ofEpochMilli(e.edited).toString().replace(Regex("\\.\\d+Z$"), "Z"))
                    o.put("timeZone", ZoneId.systemDefault().id)
                    o.put("starred", e.fav)
                    val tags = JSONArray(); store.tags(e.id).forEach { tags.put(it) }; o.put("tags", tags)
                    val photos = JSONArray(); val videos = JSONArray(); val audios = JSONArray(); val pdfs = JSONArray()
                    val refs = StringBuilder()
                    for (m in store.media(e.id)) {
                        val f = File(m.path); if (!f.exists()) continue
                        val h = md5(f); val ext = f.extension.ifEmpty { "bin" }
                        val folder = when (m.kind) { "photo" -> "photos"; "video" -> "videos"; "audio" -> "audios"; "pdf" -> "pdfs"; else -> "files" }
                        val ident = java.util.UUID.nameUUIDFromBytes((h + e.id).toByteArray()).toString().replace("-", "").uppercase()
                        val mo = JSONObject().put("identifier", ident).put("md5", h).put("type", ext).put("filename", m.name)
                        when (m.kind) { "photo" -> photos.put(mo); "video" -> videos.put(mo); "audio" -> audios.put(mo); "pdf" -> pdfs.put(mo) }
                        val zn = "$folder/$h.$ext"
                        if (written.add(zn)) { z.putNextEntry(ZipEntry(zn)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                        if (m.kind == "photo") refs.append("\n\n![](dayone-moment://$ident)")
                    }
                    if (photos.length() > 0) o.put("photos", photos); if (videos.length() > 0) o.put("videos", videos)
                    if (audios.length() > 0) o.put("audios", audios); if (pdfs.length() > 0) o.put("pdfAttachments", pdfs)
                    val text = (if (e.title.isNotBlank()) "# ${e.title}\n\n" else "") + md + refs
                    o.put("text", text)
                    arr.put(o)
                    val day = Instant.ofEpochMilli(e.created).atZone(ZoneId.systemDefault()).toLocalDate()
                    z.putNextEntry(ZipEntry("markdown/${safeName(j.name)}/$day-${e.id}.md")); z.write(text.toByteArray()); z.closeEntry()
                    n++
                }
                val root = JSONObject().put("metadata", JSONObject().put("version", "1.0")).put("entries", arr)
                z.putNextEntry(ZipEntry("${safeName(j.name).ifEmpty { "Journal" }}.json")); z.write(root.toString(1).toByteArray()); z.closeEntry()
            }
        }
        return n
    }

    fun exportPdf(ctx: Context, out: OutputStream, title: String, entries: List<E>, en: Boolean): Int {
        val reg = androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.plex_regular) ?: Typeface.DEFAULT
        val bold = androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.plex_bold) ?: Typeface.DEFAULT_BOLD
        val W = 595; val H = 842; val M = 40
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = M.toFloat()
        fun newPage() { page?.let { doc.finishPage(it) }; pageNo++; page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create()); canvas = page!!.canvas; y = M.toFloat() }
        newPage()
        fun drawLayout(l: StaticLayout) {
            var line = 0
            while (line < l.lineCount) {
                val top = l.getLineTop(line)
                var last = line
                while (last + 1 < l.lineCount && l.getLineBottom(last + 1) - top <= H - M - y) last++
                if (l.getLineBottom(line) - top > H - M - y && y > M) { newPage(); continue }
                val bottom = l.getLineBottom(last)
                val c = canvas!!
                c.save(); c.translate(M.toFloat(), y - top); c.clipRect(0f, top.toFloat(), (W - 2 * M).toFloat(), bottom.toFloat()); l.draw(c); c.restore()
                y += (bottom - top)
                line = last + 1
                if (line < l.lineCount) newPage()
            }
        }
        fun layout(text: CharSequence, size: Float, tf: Typeface, color: Int): StaticLayout {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG); p.textSize = size; p.typeface = tf; p.color = color
            return StaticLayout.Builder.obtain(text, 0, text.length, p, W - 2 * M).setAlignment(Layout.Alignment.ALIGN_NORMAL).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setLineSpacing(2f, 1.15f).build()
        }
        var n = 0
        if (title.isNotBlank()) { drawLayout(layout(title, 24f, bold, AColor.BLACK)); y += 12 }
        for (e in entries.sortedBy { it.created }) {
            val d = toDate(e.created)
            drawLayout(layout(dateStr(d, en) + "  " + timeStr(e.created, en), 10f, reg, AColor.DKGRAY))
            if (e.title.isNotBlank()) drawLayout(layout(e.title, 17f, bold, AColor.BLACK))
            if (e.body.isNotBlank()) {
                val sb = SpannableStringBuilder(e.body)
                for (s in Rich.parse(e.spans)) {
                    val a = s.s.coerceIn(0, sb.length); val b = s.e.coerceIn(0, sb.length); if (b <= a) continue
                    when (s.t) {
                        "b" -> sb.setSpan(StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        "i" -> sb.setSpan(StyleSpan(Typeface.ITALIC), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        "u", "l" -> sb.setSpan(UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        "s" -> sb.setSpan(StrikethroughSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        else -> HEAD_SIZE[s.t]?.let { sz -> sb.setSpan(AbsoluteSizeSpan(sz * 3 / 4 + 2, true), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); sb.setSpan(StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                    }
                }
                drawLayout(layout(sb, 12f, reg, AColor.BLACK))
            }
            for (m in store.media(e.id).filter { it.kind == "photo" }) {
                val bmp = decodeThumb(m.path, "photo", 1000) ?: continue
                val w = (W - 2 * M).toFloat(); val h = w * bmp.height / bmp.width
                val hh = minOf(h, 300f); val ww = hh * bmp.width / bmp.height
                if (y + hh > H - M) newPage()
                canvas!!.drawBitmap(bmp, null, android.graphics.RectF(M.toFloat(), y, M + ww, y + hh), null)
                y += hh + 6
            }
            y += 14
            if (y > H - M - 40) newPage()
            n++
        }
        page?.let { doc.finishPage(it) }
        doc.writeTo(out); doc.close()
        return n
    }

    fun sharePdf(ctx: Context, title: String, entries: List<E>, en: Boolean, fileName: String) {
        val dir = File(ctx.cacheDir, "share"); dir.mkdirs()
        val f = File(dir, fileName.replace(Regex("[^A-Za-z0-9._\\u0600-\\u06FF-]"), "_").take(60).ifEmpty { "yawmiyati" } + ".pdf")
        f.outputStream().use { exportPdf(ctx, it, title, entries, en) }
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "com.ahmed.yawmiyati.fp", f)
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/pdf").putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(android.content.Intent.createChooser(i, if (en) "Share PDF" else "مشاركة PDF").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
