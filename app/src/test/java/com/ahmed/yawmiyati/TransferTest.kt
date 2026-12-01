package com.ahmed.yawmiyati

import android.content.Context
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TransferTest {
    private fun ctx() = ApplicationProvider.getApplicationContext<Context>().also { store = Store(it) }
    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return bo.toByteArray()
    }
    private val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3)

    @Test fun markdownRoundTrip() {
        val r = Md.toRich("# Big\n**bold** and *it* and ~~x~~ `c` [l](http://a.b)\n- [ ] todo\n- [x] done\n- item\n1. one\n> q\n---\n![](dayone-moment://ABC)\nplain \\. dot")
        println("TEXT>>" + r.text.replace("\n", "|")); println("SPANS>>" + Rich.ser(r.spans)); println("REFS>>" + r.refs)
        assertTrue(r.text.contains("☐ todo")); assertTrue(r.text.contains("☑ done")); assertTrue(r.text.contains("• item")); assertTrue(r.text.contains("│ q"))
        assertTrue(r.text.contains("plain . dot")); assertEquals(listOf("dayone-moment://ABC"), r.refs)
        assertTrue(r.spans.any { it.t == "b" }); assertTrue(r.spans.any { it.t == "t1" }); assertTrue(r.spans.any { it.t == "l" && it.a == "http://a.b" })
        val back = Md.fromRich(r.text, r.spans)
        println("BACK>>" + back.replace("\n", "|"))
        assertTrue(back.contains("**bold**")); assertTrue(back.contains("- [ ] todo")); assertTrue(back.startsWith("# Big"))
    }
    @Test fun arabicMarkdown() {
        val r = Md.toRich("# عنوان\nنص **غامق** عربي")
        assertEquals("عنوان\nنص غامق عربي", r.text)
        assertEquals("**غامق**", Md.fromRich(r.text, r.spans).substringAfter("نص ").substringBefore(" عربي"))
    }
    @Test fun dayOneImport() {
        val c = ctx()
        val json = """{"metadata":{"version":"1.0"},"entries":[
          {"uuid":"U1","creationDate":"2023-05-01T10:30:00Z","starred":true,"tags":["trip","عربي"],"text":"# Hello\n\nBody **bold**\n\n![](dayone-moment://P1)","photos":[{"identifier":"P1","md5":"abc123","type":"png"},{"identifier":"P2","md5":"zzz","type":"png"}]},
          {"uuid":"U2","creationDate":"2023-05-02T10:30:00Z","text":"يوم جميل\n\nكتبت اليوم"}]}"""
        val z = zip(mapOf("Journal.json" to json.toByteArray(), "photos/abc123.png" to png))
        val rep = Report()
        Transfer.importDayOne(c, z.inputStream(), "x.zip", rep)
        println(rep.text(true))
        assertEquals(2, rep.entries); assertEquals(1, rep.photos); assertEquals(1, rep.missingPhotos)
        val es = store.entries(null, false); assertEquals(2, es.size)
        val e1 = es.first { it.title == "Hello" }; assertTrue(e1.fav); assertEquals("Body bold", e1.body.trim()); assertEquals(1, store.media(e1.id).size)
        assertTrue(store.tags(e1.id).contains("trip"))
        assertTrue(es.any { it.title == "يوم جميل" })
        val rep2 = Report(); Transfer.importDayOne(c, z.inputStream(), "x.zip", rep2)
        assertEquals(0, rep2.entries); assertEquals(2, rep2.skipped)
        val bo = ByteArrayOutputStream(); val n = Transfer.exportZip(c, bo, null)
        assertEquals(2, n)
        val names = java.util.zip.ZipInputStream(bo.toByteArray().inputStream()).let { zi -> generateSequence { zi.nextEntry }.map { it.name }.toList() }
        println(names)
        assertTrue(names.any { it == "Day One.json" }); assertTrue(names.any { it.startsWith("photos/") })
    }
    @Test fun notionImport() {
        val c = ctx()
        val md = "# رحلة الإسكندرية\n\nCreated: November 5, 2023 4:30 PM\nTags: سفر, Fun\n\nنص الصفحة\n\n![pic](Trip%20abc/pic%201.png)\n"
        val z = zip(mapOf("Export/Trip 0123456789abcdef0123456789abcdef.md" to md.toByteArray(), "Export/Trip abc/pic 1.png" to png, "Export/Trip 0123456789abcdef0123456789abcdef_all.csv" to "a,b".toByteArray()))
        val rep = Report(); Transfer.importNotion(c, z.inputStream(), "export.zip", rep)
        println(rep.text(true))
        assertEquals(1, rep.entries); assertEquals(1, rep.photos)
        val e = store.entries(null, false).single()
        assertEquals("رحلة الإسكندرية", e.title); assertEquals("نص الصفحة", e.body.trim())
        assertEquals(setOf("سفر", "Fun"), store.tags(e.id).toSet())
        assertEquals(2023, toDate(e.created).year); assertEquals(11, toDate(e.created).monthValue)
    }
    @org.junit.Ignore("PdfDocument is not supported by the Robolectric JVM") @Test fun pdfExport() {
        val c = ctx()
        val jid = store.journals().first().id
        val id = store.addFull(jid, "عنوان عربي", "نص عربي طويل ".repeat(200) + "\nEnglish text " + "word ".repeat(300), "b:0:5", System.currentTimeMillis(), false)
        val bo = ByteArrayOutputStream()
        val n = Transfer.exportPdf(c, bo, "دفتر", store.entries(jid, false), false)
        println("PDF bytes=" + bo.size()); assertEquals(1, n); assertTrue(bo.size() > 500)
        assertEquals("%PDF", String(bo.toByteArray(), 0, 4))
        File("/tmp/test.pdf").writeBytes(bo.toByteArray())
    }
}
