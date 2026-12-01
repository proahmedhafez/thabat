package com.ahmed.yawmiyati

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

class Sp(val t: String, val s: Int, val e: Int, val a: String = "")

val HEADS = listOf("t1", "t2", "t3", "t4", "t5", "t6")
val HEAD_SIZE = mapOf("t1" to 30, "t2" to 26, "t3" to 23, "t4" to 20, "t5" to 18, "t6" to 17)

object Rich {
    fun parse(x: String): List<Sp> {
        if (x.isBlank()) return emptyList()
        val out = ArrayList<Sp>()
        for (part in x.split(";")) {
            val p = part.split(":", limit = 4)
            if (p.size < 3) continue
            val s = p[1].toIntOrNull() ?: continue
            val e = p[2].toIntOrNull() ?: continue
            out.add(Sp(p[0], s, e, if (p.size > 3) java.net.URLDecoder.decode(p[3], "UTF-8") else ""))
        }
        return out
    }
    fun ser(l: List<Sp>): String = l.filter { it.e > it.s }.joinToString(";") {
        "${it.t}:${it.s}:${it.e}" + (if (it.a.isNotEmpty()) ":" + java.net.URLEncoder.encode(it.a, "UTF-8") else "")
    }
    fun merge(l: List<Sp>): List<Sp> {
        val sorted = l.filter { it.e > it.s }.sortedWith(compareBy({ it.t }, { it.a }, { it.s }))
        val out = ArrayList<Sp>()
        for (x in sorted) {
            val last = out.lastOrNull()
            if (last != null && last.t == x.t && last.a == x.a && x.s <= last.e) {
                out[out.size - 1] = Sp(last.t, last.s, maxOf(last.e, x.e), last.a)
            } else out.add(x)
        }
        return out
    }
    fun cut(l: List<Sp>, t: String, s: Int, e: Int): List<Sp> {
        val out = ArrayList<Sp>()
        for (x in l) {
            if (x.t != t || x.e <= s || x.s >= e) { out.add(x); continue }
            if (x.s < s) out.add(Sp(x.t, x.s, s, x.a))
            if (x.e > e) out.add(Sp(x.t, e, x.e, x.a))
        }
        return out
    }
    fun covered(l: List<Sp>, t: String, s: Int, e: Int): Boolean {
        var pos = s
        for (x in l.filter { it.t == t }.sortedBy { it.s }) {
            if (x.s <= pos && x.e > pos) pos = x.e
            if (pos >= e) return true
        }
        return pos >= e
    }
    fun toggle(l: List<Sp>, t: String, s: Int, e: Int, arg: String = ""): List<Sp> =
        if (covered(l, t, s, e)) cut(l, t, s, e) else merge(l + Sp(t, s, e, arg))
    fun setHead(l: List<Sp>, t: String, s: Int, e: Int): List<Sp> {
        var r = l
        for (h in HEADS) r = cut(r, h, s, e)
        return if (covered(l, t, s, e)) r else merge(r + Sp(t, s, e))
    }

    fun adjust(old: String, new: String, spans: List<Sp>, active: Map<String, Boolean>): List<Sp> {
        if (old == new) return spans
        val minLen = minOf(old.length, new.length)
        var p = 0
        while (p < minLen && old[p] == new[p]) p++
        var q = 0
        while (q < minLen - p && old[old.length - 1 - q] == new[new.length - 1 - q]) q++
        val rem = old.length - p - q
        val ins = new.length - p - q
        val insText = new.substring(p, p + ins)
        val delta = ins - rem
        fun pos(x: Int, isStart: Boolean): Int = when {
            x <= p -> if (isStart && x == p && ins > 0 && rem == 0) p + ins else x
            x >= old.length - q -> x + delta
            else -> p
        }
        var out = ArrayList<Sp>()
        for (x in spans) {
            val ns = pos(x.s, true)
            var ne = pos(x.e, false)
            if (x.e == p && ins > 0 && rem == 0) {
                val isHead = x.t in HEADS
                if (isHead) { if (!insText.contains('\n')) ne = p + ins }
                else if (active[x.t] == true && x.t != "l") ne = p + ins
            }
            if (ne > ns) out.add(Sp(x.t, ns, ne, x.a))
        }
        var res: List<Sp> = out
        if (ins > 0) {
            for ((t, on) in active) {
                if (t == "l") continue
                res = if (on) { if (covered(res, t, p, p + ins)) res else merge(res + Sp(t, p, p + ins)) } else cut(res, t, p, p + ins)
            }
        }
        return merge(res)
    }

    fun build(text: String, spans: List<Sp>): AnnotatedString {
        val b = AnnotatedString.Builder(text)
        for (x in spans) {
            val s = x.s.coerceIn(0, text.length); val e = x.e.coerceIn(0, text.length)
            if (e <= s) continue
            val st: SpanStyle? = when (x.t) {
                "b" -> SpanStyle(fontWeight = FontWeight.Bold)
                "i" -> SpanStyle(fontStyle = FontStyle.Italic)
                "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
                "s" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                "h" -> SpanStyle(background = Color(0x88F2B33D))
                "c" -> SpanStyle(fontFamily = FontFamily.Monospace, background = Soft)
                "l" -> SpanStyle(color = Color(0xFF3B82C4), textDecoration = TextDecoration.Underline)
                else -> HEAD_SIZE[x.t]?.let { SpanStyle(fontSize = it.sp, fontWeight = FontWeight.Bold) }
            }
            if (st != null) b.addStyle(st, s, e)
        }
        var i = 0
        while (i < text.length) {
            if ((text[i] == '☐' || text[i] == '☑') && (i == 0 || text[i - 1] == '\n'))
                b.addStyle(SpanStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (text[i] == '☑') Accent else Accent), i, i + 1)
            i++
        }
        return b.toAnnotatedString()
    }
    fun transform(spans: List<Sp>) = VisualTransformation { t -> TransformedText(build(t.text, spans), OffsetMapping.Identity) }

    fun lineStart(t: String, pos: Int): Int { var i = pos.coerceIn(0, t.length); while (i > 0 && t[i - 1] != '\n') i--; return i }
    fun lineEnd(t: String, pos: Int): Int { var i = pos.coerceIn(0, t.length); while (i < t.length && t[i] != '\n') i++; return i }

    val BUL = "• "; val CHK = "☐ "; val CHD = "☑ "; val QUO = "│ "; const val RULE = "──────────"
    private val numRe = Regex("^(\\d+)\\. ")
    fun prefixOf(line: String): String = when {
        line.startsWith(BUL) -> BUL
        line.startsWith(CHK) -> CHK
        line.startsWith(CHD) -> CHD
        line.startsWith(QUO) -> QUO
        else -> numRe.find(line)?.value ?: ""
    }
    fun nextPrefix(p: String): String = when (p) {
        CHD -> CHK
        else -> numRe.find(p)?.let { "${it.groupValues[1].toInt() + 1}. " } ?: p
    }
}
