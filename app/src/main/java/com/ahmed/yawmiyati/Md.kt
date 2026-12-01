package com.ahmed.yawmiyati

class MdResult(val text: String, val spans: List<Sp>, val refs: List<String>)

object Md {
    private val head = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val task = Regex("^(\\s*)[-*+]\\s+\\[([ xX])\\]\\s+(.*)$")
    private val num = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
    private val quote = Regex("^>\\s?(.*)$")
    private val rule = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val esc = Regex("\\\\([\\\\`*_{}\\[\\]()#+\\-.!>~|])")

    // Inline markdown -> appended to sb, spans recorded with absolute offsets (base = sb.length at call)
    private val inlinePats = listOf(
        "img" to Regex("!\\[[^\\]]*\\]\\(([^)]*)\\)"),
        "link" to Regex("\\[([^\\]]+)\\]\\(([^)]*)\\)"),
        "code" to Regex("`([^`]+)`"),
        "b" to Regex("\\*\\*(.+?)\\*\\*"),
        "b2" to Regex("__(.+?)__"),
        "s" to Regex("~~(.+?)~~"),
        "i" to Regex("\\*(?!\\s)(.+?)(?<!\\s)\\*"),
        "i2" to Regex("(?<![A-Za-z0-9])_(?!\\s)(.+?)(?<!\\s)_(?![A-Za-z0-9])")
    )
    fun inline(s: String, sb: StringBuilder, spans: MutableList<Sp>, refs: MutableList<String>) {
        var best: Pair<String, MatchResult>? = null
        for ((k, re) in inlinePats) {
            val m = re.find(s) ?: continue
            if (best == null || m.range.first < best.second.range.first) best = k to m
        }
        if (best == null) { sb.append(esc.replace(s, "$1")); return }
        val (k, m) = best
        sb.append(esc.replace(s.substring(0, m.range.first), "$1"))
        val rest = s.substring(m.range.last + 1)
        when (k) {
            "img" -> refs.add(m.groupValues[1])
            "link" -> { val st = sb.length; inline(m.groupValues[1], sb, spans, refs); spans.add(Sp("l", st, sb.length, m.groupValues[2])) }
            "code" -> { val st = sb.length; sb.append(m.groupValues[1]); spans.add(Sp("c", st, sb.length)) }
            else -> {
                val t = when (k) { "b", "b2" -> "b"; "s" -> "s"; else -> "i" }
                val st = sb.length; inline(m.groupValues[1], sb, spans, refs); spans.add(Sp(t, st, sb.length))
            }
        }
        inline(rest, sb, spans, refs)
    }

    fun toRich(md: String): MdResult {
        val sb = StringBuilder(); val spans = ArrayList<Sp>(); val refs = ArrayList<String>()
        var inCode = false
        val lines = md.replace("\r\n", "\n").split("\n")
        for ((idx, raw) in lines.withIndex()) {
            val ls = sb.length
            if (raw.trimStart().startsWith("```")) { inCode = !inCode; continue }
            if (inCode) { sb.append(raw); spans.add(Sp("c", ls, sb.length)); sb.append('\n'); continue }
            var line = raw
            var headT: String? = null
            when {
                rule.matches(line) -> { sb.append(Rich.RULE) }
                head.matches(line) -> { val m = head.find(line)!!; headT = HEADS[m.groupValues[1].length - 1]; inline(m.groupValues[2], sb, spans, refs) }
                task.matches(line) -> { val m = task.find(line)!!; sb.append(m.groupValues[1]).append(if (m.groupValues[2] == " ") Rich.CHK else Rich.CHD); inline(m.groupValues[3], sb, spans, refs) }
                bullet.matches(line) -> { val m = bullet.find(line)!!; sb.append(m.groupValues[1]).append(Rich.BUL); inline(m.groupValues[2], sb, spans, refs) }
                num.matches(line) -> { val m = num.find(line)!!; sb.append(m.groupValues[1]).append(m.groupValues[2]).append(". "); inline(m.groupValues[3], sb, spans, refs) }
                quote.matches(line) -> { val m = quote.find(line)!!; sb.append(Rich.QUO); inline(m.groupValues[1], sb, spans, refs) }
                else -> inline(line, sb, spans, refs)
            }
            if (headT != null) spans.add(Sp(headT, ls, sb.length))
            if (idx < lines.size - 1) sb.append('\n')
        }
        return MdResult(sb.toString(), Rich.merge(spans), refs)
    }

    // ---- rich -> markdown ----
    fun fromRich(text: String, spans: List<Sp>): String {
        val out = StringBuilder()
        var pos = 0
        val lines = text.split("\n")
        for ((li, line) in lines.withIndex()) {
            val ls = pos; val le = pos + line.length
            var body = line; var off = 0
            var prefix = ""
            when {
                line.startsWith(Rich.CHK) -> { prefix = "- [ ] "; off = 2 }
                line.startsWith(Rich.CHD) -> { prefix = "- [x] "; off = 2 }
                line.startsWith(Rich.BUL) -> { prefix = "- "; off = 2 }
                line.startsWith(Rich.QUO) -> { prefix = "> "; off = 2 }
                line == Rich.RULE -> { out.append("---"); if (li < lines.size - 1) out.append('\n'); pos = le + 1; continue }
            }
            val head = HEADS.firstOrNull { h -> spans.any { it.t == h && it.s <= ls && it.e >= le && le > ls } }
            if (head != null) prefix = "#".repeat(HEADS.indexOf(head) + 1) + " "
            val codeLine = le > ls && spans.any { it.t == "c" && it.s <= ls && it.e >= le }
            if (codeLine) { out.append("    ").append(line) }
            else {
                out.append(prefix)
                val a = ls + off
                var i = a
                while (i < le) {
                    fun styles(p: Int) = spans.filter { it.s <= p && it.e > p && it.t in listOf("b", "i", "s", "c", "l") }.map { it.t + it.a }.toSet()
                    val st = styles(i)
                    var j = i + 1
                    while (j < le && styles(j) == st) j++
                    val seg = text.substring(i, j)
                    var s = seg.replace(Regex("([\\\\`*_\\[\\]])"), "\\\\$1")
                    val lead = s.length - s.trimStart().length; val trail = s.length - s.trimEnd().length
                    if (s.isBlank()) { out.append(seg) } else {
                        var core = s.trim()
                        if (st.any { it.startsWith("c") }) core = "`" + seg.trim() + "`"
                        if (st.any { it.startsWith("b") }) core = "**$core**"
                        if (st.any { it.startsWith("i") }) core = "*$core*"
                        if (st.any { it.startsWith("s") }) core = "~~$core~~"
                        st.firstOrNull { it.startsWith("l") }?.let { core = "[$core](${it.substring(1)})" }
                        out.append(" ".repeat(lead)).append(core).append(" ".repeat(trail))
                    }
                    i = j
                }
            }
            if (li < lines.size - 1) out.append('\n')
            pos = le + 1
        }
        return out.toString()
    }
}
