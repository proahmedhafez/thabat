package com.ahmed.yawmiyati

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class Stats(
    val entries: Int, val days: Int, val words: Int, val avgWords: Int,
    val curStreak: Int, val longStreak: Int,
    val perMonth: IntArray, val year: Int,
    val perWeekday: Map<DayOfWeek, Int>, val perPart: IntArray, // morning, afternoon, evening, night
    val topTags: List<Pair<String, Int>>, val perJournal: List<Pair<String, Int>>,
    val photos: Int, val last30: Int
)

fun wordCount(s: String) = s.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

fun computeStats(list: List<E>, journals: List<J>, tagsOf: (Long) -> List<String>, mediaCount: Int, today: LocalDate = LocalDate.now()): Stats {
    val zone = ZoneId.systemDefault()
    val dts = list.map { Instant.ofEpochMilli(it.created).atZone(zone) }
    val dates = dts.map { it.toLocalDate() }.toSortedSet()
    val words = list.sumOf { wordCount(it.body) }
    // streaks
    var longest = 0; var run = 0; var prev: LocalDate? = null
    for (d in dates) { run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1; if (run > longest) longest = run; prev = d }
    var cur = 0
    var d = if (dates.contains(today)) today else today.minusDays(1)
    while (dates.contains(d)) { cur++; d = d.minusDays(1) }
    val pm = IntArray(12); dts.filter { it.year == today.year }.forEach { pm[it.monthValue - 1]++ }
    val wd = DayOfWeek.values().associateWith { w -> dts.count { it.dayOfWeek == w } }
    val parts = IntArray(4)
    dts.forEach { val h = it.hour; parts[when { h in 5..11 -> 0; h in 12..16 -> 1; h in 17..21 -> 2; else -> 3 }]++ }
    val tagCount = HashMap<String, Int>()
    list.forEach { e -> tagsOf(e.id).forEach { tagCount[it] = (tagCount[it] ?: 0) + 1 } }
    val pj = journals.map { j -> j.name to list.count { it.journalId == j.id } }.filter { it.second > 0 }.sortedByDescending { it.second }
    val l30 = dates.count { !it.isBefore(today.minusDays(29)) }
    return Stats(list.size, dates.size, words, if (list.isEmpty()) 0 else words / list.size, cur, longest, pm, today.year, wd, parts,
        tagCount.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }, pj, mediaCount, l30)
}

@Composable
fun ThemeLangButtons(en: Boolean, toggleLang: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = Theme.dark
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconButton({ setDark(ctx, !dark) }) {
            androidx.compose.animation.Crossfade(dark, animationSpec = androidx.compose.animation.core.tween(350), label = "ti") { d ->
                Icon(if (d) Icons.Filled.DarkMode else Icons.Filled.LightMode, null, tint = Ink)
            }
        }
        IconButton(toggleLang) { Icon(Icons.Filled.Translate, null, tint = Ink) }
    }
}

@Composable
fun StatsContent(en: Boolean, topPad: androidx.compose.ui.unit.Dp, journals: List<J>, rev: Int, toggleLang: () -> Unit, onOpen: (Long) -> Unit) {
    fun s(ar: String, e: String) = if (en) e else ar
    fun n(i: Int) = if (en) i.toString() else arabicDigits(i.toString())
    val st = remember(rev) {
        val all = store.entries(null, false)
        val media = all.sumOf { store.media(it.id).size }
        computeStats(all, store.journals(), { store.tags(it) }, media)
    }
    val otd = remember(rev) { onThisDay(store.entries(null, false)) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(topPad))
            Spacer(Modifier.height(22.dp))
            T(s("الإحصائيات", "Statistics"), 18, true)
            Spacer(Modifier.height(10.dp))
            @Composable fun Tile(label: String, value: String, mod: Modifier) = GlassCard(mod) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp)) { T(value, 28, true, Accent); T(label, 13, color = InkDim) }
            }
            val hs0 = loadHabits(androidx.compose.ui.platform.LocalContext.current)
            val bestT = hs0.maxOfOrNull { habitBest(it) } ?: 0L
            @Composable fun Mini(label: String, value: String, mod: Modifier) = GlassCard(mod, RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(value, 17, true, Accent, maxLines = 1); T(label, 10, color = InkDim, maxLines = 1) }
            }
            val bld = hs0.filter { it.kind == 1 }; val qt = hs0.filter { it.kind == 0 }
            val ctxS = androidx.compose.ui.platform.LocalContext.current
            val all = linkedMapOf(
                "entries" to (s("مدخلات", "Entries") to n(st.entries)), "days" to (s("أيام تدوين", "Writing days") to n(st.days)),
                "longest" to (s("أطول سلسلة تدوين", "Longest writing streak") to n(st.longStreak)), "best" to (s("أطول ثبات", "Longest Thabat") to n(bestT.toInt())),
                "build" to (s("عادات اكتساب", "Habits building") to n(bld.size)), "quit" to (s("عادات اقلاع", "Habits quitting") to n(qt.size)),
                "streak" to (s("السلسلة الحالية", "Current streak") to n(st.curStreak)), "words" to (s("إجمالي الكلمات", "Total words") to n(st.words)),
                "avg" to (s("متوسط الكلمات للمدخل", "Avg words / entry") to n(st.avgWords)), "last30" to (s("أيام تدوين في آخر ٣٠ يوم", "Days journaled, last 30") to n(st.last30)),
                "media" to (s("مرفقات", "Attachments") to n(st.photos)))
            var order by remember { mutableStateOf(run { val sv = prefs(ctxS).getString("stat_order", "")!!.split(",").filter { it in all.keys }.distinct(); sv + all.keys.filter { it !in sv } }) }
            var arrange by remember { mutableStateOf(false) }
            val ordered = order.map { all[it]!! }
            val main6 = ordered.take(6)
            val rest = ordered.drop(6)
            @Composable fun Grid(items: List<Pair<String, String>>, pencil: Boolean = false) {
                val rows = items.chunked(2)
                rows.forEachIndexed { ri, r ->
                    Row(Modifier.fillMaxWidth().padding(top = if (ri == 0) 0.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        r.forEach { (l, v) -> Tile(l, v, Modifier.weight(1f)) }
                        if (r.size == 1) {
                            if (pencil) GlassCard(Modifier.weight(1f).height(86.dp).clickable { arrange = true }) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Edit, null, tint = Accent, modifier = Modifier.size(28.dp)) } }
                            else Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (pencil && items.size % 2 == 0) Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.CenterEnd) { IconButton({ arrange = true }) { Icon(Icons.Filled.Edit, null, tint = Accent) } }
            }
            if (arrange) androidx.compose.material3.AlertDialog(onDismissRequest = { arrange = false }, containerColor = Panel,
                title = { T(s("رتّب الإحصائيات", "Arrange statistics"), 18, true) },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    T(s("أول ٦ كروت بتظهر دايما. حرّك الكارت لفوق عشان يبقى من الأساسيين.", "The first 6 cards are always shown. Move a card up to make it a main one."), 12, color = InkDim)
                    order.forEachIndexed { i, id ->
                        if (i == 6) T(s("— في المزيد —", "— In More —"), 12, true, InkDim, Modifier.padding(top = 10.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp).background(if (i < 6) Soft else GlassFill, RoundedCornerShape(12.dp)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(all[id]!!.first, 15, true, modifier = Modifier.weight(1f))
                            IconButton({ if (i > 0) { val l = order.toMutableList(); l.add(i - 1, l.removeAt(i)); order = l; prefs(ctxS).edit().putString("stat_order", l.joinToString(",")).apply() } }) { Icon(Icons.Filled.KeyboardArrowUp, null, tint = if (i > 0) Ink else InkDim) }
                            IconButton({ if (i < order.size - 1) { val l = order.toMutableList(); l.add(i + 1, l.removeAt(i)); order = l; prefs(ctxS).edit().putString("stat_order", l.joinToString(",")).apply() } }) { Icon(Icons.Filled.KeyboardArrowDown, null, tint = if (i < order.size - 1) Ink else InkDim) }
                        }
                    }
                } }, confirmButton = { androidx.compose.material3.TextButton({ arrange = false }) { T(s("تم", "Done"), 15, true, Accent) } })
            @Composable fun MoreBtn(open: Boolean, onClick: () -> Unit) {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                    Row(Modifier.clip(RoundedCornerShape(50)).background(Soft).clickable { onClick() }.padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(if (open) s("أقل", "Less") else s("المزيد", "More"), 15, true, Accent)
                        Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
            var more by remember { mutableStateOf(false) }
            var more2 by remember { mutableStateOf(false) }
            Grid(main6)
            androidx.compose.animation.AnimatedVisibility(more) { Column(Modifier.padding(top = 10.dp)) { Grid(rest, true) } }
            MoreBtn(more) { more = !more }

            Spacer(Modifier.height(24.dp))
            T(s("في مثل هذا اليوم", "On This Day"), 18, true)
            Spacer(Modifier.height(8.dp))
            if (otd.isEmpty()) GlassCard(Modifier.fillMaxWidth()) { T(s("مفيش مدخلات في نفس اليوم ده من السنين اللي فاتت لسه.", "No entries from this day in earlier years yet."), 14, color = InkDim, modifier = Modifier.padding(16.dp)) }
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                otd.forEach { (yrs, e) ->
                    T(if (en) (if (yrs == 1) "1 year ago" else "$yrs years ago") else (if (yrs == 1) "من سنة" else "من ${arabicDigits(yrs.toString())} سنين"), 13, true, InkDim)
                    EntryCard(e, journals, en, false) { onOpen(e.id) }
                }
            }
            Spacer(Modifier.height(18.dp))
            Spacer(Modifier.height(10.dp))
            @Composable fun Bars(title: String, rows: List<Pair<String, Int>>) {
                Spacer(Modifier.height(18.dp))
                T(title, 16, true)
                Spacer(Modifier.height(8.dp))
                val mx = (rows.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { (l, v) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                T(l, 13, color = InkDim, modifier = Modifier.width(84.dp), maxLines = 1)
                                Box(Modifier.weight(1f).height(10.dp).clip10().background(Soft)) {
                                    Box(Modifier.fillMaxWidth(v.toFloat() / mx).fillMaxHeight().clip10().background(Accent))
                                }
                                T(n(v), 13, modifier = Modifier.width(40.dp).padding(start = 8.dp))
                            }
                        }
                    }
                }
            }
            Bars(s("المدخلات في ${n(st.year).replace("٬", "")}", "Entries in ${st.year}"), (0 until 12).map { (if (en) enMonths[it] else monthNames[it]) to st.perMonth[it] })
            MoreBtn(more2) { more2 = !more2 }
            androidx.compose.animation.AnimatedVisibility(more2) { Column {
            val order = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
            Bars(s("حسب أيام الأسبوع", "By day of week"), order.map { (if (en) it.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) else dayNames[it]!!) to (st.perWeekday[it] ?: 0) })
            Bars(s("حسب وقت اليوم", "By time of day"), listOf(s("صباحا", "Morning") to st.perPart[0], s("ظهرا وعصرا", "Afternoon") to st.perPart[1], s("مساء", "Evening") to st.perPart[2], s("ليلا", "Night") to st.perPart[3]))
            if (st.perJournal.size > 1) Bars(s("حسب الدفتر", "By journal"), st.perJournal)
            if (st.topTags.isNotEmpty()) Bars(s("أكثر الوسوم", "Top tags"), st.topTags.map { "#" + it.first to it.second })
            } }
            Spacer(Modifier.height(210.dp))
        }
    }
}

fun onThisDay(all: List<E>, today: LocalDate = LocalDate.now()): List<Pair<Int, E>> =
    all.mapNotNull { e ->
        val d = toDate(e.created)
        if (d.monthValue == today.monthValue && d.dayOfMonth == today.dayOfMonth && d.year < today.year) (today.year - d.year) to e else null
    }.sortedBy { it.first }

private val enMonths = listOf("Jan","Feb","Mar","Apr","May","Jun","Jul","Aug","Sep","Oct","Nov","Dec")
private fun Modifier.clip10() = this.then(Modifier.clip(RoundedCornerShape(5.dp)))
