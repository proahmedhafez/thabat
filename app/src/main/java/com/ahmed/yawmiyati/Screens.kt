package com.ahmed.yawmiyati

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import dev.chrisbanes.haze.hazeChild
import dev.chrisbanes.haze.haze as dev_haze_fn
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

val viewsAr = listOf("المدخلات", "التقويم", "الوسائط", "الخريطة", "إحصائيات")
val viewsEn = listOf("Entries", "Calendar", "Media", "Map", "Stats")
val viewIcons = listOf(Icons.Filled.ViewAgenda, Icons.Filled.CalendarMonth, Icons.Filled.PhotoLibrary, Icons.Filled.Map, Icons.Filled.BarChart, Icons.Filled.DonutLarge, Icons.Filled.MoreHoriz)
val tabNamesAr = mapOf(0 to "المدخلات", 1 to "التقويم", 5 to "ثبات", 4 to "إحصائيات", 6 to "المزيد", 2 to "الوسائط", 3 to "الخريطة")
val tabNamesEn = mapOf(0 to "Entries", 1 to "Calendar", 5 to "Thabat", 4 to "Stats", 6 to "More", 2 to "Media", 3 to "Map")
val DEFAULT_TABS = listOf(0, 1, 5, 4)
val ALL_TABS = listOf(0, 1, 5, 4, 2, 3, -2, -1)   // -2 = Remind me, -1 = Settings
fun tabIcon(id: Int) = when (id) { -2 -> Icons.Filled.NotificationsActive; -1 -> Icons.Filled.Settings; else -> viewIcons[id] }
fun tabName(id: Int, en: Boolean) = when (id) { -2 -> if (en) "Remind me" else "فكرني"; -1 -> if (en) "Settings" else "الإعدادات"; else -> (if (en) tabNamesEn else tabNamesAr)[id]!! }
var tabRev by mutableIntStateOf(0)
fun loadTabs(ctx: android.content.Context): List<Int> {
    val raw = prefs(ctx).getString("tab_order", null) ?: return DEFAULT_TABS
    val l = raw.split(",").mapNotNull { it.toIntOrNull() }.filter { it in ALL_TABS }.distinct()
    return if (l.size in 3..7) l else DEFAULT_TABS
}
fun saveTabs(ctx: android.content.Context, l: List<Int>) { prefs(ctx).edit().putString("tab_order", l.joinToString(",")).apply(); tabRev++ }
fun hapticLevel(ctx: android.content.Context): Int { val p = prefs(ctx); return if (p.contains("haptic_lvl")) p.getInt("haptic_lvl", 1) else if (p.getBoolean("haptic", true)) 1 else 0 }
fun hapticOn(ctx: android.content.Context) = hapticLevel(ctx) > 0
/** Direct vibrator pulse (works even when the system 'touch feedback' toggle is off, as on some ColorOS builds), with the view tick as fallback. */
fun doHaptic(ctx: android.content.Context, v: android.view.View) {
    try {
        val vib = if (android.os.Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator else @Suppress("DEPRECATION") (ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as android.os.Vibrator)
        if (vib.hasVibrator()) { val lv = hapticLevel(ctx); vib.vibrate(android.os.VibrationEffect.createOneShot(when (lv) { 3 -> 38L; 2 -> 24L; else -> 12L }, when (lv) { 3 -> 255; 2 -> 140; else -> 55 })); return }
    } catch (e: Throwable) {}
    @Suppress("DEPRECATION") v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
}
var concealRev by mutableIntStateOf(0)
var privacyBlur by mutableStateOf(false)
val blurOk = android.os.Build.VERSION.SDK_INT >= 31
fun Modifier.pblur(on: Boolean): Modifier = if (on && blurOk) this.blur(14.dp) else this
var dataRev by mutableIntStateOf(0)
fun isConcealed(ctx: android.content.Context, jid: Long) = prefs(ctx).getStringSet("conceal", emptySet())!!.contains(jid.toString())
val promptsAr = listOf("إيه أكتر حاجة حسيت بالامتنان ليها النهاردة؟","إيه اللحظة اللي خلتك تبتسم النهاردة؟","لو تقدر تغير حاجة واحدة في يومك، هتبقى إيه؟","مين شخص أثّر فيك الفترة دي ولية؟","إيه اللي اتعلمته جديد الأسبوع ده؟","وصف مكان بتحس فيه بالراحة.","إيه هدفك الصغير بكرة؟","إيه حاجة كنت خايف منها واتغلبت عليها؟","اكتب عن أحسن وجبة أكلتها الفترة دي.","إيه اللي محتاج تسيبه ورا ضهرك؟","إيه الحاجة البسيطة اللي بتفرحك؟","اكتب رسالة لنفسك بعد سنة.","إيه أكتر قرار فخور بيه؟","إيه صوت أو ريحة بترجعك لذكرى حلوة؟","إيه اللي كنت عايز تقوله النهاردة ومقلتوش؟","إيه عادة عايز تبدأها؟","اكتب عن آخر مرة ضحكت من قلبك.","إيه الحاجة اللي مستني حصولها؟","مين تحب تشكره وليه؟","إيه كان أصعب جزء في يومك؟")
val promptsEn = listOf("What are you most grateful for today?","What moment made you smile today?","If you could change one thing about today, what would it be?","Who has influenced you lately, and why?","What did you learn this week?","Describe a place where you feel at ease.","What is your small goal for tomorrow?","What did you fear and overcome?","Write about the best meal you had recently.","What do you need to leave behind?","What simple thing makes you happy?","Write a letter to yourself one year from now.","Which decision are you proudest of?","What sound or smell takes you to a good memory?","What did you want to say today but didn't?","What habit do you want to start?","Write about the last time you really laughed.","What are you looking forward to?","Who would you like to thank, and why?","What was the hardest part of your day?")
fun todayPrompt(en: Boolean): String { val d = LocalDate.now().dayOfYear; return if (en) promptsEn[d % promptsEn.size] else promptsAr[d % promptsAr.size] }
val palette = listOf(0xFFB36BFFL, 0xFF4C8DFFL, 0xFFF2B33DL, 0xFF2FD0B5L, 0xFFFF6B8BL, 0xFF7ED957L)

fun toDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
var clock24 by mutableStateOf(false)
fun timeStr(ms: Long, en: Boolean): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()
    if (clock24) { val q = "%02d:%02d".format(t.hour, t.minute); return if (en) q else arabicDigits(q) }
    val h = if (t.hour % 12 == 0) 12 else t.hour % 12
    val m = "%02d".format(t.minute)
    val s = "$h:$m " + (if (t.hour < 12) (if (en) "AM" else "ص") else (if (en) "PM" else "م"))
    return if (en) s else arabicDigits(s)
}
fun dateStr(d: LocalDate, en: Boolean) = if (en) d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", java.util.Locale.ENGLISH)) else arabicDate(d)
fun noonMillis(d: LocalDate): Long {
    val now = java.time.LocalTime.now()
    return d.atTime(now).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(en: Boolean, toggleLang: () -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val gRev = dataRev
    val ctx0 = androidx.compose.ui.platform.LocalContext.current
    remember { privacyBlur = prefs(ctx0).getBoolean("privacy_blur", false); 0 }
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf(0) }
    var current by remember { mutableStateOf(-1L) } // -1 = all entries, -2 = trash
    var editing by remember { mutableStateOf<Long?>(null) }
    var rev by remember { mutableStateOf(0) }
    var newJournal by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var favOnly by remember { mutableStateOf(false) }
    var mediaOnly by remember { mutableStateOf(false) }
    var yearOnly by remember { mutableStateOf(false) }
    var jDialog by remember { mutableStateOf<J?>(null) }
    var promptDlg by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showRemind by remember { mutableStateOf(false) }
    var tagMenu by remember { mutableStateOf<String?>(null) }
    var tagDel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(navTarget) {
        when (navTarget) {
            "thabat" -> { editing = null; showSettings = false; showRemind = false; showMore = false; view = 5 }
            "remind" -> { editing = null; showSettings = false; showRemind = true }
            "entries" -> { showSettings = false; showRemind = false; showMore = false; view = 0 }
            "stats" -> { editing = null; showSettings = false; showRemind = false; showMore = false; view = 4 }
            "new" -> { showSettings = false; showRemind = false; showMore = false; val jid = if (current >= 0) current else defJid(ctx0, store.journals()); editing = store.insertEntry(jid, noonMillis(LocalDate.now())) }
        }
        if (navTarget.isNotEmpty()) navTarget = ""
    }
    var lastEditing by remember { mutableStateOf(0L) }
    if (editing != null) lastEditing = editing!!
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    val allTags = remember(rev) { store.tags(null) }
    var mediaViewer by remember { mutableStateOf<M?>(null) }
    var calDate by remember { mutableStateOf(LocalDate.now()) }
    val lifeOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifeOwner) {
        val ob = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && editing == null && calDate.isBefore(LocalDate.now()) && view != 1) calDate = LocalDate.now() }
        lifeOwner.lifecycle.addObserver(ob); onDispose { lifeOwner.lifecycle.removeObserver(ob) }
    }
    LaunchedEffect(gRev) { if (gRev > 0) rev++ }
    LaunchedEffect(Unit) { retryPlaces(ctx0, en); scheduleMilestones(ctx0) }
    LaunchedEffect(rev, gRev) { updateWidgets(ctx0) }
    val journals = remember(rev) { store.journals() }
    val trashCount = remember(rev) { store.entries(null, true).size }
    val bg = BgBrush
    val curJ = journals.firstOrNull { it.id == current }
    BackHandler(enabled = editing != null) { editing = null; rev++ }
    BackHandler(enabled = showMore && editing == null) { showMore = false }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val hapticView = androidx.compose.ui.platform.LocalView.current
    Box(Modifier.fillMaxSize().background(bg)) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = editing == null,
            drawerContent = {
                ModalDrawerSheet(drawerContainerColor = Color.Transparent, drawerShape = RectangleShape, drawerTonalElevation = 0.dp, windowInsets = WindowInsets(0)) {
                  Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { scope.launch { drawer.close() } }.statusBarsPadding().padding(start = ScreenPad, end = ScreenPad, top = ScreenPad, bottom = 106.dp)) {
                    Column(Modifier.fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(barTint().copy(alpha = 0.97f)).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(28.dp)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { }.padding(16.dp).verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T(if (en) "Journals" else "دفاتري", 22, true, modifier = Modifier.weight(1f))
                            IconButton({ newJournal = true }) { Icon(Icons.Filled.Add, null, tint = Ink) }
                        }
                        Spacer(Modifier.height(8.dp))
                        val all = remember(rev) { store.entries(null, false).size }
                        DrawerRow(if (en) "All Entries" else "كل المدخلات", all, Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Magenta, Color.Red)), current == -1L) { current = -1; view = 0; scope.launch { drawer.close() } }
                        val favN = remember(rev) { store.entries(null, false).count { it.fav } }
                        DrawerRow(if (en) "Favorites" else "المفضلة", favN, Brush.linearGradient(listOf(Color(0xFFF2B33D), Color(0xFFF2B33D))), current == -3L) { current = -3; view = 0; scope.launch { drawer.close() } }
                        journals.filter { !jArchived(ctx, it.id) || current == it.id }.forEach { j ->
                            val n = remember(rev) { store.entries(j.id, false).size }
                            DrawerRow(j.name, n, Brush.linearGradient(listOf(Color(j.color), Color(j.color))), current == j.id, onLong = { jDialog = j }) { current = j.id; scope.launch { drawer.close() } }
                        }
                        Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(50)).background(Soft).clickable { manageOpen = 0; scope.launch { drawer.close() } }.padding(horizontal = 14.dp, vertical = 8.dp)) { T(if (en) "Manage journals & tags" else "إدارة الدفاتر والوسوم", 13, true, Accent) }
                        T(if (en) "Tip: long-press a journal for quick settings" else "تلميح: اضغط مطولا على الدفتر لإعداداته السريعة", 11, color = InkDim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                        if (trashCount > 0) DrawerRow(if (en) "Trash" else "المهملات", trashCount, Brush.linearGradient(listOf(Color(0xFFFF6B6B), Color(0xFFFF6B6B))), current == -2L) { current = -2; scope.launch { drawer.close() } }
                        val archN = remember(rev) { store.entries(null, false).count { it.archived } }
                        DrawerRow(if (en) "Archive" else "الأرشيف", archN, Brush.linearGradient(listOf(Color(0xFF6BA8E0), Color(0xFF6BA8E0))), current == -4L) { current = -4; view = 0; scope.launch { drawer.close() } }
                        if (allTags.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            T(if (en) "Tags" else "الوسوم", 15, true, InkDim, Modifier.padding(horizontal = 8.dp))
                            allTags.forEach { tg -> DrawerRow("#$tg", store.entriesWithTag(tg).size, Brush.linearGradient(listOf(tagColor(ctx, tg), tagColor(ctx, tg))), tagFilter == tg, onLong = { tagMenu = tg }) { tagFilter = if (tagFilter == tg) null else tg; scope.launch { drawer.close() } } }
                        }
                        Spacer(Modifier.height(16.dp))
                        T(if (en) "Statistics and On This Day" else "الإحصائيات وفي مثل هذا اليوم", 16, true, modifier = Modifier.fillMaxWidth().clickable { view = 4; scope.launch { drawer.close() } }.padding(12.dp))
                        T(if (en) "Daily prompt" else "سؤال اليوم", 16, true, modifier = Modifier.fillMaxWidth().clickable { promptDlg = true; scope.launch { drawer.close() } }.padding(12.dp))
                        T(if (en) "Settings" else "الإعدادات", 16, true, modifier = Modifier.fillMaxWidth().clickable { showSettings = true; scope.launch { drawer.close() } }.padding(12.dp))
                    }
                  }
                }
            }
        ) {
            val hz = remember { dev.chrisbanes.haze.HazeState() }
            var headerPx by remember { mutableStateOf(0) }
            val headerDp = with(androidx.compose.ui.platform.LocalDensity.current) { headerPx.toDp() }
            val jf: Long? = if (current >= 0) current else null
            val mediaIds = remember(rev, mediaOnly) { if (mediaOnly) store.media(null).map { it.entryId }.toSet() else emptySet() }
            val thisYear = LocalDate.now().year
            val trash = current == -2L
            val tagIds = remember(rev, tagFilter) { tagFilter?.let { store.entriesWithTag(it) } }
            val list = remember(rev, current, query, tagIds, favOnly, mediaOnly, yearOnly, mediaIds) {
                store.entries(jf, trash).filter { e -> (if (current == -4L) e.archived else (trash || !e.archived)) && (current != -3L || e.fav) && (!favOnly || e.fav) && (!mediaOnly || e.id in mediaIds) && (!yearOnly || toDate(e.created).year == thisYear) && (tagIds == null || e.id in tagIds) && (query.isBlank() || e.title.contains(query, true) || e.body.contains(query, true) || store.tags(e.id).any { it.contains(query.removePrefix("#"), true) }) }
            }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().dev_haze(hz)) {
                    Box(Modifier.fillMaxSize().background(bg))
                    Box(Modifier.fillMaxSize().padding(horizontal = ScreenPad).pointerInput(en, tabRev) {
                        var acc = 0f
                        detectHorizontalDragGestures(onDragStart = { acc = 0f }, onDragEnd = {
                            val tl = loadTabs(ctx).filter { it >= 0 }; val i = tl.indexOf(view)
                            if (kotlin.math.abs(acc) > 140f && i >= 0 && !searchOpen) {
                                val dir = if (acc > 0) (if (en) -1 else 1) else (if (en) 1 else -1)
                                val ni = i + dir
                                if (ni in tl.indices) { if (hapticOn(ctx)) doHaptic(ctx, hapticView); view = tl[ni] }
                            }
                        }) { _, d -> acc += d }
                    }) {
                        androidx.compose.animation.AnimatedContent(view, transitionSpec = { (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(340, 60)) + androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(380, easing = androidx.compose.animation.core.FastOutSlowInEasing),  0.96f)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) }, label = "views") { v -> when (v) {
                            0 -> ListView(list, journals, en, trash, { id -> if (trash) { uTrash(listOf(id), false); rev++ } else editing = id }, headerDp + 8.dp)
                            1 -> CalendarView(list, journals, en, calDate, { calDate = it }, headerDp + 8.dp) { editing = it }
                            2 -> MediaGrid(list.map { it.id }.toSet(), rev, en, { pendingMediaId = it.id; lastEditing = it.entryId; editing = it.entryId }, ctx, headerDp + 8.dp)
                            5 -> ThabatScreen(en, headerDp + 8.dp)
                            4 -> StatsContent(en, headerDp + 8.dp, journals, rev, toggleLang) { editing = it }
                            else -> MapScreen(en, headerDp + 8.dp, journals, rev) { editing = it }
                        } }
                    }
                }
                Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }.hazeChild(hz, RectangleShape, glassStyle(BgColor.copy(alpha = 0.55f))).statusBarsPadding().padding(horizontal = ScreenPad)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, null, tint = Ink) }
                        Box(Modifier.size(10.dp).clip(CircleShape).background(if (curJ != null) Color(curJ.color) else Accent))
                        Spacer(Modifier.width(8.dp))
                        T(if (view == 4) (if (en) "Statistics" else "الإحصائيات") else if (current == -4L && view == 0) (if (en) "Archive" else "الأرشيف") else if (view == 1) (if (en) "Calendar" else "التقويم") else if (view == 2) (if (en) "Media" else "الوسائط") else if (view == 3) (if (en) "Map" else "الخريطة") else if (view == 5) (if (en) "Thabat" else "ثبات") else curJ?.name ?: if (current == -3L) (if (en) "Favorites" else "المفضلة") else if (current == -2L) (if (en) "Trash" else "المهملات") else if (en) "All Entries" else "كل المدخلات", 26, true, modifier = Modifier.weight(1f), maxLines = 1)
                        if (Undo.stack.isNotEmpty()) IconButton({ doUndo() }) { Icon(Icons.AutoMirrored.Filled.Undo, null, tint = Accent) }
                        if (SyncState.st != "idle" && autoSyncOn(ctx)) { SyncIcon(20); Spacer(Modifier.width(6.dp)) }
                        if (view != 4 && view != 5 && current >= 0) IconButton({ Transfer.sharePdf(ctx, curJ?.name ?: "", store.entries(current, false), en, curJ?.name ?: "journal") }) { Icon(Icons.Filled.Share, null, tint = Ink) }
                        if (view != 4 && view != 5) IconButton({ searchOpen = !searchOpen; if (!searchOpen) { query = ""; favOnly = false; mediaOnly = false; yearOnly = false } }) { Icon(Icons.Filled.Search, null, tint = Ink) }
                    }
                    if (searchOpen) {
                        GlassCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), RoundedCornerShape(16.dp)) {
                            BasicTextField(query, { query = it }, textStyle = TextStyle(color = Ink, fontSize = 16.sp, fontFamily = Plex, textDirection = TextDirection.Content, textAlign = TextAlign.Start), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().padding(14.dp),
                                decorationBox = { inner -> Box { if (query.isEmpty()) T(if (en) "Search entries" else "ابحث في المدخلات", 16, color = InkDim); inner() } })
                        }
                    }
                    if (searchOpen) Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        @Composable fun Chip(l: String, on: Boolean, f: () -> Unit) { Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) Accent else Soft).clickable(onClick = f).padding(horizontal = 12.dp, vertical = 6.dp)) { T(l, 13, on, if (on) OnAccent else InkDim) } }
                        Chip(if (en) "Favorites" else "المفضلة", favOnly) { favOnly = !favOnly }
                        Chip(if (en) "With media" else "فيها وسائط", mediaOnly) { mediaOnly = !mediaOnly }
                        Chip(if (en) "This year" else "السنة دي", yearOnly) { yearOnly = !yearOnly }
                    }
                    if (tagFilter != null) Box(Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(50)).background(Soft).clickable { tagFilter = null }.padding(horizontal = 12.dp, vertical = 6.dp)) { T("#$tagFilter  ×", 13) }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(GlassStroke))
                }
                if (!trash(current) && view < 3 && !selActive) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = ScreenPad, end = ScreenPad, top = ScreenPad, bottom = 130.dp), contentAlignment = Alignment.BottomEnd) {
                        Box(Modifier.size(44.dp).hazeChild(hz, CircleShape, glassStyle()).border(BorderStroke(1.dp, if (privacyBlur) Accent else GlassStroke), CircleShape).clip(CircleShape).background(if (privacyBlur) Soft else Color.Transparent).clickable { privacyBlur = !privacyBlur; prefs(ctx).edit().putBoolean("privacy_blur", privacyBlur).apply() }, contentAlignment = Alignment.Center) {
                            Icon(if (privacyBlur) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null, tint = if (privacyBlur) Accent else Ink, modifier = Modifier.size(22.dp))
                        }
                    }
                    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = ScreenPad, end = ScreenPad, top = ScreenPad, bottom = 186.dp), contentAlignment = Alignment.BottomEnd) {
                        Box(Modifier.size(60.dp).hazeChild(hz, CircleShape, glassStyle()).border(BorderStroke(1.dp, GlassStroke), CircleShape).clip(CircleShape).clickable {
                                val jid = if (current >= 0) current else defJid(ctx, journals)
                                val day = if (view == 1) calDate else LocalDate.now()
                                editing = store.insertEntry(jid, noonMillis(day))
                            }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Add, null, tint = Accent, modifier = Modifier.size(30.dp))
                        }
                    }
                }
                val tabs = remember(tabRev) { loadTabs(ctx) }
                val items = tabs + 6
                val pos = if (view in tabs) tabs.indexOf(view) else tabs.size
                AnimatedVisibility(showMore, Modifier.fillMaxSize(), enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) {
                    Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { showMore = false })
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = BarSideMargin, end = BarSideMargin, bottom = BarBottomMargin)) {
                    AnimatedVisibility(showMore, enter = fadeIn(tween(260)) + slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it / 3 }, exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 3 }) {
                        Column {
                            GlassBar(hz, Modifier.fillMaxWidth(), RoundedCornerShape(30.dp)) {
                                Column(Modifier.padding(vertical = 8.dp)) {
                                    ALL_TABS.filter { it !in tabs }.map { Triple(it, tabIcon(it), tabName(it, en)) }.forEach { (id, ic, label) ->
                                        Row(Modifier.fillMaxWidth().clickable { if (hapticOn(ctx)) doHaptic(ctx, hapticView); showMore = false; if (id == -1) showSettings = true else if (id == -2) showRemind = true else view = id }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Soft), contentAlignment = Alignment.Center) { Icon(ic, null, tint = Accent, modifier = Modifier.size(22.dp)) }
                                            Spacer(Modifier.width(14.dp))
                                            T(label, 18, true)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                    GlassBar(hz, Modifier.fillMaxWidth().height(BarHeight), BarShape) {
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(5.dp)) {
                            val w = maxWidth / items.size
                            val off by androidx.compose.animation.core.animateDpAsState(w * (if (showMore) tabs.size else pos), androidx.compose.animation.core.spring(0.78f, 380f), label = "pill")
                            Box(Modifier.offset(x = off).width(w).fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(Soft))
                            Row(Modifier.fillMaxSize()) {
                                items.forEachIndexed { i, id ->
                                    val sel = if (showMore) id == 6 else (i == pos && id >= 0)
                                    val sc by androidx.compose.animation.core.animateFloatAsState(if (sel) 1.12f else 1f, androidx.compose.animation.core.spring(0.55f, 420f), label = "sc")
                                    val col by androidx.compose.animation.animateColorAsState(if (sel) Accent else InkDim, androidx.compose.animation.core.tween(250), label = "col")
                                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                                        if (!sel && hapticOn(ctx)) doHaptic(ctx, hapticView)
                                        if (id == 6) showMore = !showMore else if (id == -1) { showMore = false; showSettings = true } else if (id == -2) { showMore = false; showRemind = true } else { showMore = false; view = id }
                                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Icon(tabIcon(id), null, tint = col, modifier = Modifier.size(24.dp).graphicsLayer { scaleX = sc; scaleY = sc })
                                        T(tabName(id, en), 11, true, col, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(showRemind, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220))) { RemindScreen(en) { showRemind = false } }
        if (manageOpen >= 0) ManageScreen(en) { rev++; concealRev++ }
        LaunchedEffect(journals) { if (current >= 0 && journals.none { it.id == current }) current = -1 }
        UndoSnack(en, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (selActive) 200.dp else 96.dp))
        tagMenu?.let { tg -> ActionSheet("#$tg", listOf(Act(if (en) "Filter by tag" else "فلترة بالوسم") { tagFilter = tg }, Act(if (en) "Manage tags" else "إدارة الوسوم") { manageOpen = 1; scope.launch { drawer.close() } }, Act(if (en) "Remove tag from all entries" else "حذف الوسم من كل المدخلات", true) { tagDel = tg }), { tagMenu = null }) }
        tagDel?.let { tg -> ConfirmDlg(if (en) "Remove #$tg?" else "حذف الوسم #$tg؟", if (en) "It is removed from every entry. You can undo this." else "هيتشال من كل المدخلات وتقدر تتراجع.", en, if (en) "Remove" else "حذف", { tagDel = null }) { uRemoveTag(tg); if (tagFilter == tg) tagFilter = null } }
        val mv = mediaViewer
        if (mv != null) {
            BackHandler { mediaViewer = null }
            val bmp by produceState<android.graphics.Bitmap?>(null, mv.path) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodeThumb(mv.path, "photo", 1600) } }
            Box(Modifier.fillMaxSize().background(Color(0xF2000000)).clickable { mediaViewer = null }, contentAlignment = Alignment.Center) {
                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
            }
        }
        androidx.compose.animation.AnimatedVisibility(showSettings, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 10 }, exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(300)) { it / 10 }) { SettingsScreen(en, toggleLang, { rev++ }) { showSettings = false } }
        androidx.compose.animation.AnimatedVisibility(editing != null, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 10 }, exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(300)) { it / 10 }) { EditorScreen(lastEditing, journals, en) { editing = null; rev++ } }
        if (promptDlg) { val pr = todayPrompt(en)
            AlertDialog(onDismissRequest = { promptDlg = false }, containerColor = Panel, title = { T(if (en) "Daily prompt" else "سؤال اليوم", 18, true) }, text = { T(pr, 17) },
                confirmButton = { TextButton({ promptDlg = false; val jid = if (current >= 0) current else journals.first().id; val id = store.insertEntry(jid, System.currentTimeMillis()); store.updateEntry(id, pr, "", ""); editing = id }) { T(if (en) "Write" else "اكتب", 15, true, Accent) } },
                dismissButton = { TextButton({ promptDlg = false }) { T(if (en) "Close" else "إغلاق", 15, color = InkDim) } }) }
        jDialog?.let { jj -> JournalDialog(jj, journals, en, { jDialog = null }) { rev++; concealRev++ } }
        if (newJournal) NewJournalDialog(en, { newJournal = false }) { name, color -> store.addJournal(name, color); newJournal = false; rev++ }
    }
}
fun trash(c: Long) = c == -2L

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DrawerRow(name: String, count: Int, dot: Brush, selected: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp))
        .background(if (selected) GlassFill else Color.Transparent).combinedClickable(onLongClick = onLong, onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(12.dp))
        T(name, 16, selected, modifier = Modifier.weight(1f).padding(end = 8.dp), align = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left, maxLines = 1)
        Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterStart) { T(arabicDigits(count.toString()), 13, color = InkDim, maxLines = 1) }
    }
}

@Composable
fun Placeholder(msg: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { T(msg, 15, color = InkDim, align = TextAlign.Center) }
}

@Composable
fun NewJournalDialog(en: Boolean, onDismiss: () -> Unit, onCreate: (String, Long) -> Unit) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(palette[0]) }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel,
        title = { T(if (en) "New journal" else "دفتر جديد", 18, true) },
        text = {
            Column {
                BasicTextField(name, { name = it }, textStyle = TextStyle(color = Ink, fontSize = 17.sp, fontFamily = Plex, textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    palette.forEach { c ->
                        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                            .border(BorderStroke(if (c == color) 3.dp else 0.dp, Ink), CircleShape).clickable { color = c })
                    }
                }
            }
        },
        confirmButton = { TextButton({ if (name.isNotBlank()) onCreate(name.trim(), color) }) { T(if (en) "Create" else "إنشاء", 15, true, Accent) } },
        dismissButton = { TextButton(onDismiss) { T(if (en) "Cancel" else "إلغاء", 15, color = InkDim) } })
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ListView(list: List<E>, journals: List<J>, en: Boolean, trash: Boolean, onOpen: (Long) -> Unit, topPad: androidx.compose.ui.unit.Dp = 0.dp) {
    if (list.isEmpty()) {
        Placeholder(if (trash) (if (en) "Trash is empty" else "المهملات فاضية") else if (en) "No entries yet. Tap + to write." else "مفيش مدخلات لسه. اضغط + للكتابة.")
        return
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun s(ar: String, e: String) = if (en) e else ar
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var menuFor by remember { mutableStateOf<E?>(null) }
    var dlg by remember { mutableStateOf("") }          // "move", "rename", "delete"
    var target by remember { mutableStateOf<List<Long>>(emptyList()) }
    var renameText by remember { mutableStateOf("") }
    var allMenu by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    LaunchedEffect(selecting) { selActive = selecting }
    DisposableEffect(Unit) { onDispose { selActive = false } }
    BackHandler(enabled = selecting) { selected = emptySet() }
    LaunchedEffect(list) { selected = selected.filter { id -> list.any { it.id == id } }.toSet() }
    fun done() { selected = emptySet(); dataRev++ }
    val groups = list.groupBy { toDate(it.created) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = topPad, bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            groups.forEach { (d, es) ->
                item(key = "h$d") { T(dateStr(d, en), 15, true, InkDim, Modifier.padding(top = 8.dp, bottom = 2.dp)) }
                items(es, key = { it.id }) { e ->
                    val card = @Composable { EntryCard(e, journals, en, trash, selected = e.id in selected, onLong = if (trash) null else { { menuFor = e } }, onClick = { if (selecting) selected = if (e.id in selected) selected - e.id else selected + e.id else onOpen(e.id) }) }
                    if (selecting) card() else SwipeEntry(e, trash) { card() }
                }
            }
        }
        if (selecting) {
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 108.dp, start = ScreenPad, end = ScreenPad).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(barTint().copy(alpha = 0.97f)).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(24.dp)).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ selected = emptySet() }) { Icon(Icons.Filled.Close, null, tint = Ink) }
                    T(s("${arabicDigits(selected.size.toString())} متحدد", "${selected.size} selected"), 15, true, modifier = Modifier.weight(1f))
                    Box {
                        TextButton({ allMenu = true }) { T(s("تحديد الكل", "Select all"), 14, true, Accent) }
                        DropdownMenu(allMenu, { allMenu = false }, containerColor = Panel, shape = RoundedCornerShape(18.dp)) {
                            val base = menuFor ?: list.firstOrNull { it.id in selected } ?: list.first()
                            val bd = toDate(base.created)
                            DropdownMenuItem(text = { T(s("كل القائمة", "Everything in this list"), 14) }, onClick = { selected = list.map { it.id }.toSet(); allMenu = false })
                            DropdownMenuItem(text = { T(s("اليوم ده", "This day"), 14) }, onClick = { selected = selected + list.filter { toDate(it.created) == bd }.map { it.id }; allMenu = false })
                            DropdownMenuItem(text = { T(s("الشهر ده", "This month"), 14) }, onClick = { selected = selected + list.filter { val x = toDate(it.created); x.year == bd.year && x.month == bd.month }.map { it.id }; allMenu = false })
                            DropdownMenuItem(text = { T(s("نفس الدفتر", "Same journal"), 14) }, onClick = { val j = list.firstOrNull { it.id in selected }?.journalId; selected = selected + list.filter { it.journalId == j }.map { it.id }; allMenu = false })
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton({ uArchive(selected.toList(), true); done() }) { T(s("أرشفة", "Archive"), 14, true, Accent) }
                    TextButton({ target = selected.toList(); dlg = "move" }) { T(s("نقل", "Move"), 14, true, Accent) }
                    TextButton({ target = selected.toList(); dlg = "delete" }) { T(s("حذف", "Delete"), 14, true, Color(0xFFD05A5A)) }
                }
            }
        }
    }
    menuFor?.let { e ->
        AlertDialog(onDismissRequest = { menuFor = null }, containerColor = Panel, title = { TU(e.title.ifBlank { e.body.lines().firstOrNull { it.isNotBlank() } ?: "" }.take(40), 16, true, maxLines = 1) },
            text = {
                Column {
                    @Composable fun item(l: String, c: Color = Ink, f: () -> Unit) { T(l, 16, color = c, modifier = Modifier.fillMaxWidth().clickable { f() }.padding(vertical = 11.dp)) }
                    item(s("تحديد", "Select")) { selected = setOf(e.id); menuFor = null }
                    item(if (e.archived) s("إلغاء الأرشفة", "Unarchive") else s("أرشفة", "Archive")) { uArchive(listOf(e.id), !e.archived); menuFor = null }
                    item(if (e.fav) s("شيل من المفضلة", "Remove favorite") else s("مفضلة", "Favorite")) { uFav(e); menuFor = null }
                    item(s("تغيير العنوان", "Rename")) { target = listOf(e.id); renameText = e.title; dlg = "rename"; menuFor = null }
                    item(s("تغيير التاريخ", "Change date")) {
                        val c = java.util.Calendar.getInstance().apply { timeInMillis = e.created }
                        menuFor = null
                        android.app.DatePickerDialog(ctx, { _, y, m, d -> val n = java.util.Calendar.getInstance().apply { timeInMillis = e.created; set(y, m, d) }; uDate(e, n.timeInMillis) }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                    }
                    item(s("نقل لدفتر تاني", "Move to journal")) { target = listOf(e.id); dlg = "move"; menuFor = null }
                    item(s("حذف", "Delete"), Color(0xFFD05A5A)) { target = listOf(e.id); dlg = "delete"; menuFor = null }
                }
            }, confirmButton = {})
    }
    if (dlg == "move") AlertDialog(onDismissRequest = { dlg = "" }, containerColor = Panel, title = { T(s("نقل لدفتر", "Move to journal"), 18, true) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { journals.forEach { j -> T(j.name, 16, modifier = Modifier.fillMaxWidth().clickable { uMove(target, j.id); dlg = ""; done() }.padding(vertical = 11.dp)) } } }, confirmButton = {},
        dismissButton = { TextButton({ dlg = "" }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
    if (dlg == "delete") AlertDialog(onDismissRequest = { dlg = "" }, containerColor = Panel, title = { T(s("حذف ${arabicDigits(target.size.toString())} مدخل؟", "Delete ${target.size} entr${if (target.size == 1) "y" else "ies"}?"), 18, true) },
        text = { T(s("هيروحوا المهملات وتقدر ترجعهم.", "They go to Trash and can be restored."), 14, color = InkDim) },
        confirmButton = { TextButton({ uTrash(target, true); dlg = ""; done() }) { T(s("حذف", "Delete"), 15, true, Color(0xFFD05A5A)) } },
        dismissButton = { TextButton({ dlg = "" }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
    if (dlg == "rename") AlertDialog(onDismissRequest = { dlg = "" }, containerColor = Panel, title = { T(s("تغيير العنوان", "Rename"), 18, true) },
        text = { BasicTextField(renameText, { renameText = it }, textStyle = TextStyle(color = Ink, fontSize = 17.sp, fontFamily = Plex, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp)) },
        confirmButton = { TextButton({ uRename(target, renameText.trim()); dlg = "" }) { T(s("حفظ", "Save"), 15, true, Accent) } },
        dismissButton = { TextButton({ dlg = "" }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun EntryCard(e: E, journals: List<J>, en: Boolean, trash: Boolean, selected: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val d = toDate(e.created)
    val jc = journals.firstOrNull { it.id == e.journalId }?.color ?: 0xFF8E7BFFL
    val cctx = androidx.compose.ui.platform.LocalContext.current
    val conceal = concealRev >= 0 && isConcealed(cctx, e.journalId)
    GlassCard(Modifier.fillMaxWidth().height(100.dp).then(if (selected) Modifier.border(BorderStroke(2.5.dp, Accent), RoundedCornerShape(22.dp)) else Modifier).combinedClickable(onClick = onClick, onLongClick = onLong)) {
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Soft), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(if (en) d.dayOfMonth.toString() else arabicDigits(d.dayOfMonth.toString()), 22, true, Accent)
                    T(if (en) d.month.name.take(3) else monthNames[d.monthValue - 1], 11, color = InkDim)
                }
            }
            Spacer(Modifier.width(12.dp))
            val m1 = remember(e.id, e.edited) { store.media(e.id).firstOrNull() }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(jc)))
                    Spacer(Modifier.width(6.dp))
                    T(timeStr(e.created, en), 12, color = InkDim)
                    if (e.fav) { Spacer(Modifier.width(6.dp)); Icon(Icons.Filled.Star, null, tint = Color(0xFFF2B33D), modifier = Modifier.size(14.dp)) }
                    if (trash) { Spacer(Modifier.width(8.dp)); T(if (en) "tap to restore" else "اضغط للاسترجاع", 11, color = Accent) }
                }
                val first = e.body.lines().firstOrNull { it.isNotBlank() } ?: ""
                val title = if (e.title.isNotBlank()) e.title else first
                if (title.isNotBlank()) TU(if (conceal || (privacyBlur && !blurOk)) "••••••••" else title.lines().first(), 16, true, modifier = Modifier.fillMaxWidth().padding(top = 2.dp).pblur(privacyBlur), maxLines = 1)
                val preview = if (e.title.isNotBlank()) e.body else e.body.lines().drop(1).joinToString(" ")
                if (preview.isNotBlank()) TU(if (conceal || (privacyBlur && !blurOk)) "••••  ••••••  •••" else preview.replace('\n', ' ').take(160), 13, color = InkDim, modifier = Modifier.fillMaxWidth().padding(top = 2.dp).pblur(privacyBlur), maxLines = 2)
                if (title.isBlank()) T(if (en) "(empty)" else "(فاضي)", 14, color = InkDim)
                if (e.place.isNotBlank()) TU(e.place, 11, color = InkDim, maxLines = 1, modifier = Modifier.fillMaxWidth().padding(top = 1.dp).pblur(privacyBlur))
            }
            if (m1 != null && !conceal && !(privacyBlur && !blurOk)) { Spacer(Modifier.width(10.dp)); Box(Modifier.pblur(privacyBlur)) { Thumb(m1, 64.dp, maxPx = 200) } }
        }
    }
}

@Composable
fun CalendarView(list: List<E>, journals: List<J>, en: Boolean, selected: LocalDate, onSelect: (LocalDate) -> Unit, topPad: androidx.compose.ui.unit.Dp = 0.dp, onOpen: (Long) -> Unit) {
    var ym by remember { mutableStateOf(YearMonth.from(selected)) }
    val today = LocalDate.now()
    val byDay = remember(list) { list.groupBy { toDate(it.created) } }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(topPad))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ ym = ym.minusMonths(1) }) { Icon(if (en) Icons.Filled.KeyboardArrowLeft else Icons.Filled.KeyboardArrowRight, null, tint = Ink, modifier = Modifier.size(30.dp)) }
            T("${if (en) ym.month.name.lowercase().replaceFirstChar { it.uppercase() } else monthNames[ym.monthValue - 1]} ${if (en) ym.year else arabicDigits(ym.year.toString())}", 18, true, modifier = Modifier.weight(1f), align = TextAlign.Center)
            TextButton({ ym = ym.plusMonths(1) }) { Icon(if (en) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowLeft, null, tint = Ink, modifier = Modifier.size(30.dp)) }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(8.dp)) {
                val order = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
                Row { order.forEach { T(if (en) it.name.take(3) else dayNames[it]!!, 11, color = InkDim, modifier = Modifier.weight(1f), align = TextAlign.Center) } }
                Spacer(Modifier.height(6.dp))
                val offset = order.indexOf(ym.atDay(1).dayOfWeek)
                val cells = List(offset) { 0 } + (1..ym.lengthOfMonth()).toList()
                cells.chunked(7).forEach { week ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        for (i in 0 until 7) {
                            val d = week.getOrNull(i) ?: 0
                            val date = if (d > 0) ym.atDay(d) else null
                            Box(Modifier.weight(1f).height(48.dp).padding(2.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (date == selected) Soft else if (date == today) GlassFill else Color.Transparent)
                                .clickable(enabled = date != null) { onSelect(date!!) }, contentAlignment = Alignment.Center) {
                                if (d > 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    T(if (en) d.toString() else arabicDigits(d.toString()), 15, date == today)
                                    if (byDay.containsKey(date)) Box(Modifier.size(5.dp).clip(CircleShape).background(Accent))
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        T(dateStr(selected, en), 15, true)
        var qe by remember { mutableStateOf<E?>(null) }
        val day = byDay[selected] ?: emptyList()
        if (day.isEmpty()) T(if (en) "No entries on this day." else "مفيش مدخلات في اليوم ده.", 13, color = InkDim)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp, bottom = 130.dp)) {
            day.forEach { e -> EntryCard(e, journals, en, false, onLong = { qe = e }) { onOpen(e.id) } }
            val otd = remember(selected, list) { onThisDay(store.entries(null, false), selected) }
            run {
                Spacer(Modifier.height(10.dp))
                T(if (en) "On this day" else "في مثل هذا اليوم", 17, true)
                if (otd.isEmpty()) T(if (en) "Nothing on this day in past years yet." else "مفيش مدخلات في نفس اليوم ده من السنين اللي فاتت.", 13, color = InkDim)
                otd.forEach { (yrs, e) ->
                    T(if (en) "$yrs year(s) ago" else "من ${arabicDigits(yrs.toString())} سنة", 12, true, InkDim)
                    EntryCard(e, journals, en, false, onLong = { qe = e }) { onOpen(e.id) }
                }
            }
        }
        qe?.let { x -> EntrySheet(x, en, { onOpen(x.id) }, { qe = null }) }
    }
}


@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MediaGrid(ids: Set<Long>, rev: Int, en: Boolean, onPhoto: (M) -> Unit, ctx: android.content.Context, topPad: androidx.compose.ui.unit.Dp = 0.dp) {
    var mmRev by remember { mutableStateOf(0) }
    var mm by remember { mutableStateOf<M?>(null) }
    var mdel by remember { mutableStateOf<M?>(null) }
    val items = remember(rev, ids, mmRev) { store.media(null).filter { it.entryId in ids } }
    mm?.let { m -> ActionSheet(m.name.ifBlank { if (en) "Attachment" else "مرفق" }, listOf(Act(if (en) "Open" else "فتح") { if (m.kind == "photo") onPhoto(m) else openMedia(ctx, m) }, Act(if (en) "Delete" else "حذف", true) { mdel = m }), { mm = null }) }
    mdel?.let { m -> ConfirmDlg(if (en) "Delete this attachment?" else "حذف المرفق ده؟", if (en) "The file is deleted from the phone and this cannot be undone." else "الملف هيتمسح من الموبايل ومينفعش التراجع.", en, if (en) "Delete" else "حذف", { mdel = null }) { store.delMedia(m.id); java.io.File(m.path).delete(); mmRev++; dataRev++ } }
    if (items.isEmpty()) { Placeholder(if (en) "No media yet. Add photos from the editor." else "مفيش وسائط لسه. ضيف صور من المحرر."); return }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(top = topPad, bottom = 130.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items.size) { i ->
            val m = items[i]
            Thumb(m, 110.dp, Modifier.fillMaxWidth().aspectRatio(1f).combinedClickable(onLongClick = { mm = m }, onClick = { if (m.kind == "photo") onPhoto(m) else openMedia(ctx, m) }))
        }
    }
}

fun Modifier.dev_haze(s: dev.chrisbanes.haze.HazeState): Modifier = this.dev_haze_fn(s)

@Composable
fun JournalDialog(j: J, all: List<J>, en: Boolean, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val p = remember { prefs(ctx) }
    var name by remember { mutableStateOf(j.name) }
    var color by remember { mutableStateOf(j.color) }
    var desc by remember { mutableStateOf(p.getString("jdesc_" + j.id, "") ?: "") }
    var conceal by remember { mutableStateOf(isConcealed(ctx, j.id)) }
    fun field(v: String, hint: String, set: (String) -> Unit) = @Composable {
        BasicTextField(v, set, textStyle = TextStyle(color = Ink, fontSize = 16.sp, fontFamily = Plex, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth().background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp), decorationBox = { inner -> Box { if (v.isEmpty()) T(hint, 15, color = InkDim); inner() } })
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel,
        title = { T(if (en) "Journal settings" else "إعدادات الدفتر", 18, true) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            field(name, if (en) "Name" else "الاسم") { name = it }()
            Spacer(Modifier.height(8.dp))
            field(desc, if (en) "Description (optional)" else "وصف (اختياري)") { desc = it }()
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { palette.forEach { c -> Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c)).border(BorderStroke(if (c == color) 3.dp else 0.dp, Ink), CircleShape).clickable { color = c }) } }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T(if (en) "Conceal content" else "إخفاء المحتوى", 15, true); T(if (en) "Hide titles and previews in lists" else "يخفي العناوين والمعاينة في القوائم", 12, color = InkDim) }
                Switch(conceal, { conceal = it })
            }
            Spacer(Modifier.height(8.dp))
            val idx = all.indexOfFirst { it.id == j.id }
            Row {
                TextButton({ if (idx > 0) { val l = all.map { it.id }.toMutableList(); l.add(idx - 1, l.removeAt(idx)); store.reorderJournals(l); onChanged() } }) { T(if (en) "Move up" else "فوق", 14, color = Accent) }
                TextButton({ if (idx < all.size - 1) { val l = all.map { it.id }.toMutableList(); l.add(idx + 1, l.removeAt(idx)); store.reorderJournals(l); onChanged() } }) { T(if (en) "Move down" else "تحت", 14, color = Accent) }
            }
        } },
        confirmButton = { TextButton({
            if (name.isNotBlank()) store.updateJournal(j.id, name.trim(), color)
            val set = p.getStringSet("conceal", emptySet())!!.toMutableSet(); if (conceal) set.add(j.id.toString()) else set.remove(j.id.toString())
            p.edit().putStringSet("conceal", set).putString("jdesc_" + j.id, desc).apply()
            onChanged(); onDismiss() }) { T(if (en) "Save" else "حفظ", 15, true, Accent) } },
        dismissButton = { TextButton(onDismiss) { T(if (en) "Cancel" else "إلغاء", 15, color = InkDim) } })
}

fun swipeAction(ctx: android.content.Context, e: E, kind: String) {
    when (kind) {
        "archive" -> uArchive(listOf(e.id), !e.archived)
        "trash" -> uTrash(listOf(e.id), true)
        "favorite" -> uFav(e)
    }
    if (kind != "none") dataRev++
}
@Composable
fun SwipeEntry(e: E, trash: Boolean, content: @Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val p = remember { prefs(ctx) }
    if (trash || !p.getBoolean("swipe_on", true)) { content(); return }
    val rAct = p.getString("swipe_r", "archive")!!   // finger moves right
    val lAct = p.getString("swipe_l", "trash")!!     // finger moves left
    var off by remember { mutableStateOf(0f) }
    var raw by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var flying by remember { mutableStateOf(false) }
    var wPx by remember { mutableStateOf(1000f) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scope = rememberCoroutineScope()
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    fun mag() = maxOf(wPx * 0.36f, 120f * dens)          // magnet stop: label fully revealed
    fun brk() = mag() + wPx * 0.15f                        // pulled past this: card flies off and the action runs
    fun show() = wPx * 0.27f                               // label starts to appear after ~27% of width
    fun go(to: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>, then: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch { androidx.compose.animation.core.animate(off, to, animationSpec = spec) { v, _ -> off = v }; then?.invoke() }
    }
    val bounce = androidx.compose.animation.core.spring<Float>(0.5f, 320f)
    val act = if (off > 0) rAct else lAct
    fun label(k: String) = when (k) { "archive" -> if (e.archived) "إلغاء الأرشفة" else "أرشفة"; "trash" -> "حذف"; "favorite" -> "مفضلة"; else -> "" }
    fun release() {
        dragging = false
        val a = kotlin.math.abs(off); val sg = if (off >= 0) 1f else -1f
        val ac = if (off > 0) rAct else lAct
        if (a < show() || ac == "none") { go(0f, bounce); raw = 0f } else { go(sg * mag(), androidx.compose.animation.core.spring(0.55f, 380f)); raw = sg * mag() }
    }
    // Absolute (not RTL-mirrored) translation: finger right = card right. Clipped to its own box.
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).onSizeChanged { wPx = it.width.toFloat() }.pointerInput(rAct, lAct, e.archived, e.fav) {
        detectHorizontalDragGestures(onDragStart = { if (!flying) { job?.cancel(); dragging = true; raw = off } }, onDragEnd = { if (!flying) release() }, onDragCancel = { if (!flying) release() }) { ch, d ->
            ch.consume()
            if (flying) return@detectHorizontalDragGestures
            raw = (raw + d * 0.9f).coerceIn(-brk() - 1f, brk() + 1f)
            val a = kotlin.math.abs(raw); val sg = if (raw >= 0) 1f else -1f
            val ac = if (raw > 0) rAct else lAct
            if (ac == "none") { off = raw.coerceIn(-wPx * 0.2f, wPx * 0.2f); return@detectHorizontalDragGestures }
            off = if (a < mag()) raw else sg * mag()
            if (a >= brk()) {
                flying = true; dragging = false
                if (hapticOn(ctx)) doHaptic(ctx, view)
                go(sg * wPx * 1.15f, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutLinearInEasing)) { swipeAction(ctx, e, ac); off = 0f; raw = 0f; flying = false }
            }
        }
    }) {
        val ao = kotlin.math.abs(off)
        if (ao > 4f && act != "none") {
            val col = when (act) { "trash" -> Color(0xFFC85050); "favorite" -> Color(0xFFE0A030); else -> Color(0xFF4A8CBE) }
            val la = ((ao - show()) / (wPx * 0.08f)).coerceIn(0f, 1f)
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Box(Modifier.matchParentSize().clip(RoundedCornerShape(22.dp)).background(col), contentAlignment = if (off > 0) Alignment.CenterStart else Alignment.CenterEnd) {
                    Column(Modifier.width((mag() / dens).dp).graphicsLayer { alpha = la }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(when (act) { "trash" -> Icons.Filled.Delete; "favorite" -> Icons.Filled.Star; else -> if (e.archived) Icons.Filled.Unarchive else Icons.Filled.Archive }, null, tint = Color.White, modifier = Modifier.size(24.dp))
                        T(label(act), 14, true, Color.White, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        Box(Modifier.graphicsLayer { translationX = off }.then(if (off != 0f && !dragging && !flying) Modifier.clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { go(0f, bounce); raw = 0f } else Modifier)) { content() }
    }
}
