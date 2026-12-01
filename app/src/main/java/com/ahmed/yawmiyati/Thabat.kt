package com.ahmed.yawmiyati

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class Habit(val id: Long, var name: String, var startMs: Long, var perDay: Double, var bestMs: Long, var resets: Int, var kind: Int = 0, var checks: MutableSet<Long> = mutableSetOf(), var remH: Int = -1, var remM: Int = 0, var desc: String = "")

const val DAY = 86_400_000L
val MILESTONES = listOf(1, 3, 7, 14, 21, 30, 60, 90, 180, 365, 730)
private val MILE_EN = mapOf(1 to "Day one done. A calm start.", 3 to "3 days. The hardest part is behind you.", 7 to "A full week. Keep the same calm pace.", 14 to "Two weeks. Your steadiness shows.", 21 to "3 weeks. A new habit is forming.", 30 to "A full month. Worth pausing to appreciate.", 60 to "Two months. Real steadiness.", 90 to "3 months. You are somewhere different now.", 180 to "6 months. A journey worth respecting.", 365 to "A full year. Congratulations on your steadiness.", 730 to "Two years. An exceptional achievement.")
val MILE_MSGS = mapOf(
    1 to listOf("أول يوم عدّى. بداية هادية وحلوة.", "يوم كامل. خطوة أولى مهمة."),
    3 to listOf("٣ أيام. الأصعب في الأول وإنت عدّيته.", "٣ أيام ماشي فيها بثبات."),
    7 to listOf("أسبوع كامل. كمل بنفس الهدوء.", "٧ أيام. حاجة تتفرح بيها."),
    14 to listOf("أسبوعين. ثباتك واضح.", "١٤ يوم. إنت بتبني حاجة حقيقية."),
    21 to listOf("٣ أسابيع. العادة الجديدة بتتكون.", "٢١ يوم. فخور بيك."),
    30 to listOf("شهر كامل. إنجاز يستاهل وقفة.", "شهر. كمل بخطوتك."),
    60 to listOf("شهرين. ثبات حقيقي.", "٦٠ يوم. اللي بتعمله بيفرق."),
    90 to listOf("٣ شهور. إنت في مكان مختلف دلوقتي.", "٩٠ يوم. كمل بهدوء."),
    180 to listOf("٦ شهور. رحلة تستاهل الاحترام.", "نص سنة. إنجاز كبير."),
    365 to listOf("سنة كاملة. مبروك على ثباتك.", "١ سنة. إنت أقوى مما كنت فاكر."),
    730 to listOf("سنتين. إنجاز استثنائي.", "٢ سنة من الثبات. كمل."))

fun loadHabits(c: Context): MutableList<Habit> {
    val raw = prefs(c).getString("habits", null) ?: return mutableListOf()
    val a = JSONArray(raw); val out = mutableListOf<Habit>()
    for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(Habit(o.getLong("id"), o.getString("name"), o.getLong("start"), o.getDouble("perDay"), o.optLong("best", 0), o.optInt("resets", 0), o.optInt("kind", 0), o.optString("checks", "").split(",").mapNotNull { x -> x.toLongOrNull() }.toMutableSet(), o.optInt("remH", -1), o.optInt("remM", 0), o.optString("desc", ""))) }
    return out
}
fun saveHabits(c: Context, l: List<Habit>) {
    val a = JSONArray(); l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("start", it.startMs).put("perDay", it.perDay).put("best", it.bestMs).put("resets", it.resets).put("kind", it.kind).put("checks", it.checks.joinToString(",")).put("remH", it.remH).put("remM", it.remM).put("desc", it.desc)) }
    prefs(c).edit().putString("habits", a.toString()).apply(); scheduleMilestones(c); updateWidgets(c)
}
class HNote(val t: Long, val text: String)
fun loadNotes(c: Context, id: Long): List<HNote> {
    val raw = prefs(c).getString("hnotes_$id", null) ?: return emptyList()
    val a = JSONArray(raw); return (0 until a.length()).map { val o = a.getJSONObject(it); HNote(o.getLong("t"), o.getString("x")) }
}
fun saveNotes(c: Context, id: Long, l: List<HNote>) { val a = JSONArray(); l.forEach { a.put(JSONObject().put("t", it.t).put("x", it.text)) }; prefs(c).edit().putString("hnotes_$id", a.toString()).apply() }
fun streakOf(h: Habit): Int { var d = LocalDate.now().toEpochDay(); if (d !in h.checks) d--; var n = 0; while (d in h.checks) { n++; d-- }; return n }
fun bestStreakOf(h: Habit): Int { var best = 0; var run = 0; var prev = Long.MIN_VALUE; for (d in h.checks.sorted()) { run = if (d == prev + 1) run + 1 else 1; if (run > best) best = run; prev = d }; return best }
/** Days to show for any habit: quit = days clean, build = current streak. */
fun habitDays(h: Habit): Long = if (h.kind == 1) streakOf(h).toLong() else (System.currentTimeMillis() - h.startMs).coerceAtLeast(0) / DAY
fun habitBest(h: Habit): Long = if (h.kind == 1) bestStreakOf(h).toLong() else maxOf(h.bestMs, System.currentTimeMillis() - h.startMs).coerceAtLeast(0) / DAY

class HabitRemReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val en = prefs(c).getBoolean("en", false); fun s(a: String, b: String) = if (en) b else a
    fun ad(x: String) = if (en) x else arabicDigits(x)
    fun adate(d: LocalDate) = dateStr(d, en)

        val h = loadHabits(c).firstOrNull { it.id == i.getLongExtra("hid", -1) } ?: return
        scheduleHabitReminders(c)
        if (LocalDate.now().toEpochDay() in h.checks) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("thabat", "Thabat", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 13, Intent(c, MainActivity::class.java).setAction("open_thabat").putExtra("dest", "thabat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = if (prefs(c).getBoolean("thabat_names", false)) h.name + s(": سجّل النهارده",": check in today") else s("وقت تسجيل عادتك النهارده","Time to check in on your habit today")
        nm.notify(8000 + (h.id % 10000).toInt(), android.app.Notification.Builder(c, "thabat").setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(s("ثبات","Thabat")).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }
}
fun scheduleHabitReminders(c: Context) {
    val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    loadHabits(c).forEach { h ->
        val pi = PendingIntent.getBroadcast(c, 6000 + (h.id % 10000).toInt(), Intent(c, HabitRemReceiver::class.java).putExtra("hid", h.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        if (h.kind != 1 || h.remH < 0) return@forEach
        val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, h.remH); set(java.util.Calendar.MINUTE, h.remM); set(java.util.Calendar.SECOND, 0); if (timeInMillis <= System.currentTimeMillis() + 1000) add(java.util.Calendar.DAY_OF_YEAR, 1) }
        setAlarm(c, am, cal.timeInMillis, pi)
    }
}

fun habitSnapshot(h: Habit, en: Boolean): String {
    fun s(a: String, b: String) = if (en) b else a
    fun ad(x: String) = if (en) x else arabicDigits(x)
    fun adate(d: LocalDate) = dateStr(d, en)
    if (h.kind == 1) return s("ثبات | ${h.name}: ${ad(streakOf(h).toString())} يوم متتالي · ","Thabat | ${h.name}: ${ad(streakOf(h).toString())}-day streak · ") + adate(LocalDate.now())
    val el = System.currentTimeMillis() - h.startMs; val d = el / DAY
    val saved = (el / DAY.toDouble() * h.perDay).toLong()
    return s("ثبات | ${h.name}: ${ad(d.toString())} يوم","Thabat | ${h.name}: ${ad(d.toString())} days") + " · " + adate(LocalDate.now())
}

fun scheduleMilestones(c: Context) {
    val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val now = System.currentTimeMillis()
    loadHabits(c).forEach { h ->
        val pi = PendingIntent.getBroadcast(c, 5000 + (h.id % 10000).toInt(), Intent(c, MileReceiver::class.java).putExtra("hid", h.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        if (h.kind == 1) return@forEach
        if (!prefs(c).getBoolean("thabat_notif", true)) return@forEach
        val next = MILESTONES.firstOrNull { h.startMs + it * DAY > now + 1000 } ?: return@forEach
        setAlarm(c, am, h.startMs + next * DAY, pi)
    }
    scheduleHabitReminders(c)
}
class MileReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val en = prefs(c).getBoolean("en", false); fun s(a: String, b: String) = if (en) b else a
    fun ad(x: String) = if (en) x else arabicDigits(x)
    fun adate(d: LocalDate) = dateStr(d, en)

        val h = loadHabits(c).firstOrNull { it.id == i.getLongExtra("hid", -1) } ?: return
        scheduleMilestones(c)
        val p = prefs(c); if (!p.getBoolean("thabat_notif", true)) return
        val days = ((System.currentTimeMillis() - h.startMs) / DAY + 0.5).toInt()
        val m = MILESTONES.lastOrNull { it <= days } ?: return
        val msg = if (en) (MILE_EN[m] ?: "A new milestone.") else (MILE_MSGS[m] ?: listOf("إنجاز جديد.")).random()
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("thabat", "Thabat", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 13, Intent(c, MainActivity::class.java).setAction("open_thabat").putExtra("dest", "thabat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = if (p.getBoolean("thabat_names", false)) h.name + ": " + msg else msg   // lock screen stays private unless he enables names
        nm.notify(7000 + (h.id % 10000).toInt(), android.app.Notification.Builder(c, "thabat").setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(s("ثبات","Thabat")).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }
}

@Composable
private fun CounterRow(en: Boolean, label: String, value: Long, frac: Float) {
    fun s(a: String, b: String) = if (en) b else a
    fun ad(x: String) = if (en) x else arabicDigits(x)
    fun adate(d: LocalDate) = dateStr(d, en)
    val f by animateFloatAsState(frac.coerceIn(0f, 1f), androidx.compose.animation.core.tween(350), label = "tr")
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(label, 14, color = InkDim, modifier = Modifier.weight(1f).padding(end = 12.dp))
            T(ad(value.toString()), 22, true, Accent)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Soft)) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(Accent))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ThabatScreen(en: Boolean, topPad: androidx.compose.ui.unit.Dp) {
    fun s(a: String, b: String) = if (en) b else a
    fun ad(x: String) = if (en) x else arabicDigits(x)
    fun adate(d: LocalDate) = dateStr(d, en)
    val ctx = LocalContext.current
    val dRev = dataRev
    var habits by remember(dRev) { mutableStateOf(loadHabits(ctx).toList()) }
    var hMenu by remember { mutableStateOf<Habit?>(null) }
    var hDel by remember { mutableStateOf<Habit?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    var addDlg by remember { mutableStateOf<Habit?>(null) }
    var newH by remember { mutableStateOf(false) }
    var resetDlg by remember { mutableStateOf<Habit?>(null) }
    var openId by remember { mutableStateOf<Long?>(null) }
    val p = remember { prefs(ctx) }
    val today = LocalDate.now().toString()
    var pledged by remember { mutableStateOf(p.getString("pledge_day", "") == today) }
    var mood by remember { mutableStateOf(p.getString("review_$today", "") ?: "") }
    fun commit(l: List<Habit>) { habits = l; saveHabits(ctx, l) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(topPad))
        if (openId == null) Row(verticalAlignment = Alignment.CenterVertically) {
            T(s("عاداتي","Habits"), 18, true, modifier = Modifier.weight(1f), maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.clip(RoundedCornerShape(50)).background(Accent).clickable { newH = true }.padding(horizontal = 16.dp, vertical = 8.dp)) { T(s("+ عادة جديدة","+ New habit"), 14, true, OnAccent) }
        } else {
            BackHandlerCompat { openId = null }
            Box(Modifier.clip(RoundedCornerShape(50)).background(Soft).clickable { openId = null }.padding(horizontal = 16.dp, vertical = 8.dp)) { T(s("→ كل العادات","← All habits"), 14, true, Accent) }
        }
        Spacer(Modifier.height(10.dp))
        if (habits.isEmpty() && openId == null) GlassCard(Modifier.fillMaxWidth()) { T(s("ضيف أول عادة: اكتساب (تسجّلها كل يوم) أو اقلاع (عداد بيمشي لحظة بلحظة). كل حاجة على موبايلك.","Add your first habit: Build (check in every day) or Quit (a live counter). Everything stays on your phone."), 15, color = InkDim, modifier = Modifier.padding(18.dp)) }
        habits.forEach { h ->
          if (openId == null) {
            val dd = habitDays(h)
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.combinedClickable(onLongClick = { hMenu = h }, onClick = { openId = h.id }).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TU(h.name, 20, true, modifier = Modifier.weight(1f).padding(end = 12.dp))
                        T(ad(dd.toString()) + (if (h.kind == 1) s(" يوم متتالي"," day streak") else s(" يوم"," days")), 14, true, Accent)
                    }
                    T((if (h.kind == 1) s("اكتساب","Build") else s("اقلاع","Quit")) + s(" · بدأت "," · started ") + adate(java.time.Instant.ofEpochMilli(h.startMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate()), 12, color = InkDim, modifier = Modifier.padding(top = 2.dp))
                    if (h.desc.isNotBlank()) TU(h.desc, 14, color = InkDim, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
                }
            }
          } else if (h.id != openId) {
          } else if (h.kind == 1) {
            val st = streakOf(h); val tdy = LocalDate.now().toEpochDay()
            val prevM = MILESTONES.lastOrNull { it <= st } ?: 0; val nextM = MILESTONES.firstOrNull { it > st } ?: (st + 1)
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TU(h.name, 20, true, modifier = Modifier.weight(1f).padding(end = 12.dp).clickable { addDlg = h })
                        T(s("اكتساب · الهدف الجاي: ${ad(nextM.toString())} يوم","Build · Next goal: ${ad(nextM.toString())} days"), 12, color = InkDim)
                    }
                    Spacer(Modifier.height(6.dp))
                    CounterRow(en, s("أيام متتالية","Streak days"), st.toLong(), ((st - prevM).toFloat() / (nextM - prevM)).coerceIn(0f, 1f))
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (k in 6 downTo 0) { val dd = tdy - k; Box(Modifier.size(14.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (dd in h.checks) Accent else Soft)) }
                    }
                    T(s("أطول سلسلة: ${ad(bestStreakOf(h).toString())} يوم · إجمالي التسجيلات: ${ad(h.checks.size.toString())}","Longest streak: ${ad(bestStreakOf(h).toString())} days · Total check-ins: ${ad(h.checks.size.toString())}"), 12, color = InkDim, modifier = Modifier.padding(top = 8.dp))
                    val done = tdy in h.checks
                    Box(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(if (done) Soft else Accent).clickable { if (done) h.checks.remove(tdy) else h.checks.add(tdy); commit(habits.toList()) }.padding(horizontal = 18.dp, vertical = 9.dp)) { T(if (done) s("اتسجلت النهارده (اضغط للتراجع)","Checked in today (tap to undo)") else s("سجّلت النهارده","Check in today"), 14, true, if (done) InkDim else OnAccent) }
                }
            }
          } else {
            val el = (now - h.startMs).coerceAtLeast(0)
            val d = el / DAY; val hh = (el / 3_600_000) % 24; val mm = (el / 60_000) % 60; val ss = (el / 1000) % 60
            val prev = MILESTONES.lastOrNull { it <= d } ?: 0; val next = MILESTONES.firstOrNull { it > d } ?: (d + 1).toInt()
            val dayFrac = ((el / DAY.toDouble()) - prev) / (next - prev)
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TU(h.name, 20, true, modifier = Modifier.weight(1f).padding(end = 12.dp).clickable { addDlg = h })
                        T(s("المحطة الجاية: ${ad(next.toString())} يوم","Next milestone: ${ad(next.toString())} days"), 12, color = InkDim)
                    }
                    Spacer(Modifier.height(6.dp))
                    CounterRow(en, s("أيام","Days"), d, dayFrac.toFloat()); CounterRow(en, s("ساعات","Hours"), hh, hh / 24f); CounterRow(en, s("دقائق","Minutes"), mm, mm / 60f); CounterRow(en, s("ثواني","Seconds"), ss, ss / 60f)
                    Spacer(Modifier.height(8.dp))
                    T(s("اقلاع · أطول سلسلة: ${ad((maxOf(h.bestMs, el) / DAY).toString())} يوم · الانتكاسات: ${ad(h.resets.toString())}","Quit · Longest streak: ${ad((maxOf(h.bestMs, el) / DAY).toString())} days · Relapses: ${ad(h.resets.toString())}"), 12, color = InkDim)
                    Box(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(Soft).clickable { resetDlg = h }.padding(horizontal = 16.dp, vertical = 8.dp)) { T(s("بدأت من جديد","I started over"), 13, true, InkDim) }
                }
            }
          }
        }
        val oh = habits.firstOrNull { it.id == openId }
        if (oh != null) {
            var notes by remember(oh.id) { mutableStateOf(loadNotes(ctx, oh.id)) }
            var txt by remember(oh.id) { mutableStateOf("") }
            if (oh.desc.isNotBlank()) TU(oh.desc, 14, color = InkDim, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            T(s("ملاحظاتي","My notes"), 17, true, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    BasicTextField(txt, { txt = it }, textStyle = TextStyle(color = Ink, fontSize = 16.sp, fontFamily = Plex, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                        decorationBox = { inner -> Box { if (txt.isEmpty()) T(s("اكتب ملاحظة عن اليوم مع العادة دي...","Write a note about today with this habit..."), 15, color = InkDim); inner() } })
                    Box(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(if (txt.isBlank()) Soft else Accent).clickable { if (txt.isNotBlank()) { notes = listOf(HNote(System.currentTimeMillis(), txt.trim())) + notes; saveNotes(ctx, oh.id, notes); txt = "" } }.padding(horizontal = 18.dp, vertical = 9.dp)) { T(s("إضافة","Add"), 14, true, if (txt.isBlank()) InkDim else OnAccent) }
                }
            }
            notes.forEach { nt ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Column(Modifier.width(18.dp).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Accent)) }
                    GlassCard(Modifier.weight(1f)) {
                        Column(Modifier.combinedClickable(onLongClick = { notes = notes.filter { it !== nt }; saveNotes(ctx, oh.id, notes) }, onClick = {}).padding(12.dp)) {
                            T(adate(java.time.Instant.ofEpochMilli(nt.t).atZone(java.time.ZoneId.systemDefault()).toLocalDate()) + " · " + timeStr(nt.t, en), 12, color = InkDim)
                            TU(nt.text, 15, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            if (notes.isNotEmpty()) T(s("اضغط مطولا على ملاحظة لحذفها.","Long-press a note to delete it."), 11, color = InkDim, modifier = Modifier.padding(top = 8.dp))
        }
        if (openId == null) {
        Spacer(Modifier.height(10.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                T(s("تعهد اليوم","Today's pledge"), 17, true)
                T(if (pledged) s("تعهدت النهارده. كمل.","You pledged today. Keep going.") else s("أتعهد النهارده إني أكمل على ثباتي.","I pledge to stay steady today."), 13, color = InkDim)
                Box(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(if (pledged) Soft else Accent).clickable { pledged = true; p.edit().putString("pledge_day", today).apply() }.padding(horizontal = 18.dp, vertical = 9.dp)) { T(if (pledged) s("تم ✓","Done ✓") else s("أتعهد","I pledge"), 14, true, if (pledged) Accent else OnAccent) }
                Spacer(Modifier.height(14.dp))
                T(s("مراجعة الليلة","Night review"), 17, true)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("good" to s("يوم كويس","Good day"), "ok" to s("عادي","Okay"), "hard" to s("كان صعب","Hard day")).forEach { (k, l) ->
                        Box(Modifier.clip(RoundedCornerShape(50)).background(if (mood == k) Accent else Soft).clickable { mood = k; p.edit().putString("review_$today", k).apply() }.padding(horizontal = 14.dp, vertical = 8.dp)) { T(l, 14, true, if (mood == k) OnAccent else InkDim) }
                    }
                }
            }
        }
        }
        Spacer(Modifier.height(130.dp))
    }
    hMenu?.let { h -> ActionSheet(h.name, listOf(Act(s("فتح","Open")) { openId = h.id }, Act(s("تعديل","Edit")) { addDlg = h }, Act(s("حذف","Delete"), true) { hDel = h }), { hMenu = null }) }
    hDel?.let { h -> ConfirmDlg(s("حذف العادة؟","Delete habit?"), s("هتتمسح العادة وسجلها. تقدر تتراجع.","The habit and its history are removed. You can undo."), en, s("حذف","Delete"), { hDel = null }) { val old = prefs(ctx).getString("habits", null); pushPrefUndo(ctx, "habits", old, "حذف عادة", "Delete habit"); commit(habits.filter { it.id != h.id }); openId = null } }
    if (newH || addDlg != null) {
        val ed = addDlg
        var kind by remember(ed, newH) { mutableStateOf(ed?.kind ?: -1) }
        var name by remember(ed, newH) { mutableStateOf(ed?.name ?: "") }
        var saveOn by remember(ed, newH) { mutableStateOf(ed != null && ed.perDay > 0) }
        var per by remember(ed, newH) { mutableStateOf(if (ed != null && ed.perDay > 0) ed.perDay.toLong().toString() else "") }
        var ago by remember(ed, newH) { mutableStateOf("") }
        var desc by remember(ed, newH) { mutableStateOf(ed?.desc ?: "") }
        var remOn by remember(ed, newH) { mutableStateOf(ed != null && ed.remH >= 0) }
        var rh by remember(ed, newH) { mutableStateOf(if (ed != null && ed.remH >= 0) ed.remH.toString() else "21") }
        var rm by remember(ed, newH) { mutableStateOf(if (ed != null && ed.remH >= 0) ed.remM.toString() else "0") }
        @Composable fun fld(v: String, hint: String, num: Boolean, mod: Modifier = Modifier.fillMaxWidth(), set: (String) -> Unit) = BasicTextField(v, set, textStyle = TextStyle(color = Ink, fontSize = 17.sp, fontFamily = Plex, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(keyboardType = if (num) KeyboardType.Number else KeyboardType.Text), modifier = mod.background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp),
            decorationBox = { inner -> Box { if (v.isEmpty()) T(hint, 16, color = InkDim); inner() } })
        AlertDialog(onDismissRequest = { newH = false; addDlg = null }, containerColor = Panel, title = { T(if (ed == null) s("عادة جديدة","New habit") else s("تعديل العادة","Edit habit"), 18, true) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (ed == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to s("اكتساب عادة","Build a habit"), 0 to s("اقلاع عن عادة","Quit a habit")).forEach { (k, l) -> Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (kind == k) Accent else Soft).clickable { kind = k }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) { T(l, 15, true, if (kind == k) OnAccent else InkDim) } }
                }
                if (kind >= 0) {
                    fld(name, if (kind == 1) s("اسم العادة (مثلا: قراءة)","Habit name (e.g. Reading)") else s("اسم العادة اللي بتبطلها","Name of the habit you are quitting"), false) { name = it }
                    fld(desc, s("وصف قصير (اختياري)","Short description (optional)"), false) { desc = it }
                    if (kind == 0) {
                        if (ed == null) fld(ago, s("عدّى كام يوم لحد دلوقتي؟ (اختياري)","How many days so far? (optional)"), true) { ago = it.filter { c -> c.isDigit() } }
                    } else {
                        T(s("هتسجّل كل يوم بزرار، والسلسلة بتتحسب بالأيام المتتالية.","You check in each day with a button; the streak counts consecutive days."), 13, color = InkDim)
                        Row(verticalAlignment = Alignment.CenterVertically) { T(s("تذكير يومي (اختياري)","Daily reminder (optional)"), 14, color = InkDim, modifier = Modifier.weight(1f)); MintSwitch(remOn, { remOn = it }) }
                        if (remOn) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            fld(rh, s("الساعة (٠-٢٣)","Hour (0-23)"), true, Modifier.weight(1f)) { rh = it.filter { c -> c.isDigit() }.take(2) }
                            fld(rm, s("الدقيقة","Minute"), true, Modifier.weight(1f)) { rm = it.filter { c -> c.isDigit() }.take(2) }
                        }
                    }
                }
            } },
            confirmButton = { TextButton({
                if (name.isNotBlank() && kind >= 0) {
                    val pd = 0.0
                    val h2 = (rh.toIntOrNull() ?: 21).coerceIn(0, 23); val m2 = (rm.toIntOrNull() ?: 0).coerceIn(0, 59)
                    if (ed == null) commit(habits + Habit(System.currentTimeMillis(), name.trim(), System.currentTimeMillis() - (if (kind == 0) (ago.toLongOrNull() ?: 0) else 0L) * DAY, pd, 0, 0, kind, mutableSetOf(), if (kind == 1 && remOn) h2 else -1, m2, desc.trim()))
                    else { ed.name = name.trim(); ed.remH = if (ed.kind == 1 && remOn) h2 else -1; ed.remM = m2; ed.desc = desc.trim(); commit(habits.toList()) }
                }
                newH = false; addDlg = null }) { T(s("حفظ","Save"), 15, true, Accent) } },
            dismissButton = { Row { if (ed != null) TextButton({ hDel = ed; addDlg = null }) { T(s("حذف","Delete"), 15, color = androidx.compose.ui.graphics.Color(0xFFD05A5A)) }; TextButton({ newH = false; addDlg = null }) { T(s("إلغاء","Cancel"), 15, color = InkDim) } } })
    }
    resetDlg?.let { h ->
        AlertDialog(onDismissRequest = { resetDlg = null }, containerColor = Panel, title = { T(s("تبدأ من جديد؟","Start over?"), 18, true) }, text = { T(s("العداد هيرجع صفر، وأطول سلسلة بتتحفظ. ولا حكم عليك: كل يوم فرصة جديدة.","The counter resets to zero and your longest streak is kept. No judgment: every day is a new chance."), 14, color = InkDim) },
            confirmButton = { TextButton({ val el = System.currentTimeMillis() - h.startMs; if (el > h.bestMs) h.bestMs = el; h.startMs = System.currentTimeMillis(); h.resets++; commit(habits.toList()); resetDlg = null }) { T(s("ابدأ من جديد","Start over"), 15, true, Accent) } },
            dismissButton = { TextButton({ resetDlg = null }) { T(s("إلغاء","Cancel"), 15, color = InkDim) } })
    }
}
