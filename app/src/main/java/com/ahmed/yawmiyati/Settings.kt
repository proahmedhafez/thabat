package com.ahmed.yawmiyati

import androidx.compose.foundation.shape.CircleShape
import android.app.Activity
import kotlinx.coroutines.delay
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

fun prefs(c: Context) = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(("yawmiyati:$s").toByteArray()).joinToString("") { "%02x".format(it) }

// ---------- Drive backup (appDataFolder, scope drive.appdata) ----------
const val BACKUP_NAME = "yawmiyati-backup.zip"
const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

fun fmtBytes(b: Long): String = if (b < 1024) "$b B" else if (b < 1024 * 1024) "%.1f KB".format(b / 1024.0) else "%.1f MB".format(b / 1048576.0)

fun makeBackup(ctx: Context): ByteArray {
    try { store.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).close() } catch (e: Throwable) {}
    val bo = ByteArrayOutputStream()
    ZipOutputStream(bo).use { z ->
        z.putNextEntry(ZipEntry("settings.json")); z.write(settingsJson(ctx).toByteArray()); z.closeEntry()
        z.putNextEntry(ZipEntry("db")); ctx.getDatabasePath("yawmiyati.db").inputStream().use { it.copyTo(z) }; z.closeEntry()
        File(ctx.filesDir, "media").listFiles()?.forEach { f -> z.putNextEntry(ZipEntry("media/" + f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
    }
    return bo.toByteArray()
}

fun restoreBackup(ctx: Context, data: ByteArray) {
    store.close()
    val dbf = ctx.getDatabasePath("yawmiyati.db")
    File(dbf.path + "-wal").delete(); File(dbf.path + "-shm").delete(); File(dbf.path + "-journal").delete()
    val md = File(ctx.filesDir, "media"); md.mkdirs()
    ZipInputStream(data.inputStream()).use { z ->
        var e = z.nextEntry
        while (e != null) {
            if (e.name == "settings.json") try { applySettings(ctx, String(z.readBytes())) } catch (x: Throwable) {}
            else if (e.name == "db") dbf.outputStream().use { z.copyTo(it) }
            else if (e.name.startsWith("media/")) File(md, File(e.name).name).outputStream().use { z.copyTo(it) }
            e = z.nextEntry
        }
    }
    prefs(ctx).edit().remove("sync_mt").remove("sync_journal_base").remove("sync_settings_u").putBoolean("sync_first_done", false).commit()
    store = Store(ctx.applicationContext)
    for (m in store.media(null)) store.fixMediaPath(m.id, File(md, File(m.path).name).absolutePath)
}

fun http(url: String, method: String, token: String, body: ByteArray? = null, ctype: String? = null, extra: Map<String, String> = emptyMap()): ByteArray {
    val c = URL(url).openConnection() as HttpURLConnection
    c.requestMethod = method; c.connectTimeout = 30000; c.readTimeout = 120000
    c.setRequestProperty("Authorization", "Bearer $token")
    extra.forEach { (k, v) -> c.setRequestProperty(k, v) }
    if (body != null) { c.doOutput = true; if (ctype != null) c.setRequestProperty("Content-Type", ctype); c.outputStream.use { it.write(body) } }
    val code = c.responseCode
    val stream = if (code in 200..299) c.inputStream else c.errorStream
    val out = stream?.readBytes() ?: ByteArray(0)
    if (code !in 200..299) throw RuntimeException("HTTP $code: " + String(out).take(200))
    return out
}

fun driveFind(token: String): String? {
    val q = java.net.URLEncoder.encode("name='$BACKUP_NAME'", "UTF-8")
    val r = String(http("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&fields=files(id,modifiedTime)", "GET", token))
    return org.json.JSONObject(r).getJSONArray("files").optJSONObject(0)?.getString("id")
}
fun driveUpload(token: String, data: ByteArray) {
    val id = driveFind(token)
    if (id != null) http("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", "POST", token, data, "application/zip", mapOf("X-HTTP-Method-Override" to "PATCH"))
    else {
        val b = "yawmiyatiBoundary"
        val meta = """{"name":"$BACKUP_NAME","parents":["appDataFolder"]}"""
        val bo = ByteArrayOutputStream()
        bo.write("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: application/zip\r\n\r\n".toByteArray())
        bo.write(data); bo.write("\r\n--$b--".toByteArray())
        http("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart", "POST", token, bo.toByteArray(), "multipart/related; boundary=$b")
    }
}
fun driveDownload(token: String): ByteArray? { val id = driveFind(token) ?: return null; return http("https://www.googleapis.com/drive/v3/files/$id?alt=media", "GET", token) }

// ---------- Reminder ----------
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        scheduleReminder(c)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("remind", "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 12, Intent(c, MainActivity::class.java).setAction("open_entries").putExtra("dest", "entries").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = android.app.Notification.Builder(c, "remind").setSmallIcon(android.R.drawable.ic_menu_edit).setContentTitle("يومياتي").setContentText("وقت الكتابة في يومياتك").setContentIntent(open).setAutoCancel(true).build()
        nm.notify(1, n)
    }
}
fun scheduleReminder(c: Context) {
    val p = prefs(c)
    val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pi = PendingIntent.getBroadcast(c, 1, Intent(c, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    am.cancel(pi)
    if (!p.getBoolean("remind_on", false)) return
    val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, p.getInt("remind_h", 21)); set(java.util.Calendar.MINUTE, p.getInt("remind_m", 0)); set(java.util.Calendar.SECOND, 0) }
    if (cal.timeInMillis <= System.currentTimeMillis() + 1000) cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    setAlarm(c, am, cal.timeInMillis, pi)
}

@Composable
fun SecHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String) {
    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 2.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Soft), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Accent, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(10.dp))
        Column { T(title, 16, true, Accent); T(sub, 12, color = InkDim) }
    }
}

@Composable
fun SRow(content: @Composable ColumnScope.() -> Unit) {
    GlassCard(Modifier.fillMaxWidth().padding(vertical = RowGap)) { Column(Modifier.padding(ScreenPad), content = content) }
}

@Composable
fun SettingsScreen(en: Boolean, toggleLang: () -> Unit, onDataChanged: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = remember { prefs(ctx) }
    val view0 = androidx.compose.ui.platform.LocalView.current
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pinOn by remember { mutableStateOf(p.getString("pin", null) != null) }
    var bioOn by remember { mutableStateOf(p.getBoolean("bio", false)) }
    var pinDlg by remember { mutableStateOf(false) }
    var remOn by remember { mutableStateOf(p.getBoolean("remind_on", false)) }
    var remH by remember { mutableStateOf(p.getInt("remind_h", 21)) }
    var remM by remember { mutableStateOf(p.getInt("remind_m", 0)) }
    var pending by remember { mutableStateOf<String?>(null) } // "backup" | "restore"
    var confirmRestore by remember { mutableStateOf<ByteArray?>(null) }
    fun s(ar: String, e: String) = if (en) e else ar

    fun run(action: String, token: String) {
        busy = true; status = s("جاري التنفيذ...", "Working...")
        scope.launch {
            try {
                if (action == "backup") {
                    val r = withContext(Dispatchers.IO) { val eng = MergeEngine(ctx.applicationContext, store, DriveRemote(token, prefs(ctx.applicationContext)), en); val rr = eng.run(); SyncInfo.lastPushed = eng.pushedBytes; SyncInfo.lastPulled = eng.pulledBytes; SyncInfo.lastResult = rr; rr }
                    if (r == "ok" || r == "idle" || r == "empty") {
                        status = s("تمت المزامنة مع Google Drive", "Synced with Google Drive") + " (↑" + fmtBytes(SyncInfo.lastPushed) + " ↓" + fmtBytes(SyncInfo.lastPulled) + ")"
                        p.edit().putLong("last_backup", System.currentTimeMillis()).putLong("last_sync", System.currentTimeMillis()).apply(); SyncState.last = System.currentTimeMillis(); SyncState.st = "ok"; Sync.clearDirty(); dataRev++
                        SyncInfo.lastError = ""
                    } else if (r == "busy") {
                        // the other device holds the lease: nothing was written and nothing failed
                        status = s("جهاز تاني بيتزامن دلوقتي، هيحاول تاني", "Another device is syncing right now, will retry")
                        SyncInfo.lastError = ""; SyncState.st = "busy"
                    } else { status = s("المزامنة لم تكتمل: ", "Sync did not finish: ") + r; SyncInfo.lastError = r }
                } else {
                    val d = withContext(Dispatchers.IO) { driveDownload(token) }
                    if (d == null) status = s("مفيش نسخة احتياطية على الحساب ده", "No backup found on this account") else { confirmRestore = d; status = "" }
                }
            } catch (e: Throwable) { status = s("فشل: ", "Failed: ") + (e.message ?: ""); SyncInfo.lastError = e.message ?: e.javaClass.simpleName }
            busy = false
        }
    }
    fun driveErr(e: Throwable): String {
        val m = e.message ?: e.javaClass.simpleName
        val hint = if (m.contains("10:") || m.contains("12500") || m.contains("12501") || m.contains("access_denied", true) || m.contains("403"))
            s("الحساب غالبا مش مضاف كمستخدم تجريبي، أو إعداد OAuth ناقص. ", "The account is probably not an approved OAuth test user, or OAuth setup is incomplete. ") else ""
        return s("فشل الاتصال بـ Google Drive. ", "Google Drive connection failed. ") + hint + "[" + m + "]"
    }
    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            try {
                val res = Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(r.data)
                val t = res.accessToken
                val a = pending
                if (t != null && a != null) run(a, t) else status = s("لم يتم الحصول على صلاحية", "No access granted")
            } catch (e: Throwable) { status = driveErr(e) }
        } else status = s("جوجل رفضت أو ألغيت تسجيل الدخول. لو الحساب مش مضاف كمستخدم تجريبي في Google Cloud (OAuth test users) هيترفض. جرّب تاني بعد إضافته.", "Google refused or you cancelled sign-in. If this account is not added as an OAuth test user in Google Cloud, it is refused. Add it and try again.")
    }
    fun drive(action: String) {
        pending = action
        status = s("جاري الاتصال بـ Google...", "Connecting to Google...")
        val req = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE))).build()
        Identity.getAuthorizationClient(ctx).authorize(req)
            .addOnSuccessListener { res ->
                if (res.hasResolution()) authLauncher.launch(IntentSenderRequest.Builder(res.pendingIntent!!.intentSender).build())
                else { val t = res.accessToken; if (t != null) run(action, t) }
            }
            .addOnFailureListener { e -> status = driveErr(e) }
    }

    var report by remember { mutableStateOf<String?>(null) }
    fun doImport(uri: Uri, kind: String) {
        busy = true; status = s("جاري الاستيراد... (على الموبايل بس)", "Importing... (on this phone only)")
        scope.launch {
            val rep = Report()
            try {
                withContext(Dispatchers.IO) {
                    var name = "file"
                    ctx.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) ?: name } }
                    ctx.contentResolver.openInputStream(uri)!!.use { inp -> if (kind == "dayone") Transfer.importDayOne(ctx, inp, name, rep) else Transfer.importNotion(ctx, inp, name, rep) }
                }
                report = rep.text(en); status = ""; onDataChanged()
            } catch (e: Throwable) { status = s("فشل الاستيراد: ", "Import failed: ") + (e.message ?: e.javaClass.simpleName) }
            busy = false
        }
    }
    val dayOnePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) doImport(u, "dayone") }
    val notionPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) doImport(u, "notion") }
    val exportZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u ->
        if (u != null) { busy = true; scope.launch { try { val n = withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u)!!.use { Transfer.exportZip(ctx, it, null) } }; status = s("تم تصدير $n مدخل", "Exported $n entries") } catch (e: Throwable) { status = s("فشل التصدير: ", "Export failed: ") + (e.message ?: "") }; busy = false } }
    }
    val exportTxt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u ->
        if (u != null) scope.launch { try { val n = withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u)!!.use { Transfer.exportText(it, store.entries(null, false), store.journals()) { id -> store.tags(id) } } }; status = s("تم تصدير $n مدخل", "Exported $n entries") } catch (e: Throwable) { status = s("فشل التصدير: ", "Export failed: ") + (e.message ?: "") } }
    }
    val exportCsvL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u ->
        if (u != null) scope.launch { try { val n = withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u)!!.use { Transfer.exportCsv(it, store.entries(null, false), store.journals()) { id -> store.tags(id) } } }; status = s("تم تصدير $n مدخل", "Exported $n entries") } catch (e: Throwable) { status = s("فشل التصدير: ", "Export failed: ") + (e.message ?: "") } }
    }
    BackHandlerCompat(onClose)
    val bg = BgBrush
    Column(Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = ScreenPad).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Ink) }
            T(s("الإعدادات", "Settings"), 22, true)
        }
        SecHeader(Icons.Filled.Language, s("عام", "General"), s("اللغة والمظهر والساعة", "Language, appearance and clock"))
        SRow {
            T(s("اللغة", "Language"), 17, true)
            Spacer(Modifier.height(6.dp))
            OutlinedButton({ toggleLang() }, modifier = Modifier.fillMaxWidth()) { T(if (en) "English (tap for Arabic / العربية)" else "العربية (اضغط للإنجليزي / English)", 15, color = Ink) }
        }
        SRow {
            T(s("المظهر", "Appearance"), 17, true)
            Spacer(Modifier.height(6.dp))
            ThemeLangButtons(en, toggleLang)
        }
        SRow {
            var c24 by remember { mutableStateOf(clock24) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(s("عرض الساعة ٢٤ ساعة", "24-hour clock"), 17, true); T(s("مقفول = نظام ١٢ ساعة (ص / م)", "Off = 12-hour (AM / PM)"), 13, color = InkDim) }
                MintSwitch(c24, { c24 = it; clock24 = it; p.edit().putBoolean("clock24", it).apply() })
            }
        }
        SecHeader(Icons.Filled.Notifications, s("الإشعارات والتذكيرات", "Notifications & reminders"), s("الأذونات والتذكير اليومي وإنجازات ثبات", "Permissions, daily reminder and Thabat milestones"))
        SRow {
            T(s("الإشعارات والتذكيرات", "Notifications & reminders"), 17, true)
            var nr by remember { mutableStateOf(0) }
            val lo = androidx.compose.ui.platform.LocalLifecycleOwner.current
            DisposableEffect(lo) { val ob = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { nr++; scheduleEverything(ctx.applicationContext) } }; lo.lifecycle.addObserver(ob); onDispose { lo.lifecycle.removeObserver(ob) } }
            val okN = remember(nr) { notifGranted(ctx) }; val okE = remember(nr) { canExact(ctx) }; val okB = remember(nr) { ignoringBattery(ctx) }
            @Composable fun line(ok: Boolean, label: String, btn: String, act: () -> Unit) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if (ok) Accent else Color(0xFFE0A030), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    T(label, 14, modifier = Modifier.weight(1f))
                    if (!ok) TextButton({ act() }) { T(btn, 14, true, Accent) }
                }
            }
            line(okN, s("الإشعارات مسموحة", "Notifications allowed"), s("سماح", "Allow")) {
                if (android.os.Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED && (ctx as? android.app.Activity)?.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS) != false) (ctx as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 77) else openAppNotifSettings(ctx)
            }
            line(okE, s("تنبيهات بالميعاد بالظبط", "Exact alarms allowed"), s("سماح", "Allow")) { openExactSettings(ctx) }
            line(okB, s("استثناء من توفير البطارية", "Excluded from battery optimization"), s("استثناء", "Exempt")) { openBatterySettings(ctx) }
            TextButton({ val nm = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager; ensureChannels(ctx); val n = android.app.Notification.Builder(ctx, "remind").setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(s("ثبات", "Thabat")).setContentText(s("الإشعارات شغالة ✓", "Notifications work ✓")).build(); nm.notify(99, n) }) { T(s("جرّب إشعار دلوقتي", "Send a test notification"), 14, true, Accent) }
            T(s("لو الإشعارات لسه مش بتوصل على أوبو: إعدادات الموبايل > البطارية > ثبات > السماح بالتشغيل في الخلفية، وفعّل التشغيل التلقائي.", "If alerts still don't arrive on Oppo: phone Settings > Battery > Thabat > allow background activity, and enable auto-start."), 12, color = InkDim)
        }
        SRow {
            T(s("تذكير يومي", "Daily reminder"), 17, true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(s("تفعيل", "Enabled"), 15, modifier = Modifier.weight(1f))
                MintSwitch(remOn, { on -> remOn = on; p.edit().putBoolean("remind_on", on).apply(); scheduleReminder(ctx) })
            }
            val tm = "%02d:%02d".format(remH, remM)
            TextButton({ TimePickerDialog(ctx, { _, h, m -> remH = h; remM = m; p.edit().putInt("remind_h", h).putInt("remind_m", m).apply(); scheduleReminder(ctx) }, remH, remM, true).show() }) { T(s("الوقت: ", "Time: ") + (if (en) tm else arabicDigits(tm)), 15, true, Accent) }
        }
        SRow {
            var tn by remember { mutableStateOf(p.getBoolean("thabat_notif", true)) }
            var tnm by remember { mutableStateOf(p.getBoolean("thabat_names", false)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(s("إشعارات إنجازات ثبات", "Thabat milestone notifications"), 17, true); T(s("إشعار عند كل إنجاز (يوم، أسبوع، شهر...)", "A notification at each milestone"), 13, color = InkDim) }
                MintSwitch(tn, { tn = it; p.edit().putBoolean("thabat_notif", it).apply(); scheduleMilestones(ctx) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Column(Modifier.weight(1f)) { T(s("إظهار اسم العادة في الإشعار", "Show habit name in notification"), 15, true); T(s("مقفول افتراضيا للخصوصية", "Off by default for privacy"), 12, color = InkDim) }
                MintSwitch(tnm, { tnm = it; p.edit().putBoolean("thabat_names", it).apply() })
            }
        }
        SecHeader(Icons.Filled.Lock, s("الأمان", "Security"), s("قفل التطبيق بـ PIN أو البصمة", "Lock the app with a PIN or biometrics"))
        SRow {
            T(s("قفل التطبيق", "App lock"), 17, true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(s("رمز PIN", "Passcode"), 15, modifier = Modifier.weight(1f))
                MintSwitch(pinOn, { on -> if (on) pinDlg = true else { p.edit().remove("pin").putBoolean("bio", false).apply(); pinOn = false; bioOn = false } })
            }
            if (pinOn) Row(verticalAlignment = Alignment.CenterVertically) {
                T(s("البصمة", "Biometrics"), 15, modifier = Modifier.weight(1f))
                MintSwitch(bioOn, { on -> bioOn = on; p.edit().putBoolean("bio", on).apply() })
            }
        }
        SecHeader(Icons.Filled.Cloud, s("النسخ الاحتياطي والمزامنة", "Backup & sync"), s("Google Drive (اختياري)", "Google Drive (optional)"))
        SRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SyncIcon(30)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { T(s("المزامنة", "Sync"), 17, true); T(syncText(en), 13, color = InkDim) }
            }
            var asOn by remember { mutableStateOf(autoSyncOn(ctx)) }
            var wf by remember { mutableStateOf(p.getBoolean("sync_wifi_only", true)) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Column(Modifier.weight(1f)) { T(s("مزامنة تلقائية على Drive", "Auto-sync to Drive"), 15, true); T(s("بتدمج التغييرات بس (كل مدخل لوحده، والصورة مرة واحدة) بعد دقيقة من آخر تعديل أو كل ١٠ دقايق", "Syncs only what changed (each entry on its own, each photo once), a minute after your last edit or every 10 minutes"), 12, color = InkDim) }
                MintSwitch(asOn, { asOn = it; p.edit().putBoolean("auto_sync", it).apply() })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Column(Modifier.weight(1f)) { T(s("على الواي فاي بس", "Wi-Fi only"), 15, true) }
                MintSwitch(wf, { wf = it; p.edit().putBoolean("sync_wifi_only", it).apply() })
            }
            T(s("بتتزامن: المدخلات والصور والإعدادات (الثيم واللغة وترتيب الأقسام والسحب وفكرني وعادات ثبات). مش بتتزامن: رمز PIN والبصمة. لو اتعدل نفس المدخل على جهازين بيتحفظ الاتنين (نسخة [تعارض]). الاسترجاع الكامل من الزرار تحت.", "Synced: entries, media, settings (theme, language, tab order, swipes, reminders, Thabat habits). Not synced: PIN and biometrics. If the same entry is edited on two devices, both are kept (a [conflict] copy). Full restore is the button below."), 12, color = InkDim, modifier = Modifier.padding(top = 8.dp))
            if (SyncInfo.lastError.isNotEmpty()) T(s("آخر خطأ: ", "Last error: ") + SyncInfo.lastError, 12, color = androidx.compose.ui.graphics.Color(0xFFD9534F), modifier = Modifier.padding(top = 6.dp))
            if (SyncInfo.diag.isNotEmpty()) T(SyncInfo.diag, 12, color = InkDim, modifier = Modifier.padding(top = 4.dp))
            if (SyncInfo.lastResult.isNotEmpty() && SyncInfo.lastResult != "busy") T(s("آخر مزامنة: رفع ", "Last sync: up ") + fmtBytes(SyncInfo.lastPushed) + s(" ونزول ", " / down ") + fmtBytes(SyncInfo.lastPulled), 12, color = InkDim, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(8.dp))
            Button({ drive("backup") }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent), modifier = Modifier.fillMaxWidth()) { T(s("زامن الآن", "Sync now"), 15, true, OnAccent) }
        }
        SRow {
            T("Google Drive", 17, true)
            T(s("نسخ احتياطي واسترجاع لمدخلاتك وصورك. بيتخزن في فولدر مخفي خاص بالتطبيق على حسابك.", "Back up and restore your entries and media. Stored in a hidden app-only folder in your Drive."), 13, color = InkDim, modifier = Modifier.padding(top = 4.dp))
            val last = p.getLong("last_backup", 0L)
            if (last > 0) T(s("آخر نسخة: ", "Last backup: ") + dateStr(toDate(last), en) + " " + timeStr(last, en), 12, color = InkDim, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(10.dp))
            Button({ drive("backup") }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent), modifier = Modifier.fillMaxWidth()) { T(s("ربط Google Drive ونسخ احتياطي الآن", "Connect Google Drive and back up now"), 15, true, OnAccent) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ drive("restore") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { T(s("استرجاع من Google Drive", "Restore from Google Drive"), 15, color = Ink) }
            if (status.isNotEmpty()) T(status, 13, color = Accent, modifier = Modifier.padding(top = 8.dp))
        }
        SecHeader(Icons.Filled.TouchApp, s("الشريط السفلي والإيماءات", "Bottom bar & gestures"), s("الأقسام والسحب واللمس", "Tabs, swipes and haptics"))
        SRow {
            T(s("الشريط السفلي", "Bottom bar"), 17, true)
            T(s("اختار من ٣ لـ٧ أقسام ورتّبها. اللي مش في الشريط بيفضل في \"المزيد\"، وهو دايما آخر خانة.", "Pick 3 to 7 items and order them. Anything not in the bar stays in \"More\", which is always the last slot."), 13, color = InkDim, modifier = Modifier.padding(top = 4.dp))
            var order by remember(tabRev) { mutableStateOf(loadTabs(ctx)) }
            val rest = ALL_TABS.filter { it !in order }
            order.forEachIndexed { i, id ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(Soft, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(tabIcon(id), null, tint = Accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    T(tabName(id, en), 16, true, modifier = Modifier.weight(1f))
                    IconButton({ if (i > 0) { val l = order.toMutableList(); l.add(i - 1, l.removeAt(i)); saveTabs(ctx, l); order = l } }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, null, tint = if (i > 0) Ink else InkDim) }
                    IconButton({ if (i < order.size - 1) { val l = order.toMutableList(); l.add(i + 1, l.removeAt(i)); saveTabs(ctx, l); order = l } }, enabled = i < order.size - 1) { Icon(Icons.Filled.KeyboardArrowDown, null, tint = if (i < order.size - 1) Ink else InkDim) }
                    MintSwitch(true, { if (order.size > 3) { val l = order - id; saveTabs(ctx, l); order = l } })
                }
            }
            rest.forEach { id ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(GlassFill, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(tabIcon(id), null, tint = InkDim, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    T(tabName(id, en) + "  (" + s("في المزيد", "in More") + ")", 15, color = InkDim, modifier = Modifier.weight(1f))
                    MintSwitch(false, { if (order.size < 7) { val l = order + id; saveTabs(ctx, l); order = l } })
                }
            }
            T(s("في الشريط: ", "In bar: ") + order.size + s(" (الحد الأدنى ٣ والأقصى ٧)", " (min 3, max 7)"), 12, color = InkDim, modifier = Modifier.padding(top = 8.dp))
        }
        SRow {
            var swOn by remember { mutableStateOf(p.getBoolean("swipe_on", true)) }
            var sr by remember { mutableStateOf(p.getString("swipe_r", "archive")!!) }
            var sl by remember { mutableStateOf(p.getString("swipe_l", "trash")!!) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(s("سحب المدخلات", "Entry swipes"), 17, true); T(s("اسحب المدخل يمين أو يسار", "Swipe an entry right or left"), 13, color = InkDim) }
                MintSwitch(swOn, { swOn = it; p.edit().putBoolean("swipe_on", it).apply() })
            }
            if (swOn) {
                val opts = listOf("archive" to s("أرشفة", "Archive"), "trash" to s("حذف", "Trash"), "favorite" to s("مفضلة", "Favorite"), "none" to s("بدون", "None"))
                @Composable fun pick(title: String, cur: String, set: (String) -> Unit) {
                    T(title, 14, true, InkDim, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        opts.forEach { (k, l) -> Box(Modifier.clip(RoundedCornerShape(50)).background(if (cur == k) Accent else Soft).clickable { set(k) }.padding(horizontal = 14.dp, vertical = 8.dp)) { T(l, 14, true, if (cur == k) OnAccent else InkDim) } }
                    }
                }
                pick(s("السحب لليمين", "Swipe right"), sr) { sr = it; p.edit().putString("swipe_r", it).apply() }
                pick(s("السحب لليسار", "Swipe left"), sl) { sl = it; p.edit().putString("swipe_l", it).apply() }
            }
        }
        SRow {
            var hl by remember { mutableStateOf(hapticLevel(ctx)) }
            T(s("قوة الاهتزاز", "Haptic strength"), 17, true)
            T(s("نبضة عند التنقل والسحب والإجراءات", "A tick when switching, swiping and acting"), 13, color = InkDim)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1 to s("خفيف", "Light"), 2 to s("متوسط", "Medium"), 3 to s("قوي", "Strong"), 0 to s("مقفول", "Off")).forEach { (k, l) ->
                    Box(Modifier.clip(RoundedCornerShape(50)).background(if (hl == k) Accent else Soft).clickable { hl = k; p.edit().putInt("haptic_lvl", k).apply(); if (k > 0) doHaptic(ctx, view0) }.padding(horizontal = 16.dp, vertical = 8.dp)) { T(l, 14, true, if (hl == k) OnAccent else InkDim) }
                }
            }
        }
        SecHeader(Icons.Filled.Place, s("الخريطة والأماكن", "Map & places"), s("دبابيس واسم المكان", "Pins and place names"))
        SRow {
            var mp by remember { mutableStateOf(pinsOn(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(s("دبابيس الخريطة", "Map pins"), 17, true); T(s("بيحفظ موقع تقريبي (حوالي ١ كم) لكل مدخل على الموبايل بس عشان الخريطة. الخرايط من OpenStreetMap ومجانية وبتتخزن مؤقتا. لو قفلتها مفيش إحداثيات بتتحفظ.", "Saves an approximate location (about 1 km) per entry on this phone only, for the map. Free OpenStreetMap tiles, cached. Off = no coordinates are stored."), 13, color = InkDim) }
                MintSwitch(mp, { mp = it; p.edit().putBoolean("map_pins", it).apply() })
            }
        }
        SRow {
            var po by remember { mutableStateOf(placeOn(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(s("اسم المكان تلقائيا", "Auto place name"), 17, true); T(s("اسم المدينة بس (من غير إحداثيات)، ويتحفظ لما يبقى فيه نت", "City name only (no coordinates), saved when online"), 13, color = InkDim) }
                MintSwitch(po, { po = it; p.edit().putBoolean("place_on", it).apply() })
            }
        }
        SecHeader(Icons.Filled.ImportExport, s("البيانات", "Data"), s("استيراد وتصدير على الموبايل بس", "Import and export, on this phone only"))
        SRow {
            Row(Modifier.fillMaxWidth().clickable { manageOpen = 0; onClose() }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(s("إدارة الدفاتر والوسوم", "Manage journals & tags"), 17, true); T(s("إضافة وتعديل ودمج وأرشفة وحذف", "Add, edit, merge, archive, delete"), 13, color = InkDim) }
                Icon(Icons.Filled.ChevronRight, null, tint = InkDim)
            }
        }
        SRow {
            T(s("استيراد", "Import"), 17, true)
            T(s("بيشتغل على الموبايل بس من ملف تختاره. مفيش أي رفع لأي مكان.", "Runs only on this phone from a file you pick. Nothing is uploaded."), 13, color = InkDim, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ dayOnePick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { T(s("استيراد من Day One (zip JSON)", "Import from Day One (JSON zip)"), 15, color = Ink) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ notionPick.launch(arrayOf("application/zip", "application/x-zip-compressed", "text/markdown", "text/plain", "application/octet-stream", "*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { T(s("استيراد من Notion (zip Markdown)", "Import from Notion (Markdown zip)"), 15, color = Ink) }
        }
        SRow {
            T(s("تصدير", "Export"), 17, true)
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ exportZip.launch("yawmiyati-export-" + java.time.LocalDate.now() + ".zip") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { T(s("تصدير الكل (zip: JSON + صور + Markdown)", "Export all (zip: JSON + media + Markdown)"), 15, color = Ink) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ exportTxt.launch("yawmiyati-" + java.time.LocalDate.now() + ".txt") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { T(s("تصدير نص (TXT)", "Export plain text (TXT)"), 15, color = Ink) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ exportCsvL.launch("yawmiyati-" + java.time.LocalDate.now() + ".csv") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { T(s("تصدير CSV (Excel)", "Export CSV (spreadsheet)"), 15, color = Ink) }
            Spacer(Modifier.height(8.dp))
            T(s("مشاركة دفتر كـ PDF:", "Share a journal as PDF:"), 13, color = InkDim)
            store.journals().forEach { jj -> TextButton({ scope.launch { try { withContext(Dispatchers.IO) { } ; Transfer.sharePdf(ctx, jj.name, store.entries(jj.id, false), en, jj.name) } catch (e: Throwable) { status = s("فشل: ", "Failed: ") + (e.message ?: "") } } }) { T(jj.name + "  PDF", 15, true, Accent) } }
            T(s("ولمدخل واحد: افتحه واضغط أيقونة المشاركة.", "For a single entry: open it and tap the share icon."), 12, color = InkDim)
        }
        SecHeader(Icons.Filled.Info, s("حول التطبيق", "About"), s("ثبات", "Thabat"))
        SRow {
            T(s("ثبات", "Thabat"), 17, true)
            T(s("الإصدار ", "Version ") + "1.7.10", 13, color = InkDim)
            T(s("كل البيانات على موبايلك. مفيش حسابات ولا رفع غير اللي تختاره.", "All data stays on your phone. No accounts, and nothing is uploaded unless you choose to."), 12, color = InkDim, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(24.dp))
    }
    if (pinDlg) {
        var a by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pinDlg = false }, containerColor = Panel,
            title = { T(s("اختار رمز PIN (4 أرقام أو أكتر)", "Choose a PIN (4+ digits)"), 17, true) },
            text = { BasicTextField(a, { a = it.filter { c -> c.isDigit() }.take(12) }, textStyle = TextStyle(color = Ink, fontSize = 22.sp, fontFamily = Plex, textDirection = TextDirection.Ltr), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp)) },
            confirmButton = { TextButton({ if (a.length >= 4) { p.edit().putString("pin", sha(a)).apply(); pinOn = true; pinDlg = false } }) { T(s("حفظ", "Save"), 15, true, Accent) } },
            dismissButton = { TextButton({ pinDlg = false }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
    }
    val rp = report
    if (rp != null) AlertDialog(onDismissRequest = { report = null }, containerColor = Panel,
        title = { T(s("تقرير الاستيراد", "Import report"), 17, true) }, text = { T(rp, 14) },
        confirmButton = { TextButton({ report = null }) { T(s("تمام", "OK"), 15, true, Accent) } })
    val cr = confirmRestore
    if (cr != null) AlertDialog(onDismissRequest = { confirmRestore = null }, containerColor = Panel,
        title = { T(s("استرجاع النسخة؟", "Restore backup?"), 17, true) },
        text = { T(s("ده هيستبدل كل المدخلات الحالية بالنسخة اللي على Drive.", "This replaces all current entries with the Drive backup."), 14) },
        confirmButton = { TextButton({ confirmRestore = null; scope.launch { try { withContext(Dispatchers.IO) { restoreBackup(ctx, cr) }; status = s("تم الاسترجاع (والإعدادات كمان). اقفل التطبيق وافتحه تاني عشان كل حاجة تتطبق", "Restored (settings too). Close and reopen the app to apply everything"); onDataChanged() } catch (e: Throwable) { status = s("فشل الاسترجاع: ", "Restore failed: ") + (e.message ?: "") } } }) { T(s("استرجاع", "Restore"), 15, true, Accent) } },
        dismissButton = { TextButton({ confirmRestore = null }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
}

@Composable
fun BackHandlerCompat(onBack: () -> Unit) { androidx.activity.compose.BackHandler(onBack = onBack) }

@Composable
fun LockScreen(en: Boolean, onUnlock: () -> Unit) {
    val ctx = LocalContext.current
    val p = remember { prefs(ctx) }
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    fun bio() {
        val a = ctx as? androidx.fragment.app.FragmentActivity ?: return
        try {
            val info = androidx.biometric.BiometricPrompt.PromptInfo.Builder().setTitle("يومياتي").setNegativeButtonText(if (en) "Use PIN" else "استخدم الرمز").build()
            androidx.biometric.BiometricPrompt(a, androidx.core.content.ContextCompat.getMainExecutor(ctx), object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: androidx.biometric.BiometricPrompt.AuthenticationResult) { onUnlock() }
            }).authenticate(info)
        } catch (e: Throwable) {}
    }
    LaunchedEffect(Unit) { if (p.getBoolean("bio", false)) bio() }
    val bg = BgBrush
    Column(Modifier.fillMaxSize().background(bg).statusBarsPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        T("يومياتي", 28, true)
        Spacer(Modifier.height(16.dp))
        T(if (en) "Enter your PIN" else "ادخل رمز PIN", 15, color = InkDim)
        Spacer(Modifier.height(12.dp))
        BasicTextField(pin, { v -> pin = v.filter { it.isDigit() }.take(12); err = false; if (pin.length >= 4 && sha(pin) == p.getString("pin", "")) onUnlock() },
            textStyle = TextStyle(color = Ink, fontSize = 26.sp, fontFamily = Plex, textAlign = TextAlign.Center, textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth(0.6f).background(GlassFill, RoundedCornerShape(14.dp)).padding(14.dp))
        Spacer(Modifier.height(12.dp))
        if (p.getBoolean("bio", false)) TextButton({ bio() }) { T(if (en) "Use biometrics" else "استخدم البصمة", 15, true, Accent) }
    }
}

fun shouldShowWelcome(ctx: Context): Boolean {
    val p = prefs(ctx)
    if (p.getBoolean("welcome_done", false)) return false
    val fresh = try { store.entries(null, false).isEmpty() && store.entries(null, true).isEmpty() && p.getString("habits", null) == null && !p.contains("last_backup") } catch (e: Throwable) { false }
    if (!fresh) p.edit().putBoolean("welcome_done", true).apply()   // an existing install with data never sees it
    return fresh
}

/** First launch on a fresh install: offer to restore from Google Drive, or start empty. */
@Composable
fun WelcomeScreen(en: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var restored by remember { mutableStateOf(false) }
    fun s(ar: String, e: String) = if (en) e else ar
    fun finish() { prefs(ctx).edit().putBoolean("welcome_done", true).apply() }
    fun restart() {
        finish()
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (i != null) { ctx.startActivity(i); Runtime.getRuntime().exit(0) } else onDone()
    }
    fun run(token: String) {
        busy = true; status = s("جاري البحث عن نسخة على Drive...", "Looking for a backup on Drive...")
        scope.launch {
            try {
                val d = withContext(Dispatchers.IO) { driveDownload(token) }
                if (d == null) status = s("مفيش نسخة احتياطية على الحساب ده. تقدر تجرب حساب تاني أو تبدأ فاضي.", "No backup found on this account. Try another account or start empty.")
                else { withContext(Dispatchers.IO) { restoreBackup(ctx, d) }; restored = true; status = s("تم استرجاع بياناتك. هنعيد فتح التطبيق دلوقتي.", "Your data is restored. Reopening the app now."); delay(1500); restart() }
            } catch (e: Throwable) { status = s("فشل: ", "Failed: ") + (e.message ?: "") }
            busy = false
        }
    }
    fun err(e: Throwable): String {
        val m = e.message ?: e.javaClass.simpleName
        return s("فشل الاتصال بـ Google Drive. ", "Google Drive connection failed. ") + "[" + m + "]"
    }
    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            try { val t = Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(r.data).accessToken; if (t != null) run(t) else status = s("لم يتم الحصول على صلاحية", "No access granted") } catch (e: Throwable) { status = err(e) }
        } else status = s("تسجيل الدخول اتلغى أو اترفض. لو الحساب مش مضاف كمستخدم تجريبي في Google Cloud هيترفض.", "Sign-in was cancelled or refused. The account must be an approved OAuth test user.")
    }
    fun connect() {
        status = s("جاري الاتصال بـ Google...", "Connecting to Google...")
        val req = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE))).build()
        Identity.getAuthorizationClient(ctx).authorize(req)
            .addOnSuccessListener { res -> if (res.hasResolution()) authLauncher.launch(IntentSenderRequest.Builder(res.pendingIntent!!.intentSender).build()) else { val t = res.accessToken; if (t != null) run(t) else status = s("لم يتم الحصول على صلاحية", "No access granted") } }
            .addOnFailureListener { e -> status = err(e) }
    }
    Column(Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().navigationBarsPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        T(s("أهلا بيك في ثبات", "Welcome to Thabat"), 30, true, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        T(s("لو عندك نسخة احتياطية على Google Drive، سجّل دخول وهنرجّع يومياتك وعاداتك وإعداداتك. لو مفيش، ابدأ فاضي.", "If you have a backup on Google Drive, sign in and we restore your entries, habits and settings. Otherwise start empty."), 15, color = InkDim, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(28.dp))
        Button({ connect() }, enabled = !busy && !restored, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent), modifier = Modifier.fillMaxWidth().height(52.dp)) { T(s("تسجيل الدخول بجوجل واسترجاع", "Sign in with Google and restore"), 16, true, OnAccent) }
        Spacer(Modifier.height(12.dp))
        OutlinedButton({ finish(); onDone() }, enabled = !busy && !restored, modifier = Modifier.fillMaxWidth().height(52.dp)) { T(s("تخطي، ابدأ فاضي", "Skip, start empty"), 16, color = Ink) }
        if (status.isNotBlank()) { Spacer(Modifier.height(18.dp)); T(status, 13, color = InkDim, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
        Spacer(Modifier.height(18.dp))
        T(s("الاسترجاع بيحتاج نت. بياناتك بتتقرا من فولدر التطبيق المخفي على Drive بس.", "Restore needs internet. Only the app's hidden Drive folder is read."), 12, color = InkDim, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
