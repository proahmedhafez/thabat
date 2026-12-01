package com.ahmed.yawmiyati

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** type: 0 fixed times, 1 repeat, 2 random encouragement repeat. everyH is the interval in MINUTES (name kept for history). */
class Rem(val id: Long, var text: String, var type: Int, var times: List<Int>, var everyH: Int, var fromM: Int, var toM: Int, var days: Int, var sound: Boolean, var on: Boolean, var msgs: List<String>, val journal: Boolean = false)

val ENCOURAGE = listOf("إنت قدها، كمل خطوة صغيرة.", "كل ربع ساعة مذاكرة بيفرق أكتر ما تتخيل.", "خد نفس، وارجع لمكانك. إنت بتتقدم.", "مش لازم تخلص كله دلوقتي، كفاية تبدأ.", "تعبك النهارده هيبان بكرة.", "اللي بتعمله دلوقتي بيبنيك. كمل بهدوء.", "استراحة قصيرة وبعدين كمل، إنت ماشي صح.", "فخور بيك إنك لسه بتحاول.", "خطوة النهارده أحسن من خطة بكرة.", "هدوء وتركيز، والباقي هييجي.")
val JOURNAL_MSGS = listOf("لسه ماكتبتش النهارده. دقيقتين بس لنفسك؟", "يومك يستاهل سطرين. تعالى اكتب.", "مفيش مدخل النهارده لسه، اكتب أي حاجة بسيطة.", "حاجة صغيرة حصلت النهارده تستاهل تتسجل.", "وقت هادي مع نفسك: اكتب اللي حاسه.")
private val DAYORDER = listOf(6, 0, 1, 2, 3, 4, 5) // Sat..Fri, value = DayOfWeek % 7 (Sun = 0)
private val DAYLBL_EN = listOf("S", "S", "M", "T", "W", "T", "F")
private val DAYLBL = listOf("س", "ح", "ن", "ث", "ر", "خ", "ج")

fun loadRems(c: Context): MutableList<Rem> {
    val p = prefs(c)
    val raw = p.getString("rems", null)
    if (raw == null) return mutableListOf(Rem(1, "تذكير الكتابة", 0, listOf(13 * 60, 18 * 60, 21 * 60 + 30), 120, 9 * 60, 22 * 60, 127, true, false, JOURNAL_MSGS, true))
    val a = JSONArray(raw); val out = mutableListOf<Rem>()
    for (i in 0 until a.length()) {
        val o = a.getJSONObject(i)
        fun ints(k: String) = o.getJSONArray(k).let { x -> (0 until x.length()).map { x.getInt(it) } }
        fun strs(k: String) = o.getJSONArray(k).let { x -> (0 until x.length()).map { x.getString(it) } }
        out.add(Rem(o.getLong("id"), o.getString("text"), o.getInt("type"), ints("times"), (if (o.has("em")) o.getInt("em") else o.getInt("every") * 60), o.getInt("from"), o.getInt("to"), o.getInt("days"), o.getBoolean("sound"), o.getBoolean("on"), strs("msgs"), o.optBoolean("journal", false)))
    }
    return out
}
fun saveRems(c: Context, l: List<Rem>) {
    try { val keep = l.map { it.id }.toSet(); val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager; loadRems(c).filter { it.id !in keep }.forEach { am.cancel(remPi(c, it.id)) } } catch (e: Throwable) {}
    val a = JSONArray()
    l.forEach { r -> a.put(JSONObject().put("id", r.id).put("text", r.text).put("type", r.type).put("times", JSONArray(r.times)).put("every", maxOf(1, r.everyH / 60)).put("em", r.everyH).put("from", r.fromM).put("to", r.toM).put("days", r.days).put("sound", r.sound).put("on", r.on).put("msgs", JSONArray(r.msgs)).put("journal", r.journal)) }
    prefs(c).edit().putString("rems", a.toString()).apply()
    scheduleAllRems(c); updateWidgets(c)
}
fun slotMinutes(r: Rem): List<Int> = if (r.type == 0) r.times.sorted() else { val out = mutableListOf<Int>(); var m = r.fromM; val step = r.everyH.coerceAtLeast(5); while (m <= r.toM && out.size < 400) { out.add(m); m += step }; out }
fun nextFire(r: Rem, now: Long): Long? {
    val slots = slotMinutes(r); if (slots.isEmpty() || r.days == 0) return null
    for (d in 0..8) {
        val day = LocalDate.now().plusDays(d.toLong())
        if (r.days and (1 shl (day.dayOfWeek.value % 7)) == 0) continue
        for (m in slots) {
            val t = day.atTime(m / 60, m % 60).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (t > now + 1000) return t
        }
    }
    return null
}
private fun remPi(c: Context, id: Long) = PendingIntent.getBroadcast(c, (id % 100000).toInt() + 100, Intent(c, RemReceiver::class.java).putExtra("rid", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
fun scheduleRem(c: Context, r: Rem) {
    val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pi = remPi(c, r.id); am.cancel(pi)
    if (!r.on) return
    val t = nextFire(r, System.currentTimeMillis()) ?: return
    setAlarm(c, am, t, pi)
}
fun scheduleAllRems(c: Context) { try { loadRems(c).forEach { scheduleRem(c, it) } } catch (e: Throwable) {} }

class RemReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("rid", -1)
        val r = loadRems(c).firstOrNull { it.id == id } ?: return
        scheduleRem(c, r) // next one first
        if (!r.on) return
        if (r.journal) {
            val st = Store(c.applicationContext)
            val wrote = try { st.entries(null, false).any { toDate(it.created) == LocalDate.now() } } catch (e: Throwable) { false }
            if (wrote) return
        }
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = if (r.sound) "rem_snd" else "rem_mute"
        nm.createNotificationChannel(NotificationChannel("rem_snd", "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel("rem_mute", "Reminders (silent)", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val body = if (r.type == 2 || r.journal) (r.msgs.ifEmpty { if (r.journal) JOURNAL_MSGS else ENCOURAGE }).random() else r.text
        val title = if (r.type == 2) r.text else if (r.journal) "ثبات" else "ثبات"
        val open = PendingIntent.getActivity(c, 11, Intent(c, MainActivity::class.java).setAction("open_" + (if (r.journal) "entries" else "remind")).putExtra("dest", if (r.journal) "entries" else "remind").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = android.app.Notification.Builder(c, ch).setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(if (r.type == 1) r.text else title).setContentText(if (r.type == 1) "" else body).setContentIntent(open).setAutoCancel(true).build()
        nm.notify((id % 100000).toInt() + 1000, n)
    }
}
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { scheduleEverything(c) }
}

fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
/** Time of day honoring the 12/24h setting, localized (AM/PM or ص/م, Arabic digits in Arabic). */
fun hmT(m: Int, en: Boolean): String {
    val s = if (clock24) hm(m) else { val h = (m / 60) % 12; "${if (h == 0) 12 else h}:%02d ".format(m % 60) + (if (m / 60 < 12) (if (en) "AM" else "ص") else (if (en) "PM" else "م")) }
    return if (en) s else arabicDigits(s)
}
val IVL_STEPS = listOf(5, 10, 15, 30, 60, 120, 180, 240, 360, 480, 720)
fun ivlStr(min: Int, en: Boolean): String {
    val n = { x: Int -> if (en) x.toString() else arabicDigits(x.toString()) }
    return if (min % 60 == 0) { val h = min / 60; if (en) "$h ${if (h == 1) "hour" else "hours"}" else when (h) { 1 -> "ساعة"; 2 -> "ساعتين"; in 3..10 -> "${n(h)} ساعات"; else -> "${n(h)} ساعة" } }
    else if (en) "$min min" else when (min) { in 3..10 -> "${n(min)} دقايق"; else -> "${n(min)} دقيقة" }
}
private val DNAMES_AR = listOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")
private val DNAMES_EN = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
private fun iso(s: String) = "\u2068" + s + "\u2069"
fun daysText(r: Rem, en: Boolean): String {
    if (r.days == 127) return if (en) "Every day" else "كل يوم"
    val order = listOf(6, 0, 1, 2, 3, 4, 5)
    return order.filter { r.days and (1 shl it) != 0 }.joinToString(if (en) ", " else "، ") { if (en) DNAMES_EN[it] else DNAMES_AR[it] }
}
/** Two clean lines: what/when, then which days. Times are isolated so bidi never scrambles them. */
fun summary(r: Rem, en: Boolean): String {
    val sep = if (en) ", " else "، "
    val l1 = when (r.type) {
        0 -> r.times.sorted().joinToString(sep) { iso(hmT(it, en)) }.ifEmpty { if (en) "No times set" else "مفيش مواعيد" }
        1 -> (if (en) "Every " else "كل ") + iso(ivlStr(r.everyH, en)) + (if (en) ", from " else "، من ") + iso(hmT(r.fromM, en)) + (if (en) " to " else " إلى ") + iso(hmT(r.toM, en))
        else -> (if (en) "Encouragement every " else "تشجيع كل ") + iso(ivlStr(r.everyH, en)) + (if (en) ", from " else "، من ") + iso(hmT(r.fromM, en)) + (if (en) " to " else " إلى ") + iso(hmT(r.toM, en))
    }
    return l1 + "\n" + daysText(r, en)
}
var remEn = false
private fun s0(en: Boolean, a: String, b: String) = if (en) b else a
private fun rs(a: String, b: String) = if (remEn) b else a
private fun newRem(text: String, type: Int, times: List<Int> = emptyList(), every: Int = 2, from: Int = 9 * 60, to: Int = 21 * 60, msgs: List<String> = emptyList()) =
    Rem(System.currentTimeMillis(), text, type, times, every * 60, from, to, 127, true, true, msgs)
private val SUGGEST: List<Pair<String, () -> Rem>> get() = listOf(
    rs("مية","Water") to { newRem(rs("شربت مية؟","Did you drink water?"), 1, every = 2) },
    rs("صلاة","Prayer") to { newRem(rs("صليت؟","Did you pray?"), 0, times = listOf(5 * 60, 12 * 60 + 30, 15 * 60 + 30, 18 * 60, 19 * 60 + 30)) },
    rs("مذاكرة","Study") to { newRem(rs("وقت المذاكرة","Study time"), 2, every = 3, from = 10 * 60, to = 22 * 60, msgs = ENCOURAGE) },
    rs("رياضة","Exercise") to { newRem(rs("وقت الرياضة","Workout time"), 0, times = listOf(18 * 60)) },
    rs("نوم","Sleep") to { newRem(rs("وقت النوم","Bedtime"), 0, times = listOf(23 * 60)) },
    rs("دوا","Medicine") to { newRem(rs("الدوا","Take your medicine"), 0, times = listOf(8 * 60, 20 * 60)) },
    rs("امتنان","Gratitude") to { newRem(rs("اكتب حاجة ممتن ليها","Write something you are grateful for"), 0, times = listOf(22 * 60)) },
    rs("ورد","Quran") to { newRem(rs("ورد القرآن","Quran reading"), 0, times = listOf(21 * 60)) },
    rs("قراءة","Reading") to { newRem(rs("وقت القراءة","Reading time"), 0, times = listOf(21 * 60 + 30)) },
    rs("مشي","Walk") to { newRem(rs("يلا نمشي شوية","Time for a walk"), 0, times = listOf(17 * 60 + 30)) })

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun RemindScreen(en: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    remEn = en
    var rems by remember { mutableStateOf(loadRems(ctx).toList()) }
    var edit by remember { mutableStateOf<Rem?>(null) }
    var isNew by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun ask() { if (android.os.Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) perm.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    var ver by remember { mutableStateOf(0) }
    val dRev = dataRev
    LaunchedEffect(dRev) { rems = loadRems(ctx).toList() }
    var menuR by remember { mutableStateOf<Rem?>(null) }
    var delR by remember { mutableStateOf<Rem?>(null) }
    @Suppress("UNUSED_VARIABLE") val vv = ver
    fun commit(l: List<Rem>, ar: String = "تعديل التذكير", enL: String = "Edit reminder") {
        pushPrefUndo(ctx, "rems", prefs(ctx).getString("rems", null), ar, enL)
        rems = l.toList(); ver++; saveRems(ctx, rems)
    }
    if (edit != null) {
        BackHandlerCompat { edit = null }
        RemEdit(en, edit!!, isNew, onCancel = { edit = null }, onDelete = { r -> delR = r }, onSave = { r ->
            commit(if (rems.any { it.id == r.id }) rems.map { if (it.id == r.id) r else it } else rems + r, if (isNew) "إضافة تذكير" else "تعديل التذكير", if (isNew) "Add reminder" else "Edit reminder"); if (r.on) ask(); edit = null })
        delR?.let { r -> ConfirmDlg(s0(en, "حذف التذكير؟", "Delete reminder?"), s0(en, "هيتلغي ومواعيده هتتشال. تقدر تتراجع.", "It and its alarms are removed. You can undo."), en, s0(en, "حذف", "Delete"), { delR = null }) { commit(rems.filter { it.id != r.id }, "حذف تذكير", "Delete reminder"); edit = null } }
        return
    }
    BackHandlerCompat(onClose)
    Column(Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().navigationBarsPadding().padding(horizontal = ScreenPad).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Ink) }
            T(if (en) "Remind me" else "فكرني", 30, true, modifier = Modifier.weight(1f))
            Box(Modifier.size(48.dp).clip(CircleShape).background(GlassFill).border(BorderStroke(1.dp, GlassStroke), CircleShape).clickable { edit = newRem("", 1); isNew = true }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, null, tint = Accent) }
        }
        rems.forEach { r ->
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { menuR = r }, onClick = { edit = r; isNew = false }).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) { TU(r.text.ifBlank { if (en) "Reminder" else "تذكير" }, 19, true); T(summary(r, en), 13, color = InkDim, modifier = Modifier.padding(top = 2.dp)) }
                    MintSwitch(r.on, { on -> r.on = on; commit(rems, if (on) "تشغيل تذكير" else "إيقاف تذكير", if (on) "Reminder on" else "Reminder off"); if (on) ask() })
                }
            }
        }
        menuR?.let { r -> ActionSheet(r.text.ifBlank { s0(en, "تذكير", "Reminder") }, listOf(Act(s0(en, "تعديل", "Edit")) { edit = r; isNew = false }, Act(if (r.on) s0(en, "إيقاف", "Turn off") else s0(en, "تشغيل", "Turn on")) { r.on = !r.on; commit(rems, "تغيير حالة التذكير", "Reminder toggled"); if (r.on) ask() }, Act(s0(en, "حذف", "Delete"), true) { delR = r }), { menuR = null }) }
        delR?.let { r -> ConfirmDlg(s0(en, "حذف التذكير؟", "Delete reminder?"), s0(en, "هيتلغي ومواعيده هتتشال. تقدر تتراجع.", "It and its alarms are removed. You can undo."), en, s0(en, "حذف", "Delete"), { delR = null }) { commit(rems.filter { it.id != r.id }, "حذف تذكير", "Delete reminder") } }
        Spacer(Modifier.height(14.dp))
        T(if (en) "Quick suggestions" else "اقتراحات بضغطة", 15, true, InkDim)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SUGGEST.forEach { (l, mk) -> Box(Modifier.clip(RoundedCornerShape(50)).background(GlassFill).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(50)).clickable { commit(rems + mk(), "إضافة تذكير", "Add reminder"); ask() }.padding(horizontal = 16.dp, vertical = 10.dp)) { T(l, 15, true, Accent) } }
        }
        T(if (en) "Notifications work offline. If battery saver is on, Oppo may delay them: set the app to unrestricted." else "الإشعارات بتشتغل أوفلاين. أوبو ممكن تأخرها لو وفّر البطارية مفعّل: خلّي التطبيق من غير قيود.", 12, color = InkDim, modifier = Modifier.padding(top = 18.dp, bottom = 24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemEdit(en: Boolean, r0: Rem, isNew: Boolean, onCancel: () -> Unit, onDelete: (Rem) -> Unit, onSave: (Rem) -> Unit) {
    val ctx = LocalContext.current
    fun s(a: String, b: String) = if (en) b else a
    var text by remember { mutableStateOf(r0.text) }
    var type by remember { mutableStateOf(r0.type) }
    var times by remember { mutableStateOf(r0.times) }
    var every by remember { mutableStateOf(r0.everyH) }
    var from by remember { mutableStateOf(r0.fromM) }
    var to by remember { mutableStateOf(r0.toM) }
    var days by remember { mutableStateOf(r0.days) }
    var sound by remember { mutableStateOf(r0.sound) }
    var msgs by remember { mutableStateOf(r0.msgs) }
    var newMsg by remember { mutableStateOf("") }
    fun pick(init: Int, f: (Int) -> Unit) = TimePickerDialog(ctx, { _, h, m -> f(h * 60 + m) }, init / 60, init % 60, clock24).show()
    @Composable fun field(v: String, hint: String, set: (String) -> Unit) = BasicTextField(v, set, textStyle = TextStyle(color = Ink, fontSize = 19.sp, fontFamily = Plex, fontWeight = FontWeight.Bold, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner -> Box { if (v.isEmpty()) T(hint, 19, true, InkDim); inner() } })
    @Composable fun label(s: String) = T(s, 15, true, InkDim, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
    @Composable fun pill(l: String, on: Boolean, m: Modifier = Modifier, f: () -> Unit) = Box(m.clip(RoundedCornerShape(50)).background(if (on) Accent else GlassFill).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(50)).clickable(onClick = f).padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) { T(l, 14, true, if (on) OnAccent else InkDim) }
    Column(Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().navigationBarsPadding().padding(horizontal = ScreenPad).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            IconButton(onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Ink) }
            T(if (isNew) s("تذكير جديد","New reminder") else s("تعديل التذكير","Edit reminder"), 28, true)
        }
        if (!r0.journal) { label(s("النص","Text")); GlassCard(Modifier.fillMaxWidth()) { Box(Modifier.padding(16.dp)) { field(text, s("اكتب نص التذكير","Reminder text"), { text = it }) } } }
        label(s("النوع","Type"))
        if (!r0.journal) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pill(s("تشجيع","Encourage"), type == 2, Modifier.weight(1f)) { type = 2; if (msgs.isEmpty()) msgs = ENCOURAGE }
            pill(s("تكرار","Repeat"), type == 1, Modifier.weight(1f)) { type = 1 }
            pill(s("مواعيد ثابتة","Fixed times"), type == 0, Modifier.weight(1f)) { type = 0 }
        } else T(s("تذكير الكتابة: بيرن بس لو لسه ماكتبتش مدخل النهارده.","Writing reminder: only rings if you have not written an entry today."), 13, color = InkDim)
        if (type == 0) {
            label(s("المواعيد","Times"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                times.sorted().forEach { t -> Row(Modifier.clip(RoundedCornerShape(50)).background(Soft).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { T(hmT(t, en), 15, true, Accent); IconButton({ times = times - t }, Modifier.size(32.dp)) { Icon(Icons.Filled.Close, null, tint = InkDim, modifier = Modifier.size(16.dp)) } } }
                pill(s("+ وقت","+ Time"), false) { pick(12 * 60) { m -> if (m !in times) times = times + m } }
            }
        } else {
            label(s("كل قد إيه", "Repeat every"))
            GlassCard(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                pill("−", false) { val i = IVL_STEPS.indexOfLast { it < every }; if (i >= 0) every = IVL_STEPS[i] }
                T(ivlStr(every, en), 20, true, modifier = Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center)
                pill("+", false) { val n = IVL_STEPS.firstOrNull { it > every }; if (n != null) every = n } } }
            label(s("نطاق الوقت","Time window"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pill(s("من ","From ") + hmT(from, en), false) { pick(from) { from = it } }
                pill(s("إلى ","To ") + hmT(to, en), false) { pick(to) { to = it } }
            }
        }
        label(s("الأيام","Days"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DAYORDER.forEachIndexed { i, b ->
                val on = days and (1 shl b) != 0
                Box(Modifier.size(42.dp).clip(CircleShape).background(if (on) Accent else GlassFill).border(BorderStroke(1.dp, GlassStroke), CircleShape).clickable { days = days xor (1 shl b) }, contentAlignment = Alignment.Center) { T(if (en) DAYLBL_EN[i] else DAYLBL[i], 16, true, if (on) OnAccent else InkDim) }
            }
        }
        label(s("الصوت","Sound"))
        GlassCard(Modifier.fillMaxWidth()) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { T(if (sound) s("بصوت","With sound") else s("صامت","Silent"), 18, true, modifier = Modifier.weight(1f)); MintSwitch(sound, { sound = it }) } }
        if (type == 2 || r0.journal) {
            label(if (r0.journal) s("رسائل التذكير","Reminder messages") else s("رسائل التشجيع","Encouragement messages"))
            GlassCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                msgs.forEach { m -> Row(verticalAlignment = Alignment.CenterVertically) { T(m, 15, modifier = Modifier.weight(1f).padding(vertical = 6.dp)); IconButton({ msgs = msgs - m }, Modifier.size(32.dp)) { Icon(Icons.Filled.Close, null, tint = InkDim, modifier = Modifier.size(16.dp)) } } }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Box(Modifier.weight(1f)) { field(newMsg, s("+ أضيف رسالة من عندي","+ Add my own message"), { newMsg = it }) }
                    if (newMsg.isNotBlank()) pill(s("إضافة","Add"), true) { msgs = msgs + newMsg.trim(); newMsg = "" }
                }
            } }
        }
        Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Accent).clickable {
            val t = if (r0.journal) r0.text else text.trim().ifBlank { s("تذكير","Reminder") }
            onSave(Rem(r0.id, t, if (r0.journal) 0 else type, times, every, from, to, if (days == 0) 127 else days, sound, true, msgs, r0.journal))
        }.padding(vertical = 15.dp), contentAlignment = Alignment.Center) { T(s("حفظ التذكير","Save reminder"), 18, true, OnAccent) }
        if (!isNew) TextButton({ onDelete(r0) }, Modifier.align(Alignment.CenterHorizontally)) { T(s("حذف التذكير","Delete reminder"), 15, true, Color(0xFFD05A5A)) }
        Spacer(Modifier.height(28.dp))
    }
}
