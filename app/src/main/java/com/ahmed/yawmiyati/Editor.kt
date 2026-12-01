package com.ahmed.yawmiyati

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

var pendingMediaId: Long? = null
class Snap(val v: TextFieldValue, val sp: List<Sp>)

val templatesAr = listOf(
    "امتنان" to "ثلاثة أشياء ممتن لها اليوم:\n1. \n2. \n3. ",
    "مراجعة اليوم" to "إيه اللي حصل النهارده؟\n\nإيه اللي اتعلمته؟\n\nإيه اللي هعمله بكرة؟",
    "الأحلام" to "الحلم:\n\nالمشاعر:\n\nالتفاصيل اللي فاكرها:")
val templatesEn = listOf(
    "Gratitude" to "Three things I am grateful for today:\n1. \n2. \n3. ",
    "Daily review" to "What happened today?\n\nWhat did I learn?\n\nWhat will I do tomorrow?",
    "Dreams" to "The dream:\n\nFeelings:\n\nDetails I remember:")

@Composable
fun FBtn(icon: ImageVector, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.padding(2.dp).size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Soft else Color.Transparent).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (on) Accent else if (enabled) Ink else InkDim.copy(alpha = 0.4f), modifier = Modifier.size(22.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(id: Long, journals: List<J>, en: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val e0 = remember(id) { store.entry(id) }
    if (e0 == null) { onClose(); return }
    var title by remember { mutableStateOf(e0.title) }
    var tfv by remember { mutableStateOf(TextFieldValue(e0.body)) }
    var spans by remember { mutableStateOf(Rich.parse(e0.spans)) }
    var fav by remember { mutableStateOf(e0.fav) }
    var created by remember { mutableStateOf(e0.created) }
    var jid by remember { mutableStateOf(e0.journalId) }
    var mrev by remember { mutableStateOf(0) }
    val media = remember(mrev) { store.media(id) }
    val tags = remember(mrev) { store.tags(id) }
    val active = remember { mutableStateMapOf<String, Boolean>() }
    val undo = remember { mutableStateListOf<Snap>() }
    val redo = remember { mutableStateListOf<Snap>() }
    var showFmt by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var headMenu by remember { mutableStateOf(false) }
    var jMenu by remember { mutableStateOf(false) }
    var linkDlg by remember { mutableStateOf(false) }
    var tagDlg by remember { mutableStateOf(false) }
    var tplDlg by remember { mutableStateOf(false) }
    var audioDlg by remember { mutableStateOf(false) }
    var qOpen by remember { mutableStateOf(false) }
    var thabatDlg by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<M?>(null) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val kb = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val j = journals.firstOrNull { it.id == jid }
    fun save() { store.updateEntry(id, title, tfv.text, Rich.ser(spans)) }
    fun close() {
        if (title.isBlank() && tfv.text.isBlank() && store.media(id).isEmpty()) store.purge(id) else save()
        onClose()
    }
    BackHandler { if (viewer != null) viewer = null else close() }

    fun push() { undo.add(Snap(tfv, spans)); if (undo.size > 100) undo.removeAt(0); redo.clear() }
    fun setText(nv0: TextFieldValue, act: Map<String, Boolean>) {
        var nv = nv0
        val old = tfv.text
        if (nv.text.length == old.length + 1 && nv.selection.collapsed && nv.selection.start > 0 && nv.text[nv.selection.start - 1] == '\n') {
            val ls = Rich.lineStart(nv.text, nv.selection.start - 1)
            val prev = nv.text.substring(ls, nv.selection.start - 1)
            val pf = Rich.prefixOf(prev)
            if (pf.isNotEmpty()) {
                if (prev == pf) nv = TextFieldValue(nv.text.removeRange(ls, nv.selection.start), TextRange(ls))
                else { val np = Rich.nextPrefix(pf); val c = nv.selection.start; nv = TextFieldValue(nv.text.substring(0, c) + np + nv.text.substring(c), TextRange(c + np.length)) }
            }
        }
        push()
        spans = Rich.adjust(old, nv.text, spans, act)
        tfv = nv
        save()
    }
    fun replace(start: Int, end: Int, rep: String, sel: TextRange? = null) {
        val t = tfv.text
        val nt = t.substring(0, start) + rep + t.substring(end)
        spans = Rich.adjust(t, nt, spans, emptyMap())
        tfv = TextFieldValue(nt, sel ?: TextRange((tfv.selection.end + rep.length - (end - start)).coerceIn(0, nt.length)))
    }
    fun lineStarts(): List<Int> {
        val t = tfv.text
        val a = Rich.lineStart(t, tfv.selection.min); val b = tfv.selection.max
        val out = ArrayList<Int>(); var i = a
        while (true) { out.add(i); val e = Rich.lineEnd(t, i); if (e >= b || e >= t.length) break; i = e + 1 }
        return out
    }
    fun inline(t: String) {
        val sel = tfv.selection
        if (sel.collapsed) {
            val cur = active[t] ?: (sel.start > 0 && Rich.covered(spans, t, sel.start - 1, sel.start))
            active[t] = !cur
        } else { push(); spans = Rich.toggle(spans, t, sel.min, sel.max); save() }
    }
    fun isOn(t: String): Boolean {
        val sel = tfv.selection
        return if (sel.collapsed) (active[t] ?: (sel.start > 0 && Rich.covered(spans, t, sel.start - 1, sel.start))) else Rich.covered(spans, t, sel.min, sel.max)
    }
    fun head(t: String) {
        push()
        val a = Rich.lineStart(tfv.text, tfv.selection.min); val b = Rich.lineEnd(tfv.text, tfv.selection.max)
        spans = Rich.setHead(spans, t, a, maxOf(b, a)); save()
    }
    fun body() { push(); val a = Rich.lineStart(tfv.text, tfv.selection.min); val b = Rich.lineEnd(tfv.text, tfv.selection.max); var r = spans; for (h in HEADS) r = Rich.cut(r, h, a, b); spans = r; save() }
    val numRe = Regex("^(\\d+)\\. ")
    fun listify(kind: String) {
        push()
        val starts = lineStarts()
        val allHave = starts.all { val l = tfv.text.substring(it, Rich.lineEnd(tfv.text, it)); Rich.prefixOf(l).let { p -> if (kind == "n") numRe.matches(p.trimEnd().let { x -> x } + "") || numRe.containsMatchIn(p) else if (kind == "c") p == Rich.CHK || p == Rich.CHD else p == (if (kind == "b") Rich.BUL else Rich.QUO) } }
        var n = starts.size
        for (st in starts.reversed()) {
            val line = tfv.text.substring(st, Rich.lineEnd(tfv.text, st))
            val old = Rich.prefixOf(line)
            val np = if (allHave) "" else when (kind) { "b" -> Rich.BUL; "c" -> Rich.CHK; "q" -> Rich.QUO; else -> "$n. " }
            n--
            val prevSel = tfv.selection
            replace(st, st + old.length, np, prevSel)
        }
        save()
    }
    fun indent(out: Boolean) {
        push()
        for (st in lineStarts().reversed()) {
            if (!out) replace(st, st, "  ", tfv.selection)
            else { var k = 0; while (k < 2 && st + k < tfv.text.length && tfv.text[st + k] == ' ') k++; if (k > 0) replace(st, st + k, "", tfv.selection) }
        }
        save()
    }
    fun codeBlock() { push(); val a = Rich.lineStart(tfv.text, tfv.selection.min); val b = Rich.lineEnd(tfv.text, tfv.selection.max); spans = Rich.toggle(spans, "c", a, maxOf(b, a + 0)); save() }
    fun rule() {
        push()
        val t = tfv.text; val c = tfv.selection.max
        val pre = if (c > 0 && t[c - 1] != '\n') "\n" else ""
        replace(c, c, pre + Rich.RULE + "\n", TextRange(c + pre.length + Rich.RULE.length + 1)); save()
    }
    fun insertAtCaret(s: String) { push(); val c = tfv.selection.max; replace(c, c, s, TextRange(c + s.length)); save() }
    fun doUndo() { if (undo.isNotEmpty()) { redo.add(Snap(tfv, spans)); val s = undo.removeAt(undo.size - 1); tfv = s.v; spans = s.sp; save() } }
    fun doRedo() { if (redo.isNotEmpty()) { undo.add(Snap(tfv, spans)); val s = redo.removeAt(redo.size - 1); tfv = s.v; spans = s.sp; save() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris -> uris.forEach { importUri(ctx, it, id) }; mrev++ }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { importUri(ctx, u, id); mrev++ } }
    val dictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val txt = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && txt != null) insertAtCaret(txt)
    }
    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) audioDlg = true }
    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) {
            resolvePlace(ctx, id, en) { n -> mrev++; if (n == null) android.widget.Toast.makeText(ctx, placeFailMsg(en), android.widget.Toast.LENGTH_LONG).show() }
        }
    }
    fun startDictation() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (en) "en-US" else "ar-EG")
        try { dictation.launch(i) } catch (e: Throwable) { android.widget.Toast.makeText(ctx, if (en) "Speech recognition not available" else "التعرف على الصوت مش متاح", android.widget.Toast.LENGTH_SHORT).show() }
    }

    LaunchedEffect(id) {
        if (placeOn(ctx) && e0.place.isBlank() && e0.body.isBlank()) {
            val granted = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (granted) resolvePlace(ctx, id, en) { mrev++ }
            else if (!prefs(ctx).getBoolean("place_asked", false)) { prefs(ctx).edit().putBoolean("place_asked", true).apply(); locPerm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)) }
        }
    }
    LaunchedEffect(id) { val pm = pendingMediaId; if (pm != null) { pendingMediaId = null; viewer = store.media(id).firstOrNull { it.id == pm } } }
    val bg = BgBrush
    val hz = remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize().background(bg).statusBarsPadding().imePadding().navigationBarsPadding().padding(horizontal = ScreenPad)) {
    Column(Modifier.fillMaxSize().dev_haze(hz)) {
        GlassCard(Modifier.fillMaxWidth().padding(top = 8.dp), RoundedCornerShape(20.dp)) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Ink) }
                Row(Modifier.weight(1f).clickable { jMenu = true }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Color(j?.color ?: 0xFF8E7BFFL)))
                    Spacer(Modifier.width(8.dp))
                    T(j?.name ?: "", 16, true, maxLines = 1)
                    DropdownMenu(jMenu, { jMenu = false }, containerColor = Panel, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
                        journals.forEach { jj -> DropdownMenuItem(text = { T(jj.name, 15) }, onClick = { jid = jj.id; store.setJournal(id, jj.id); jMenu = false }) }
                    }
                }
                IconButton({ save(); store.entry(id)?.let { Transfer.sharePdf(ctx, "", listOf(it), en, (if (title.isBlank()) "entry" else title) + "-" + id) } }) { Icon(Icons.Filled.Share, null, tint = Ink) }
                IconButton({ fav = !fav; store.setFav(id, fav) }) { Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, null, tint = if (fav) Color(0xFFF2B33D) else Ink) }
                IconButton({ store.setDeleted(id, true); onClose() }) { Icon(Icons.Filled.Delete, null, tint = Ink) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().clickable {
            val ldt = java.time.Instant.ofEpochMilli(created).atZone(ZoneId.systemDefault()).toLocalDateTime()
            DatePickerDialog(ctx, { _, y, m, d ->
                TimePickerDialog(ctx, { _, hh, mm ->
                    created = LocalDateTime.of(y, m + 1, d, hh, mm).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); store.setCreated(id, created)
                }, ldt.hour, ldt.minute, false).show()
            }, ldt.year, ldt.monthValue - 1, ldt.dayOfMonth).show()
        }, horizontalAlignment = Alignment.CenterHorizontally) {
            T(dateStr(toDate(created), en), 15, true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            val plc = remember(mrev, dataRev) { store.entry(id)?.place ?: "" }
            if (plc.isNotBlank()) T("📍 " + plc, 12, color = InkDim, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            T(timeStr(created, en), 12, color = InkDim, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 120.dp)) {
                Box(Modifier.fillMaxWidth()) {
                    if (title.isEmpty()) T(if (en) "Title" else "العنوان", 24, true, InkDim, Modifier.fillMaxWidth())
                    BasicTextField(title, { title = it; save() },
                        textStyle = TextStyle(color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = Plex, textDirection = TextDirection.Content, textAlign = TextAlign.Start, lineHeight = 34.sp),
                        cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth())
                }
                if (tags.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { tg -> Box(Modifier.clip(RoundedCornerShape(50)).background(Soft).clickable { store.delTag(id, tg); mrev++ }.padding(horizontal = 10.dp, vertical = 5.dp)) { T("#$tg  ×", 12) } }
                    }
                }
                if (media.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        media.forEach { m ->
                            Box {
                                Thumb(m, 96.dp, Modifier.clickable { if (m.kind == "photo") viewer = m else openMedia(ctx, m) })
                                Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(22.dp).clip(CircleShape).background(Color(0x99000000)).clickable { store.delMedia(m.id); File(m.path).delete(); mrev++ }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().heightIn(min = 300.dp)) {
                if (tfv.text.isEmpty()) T(if (en) "Start writing..." else "ابدأ اكتب...", 17, false, InkDim, Modifier.fillMaxWidth())
                BasicTextField(tfv, { nv ->
                    if (nv.text == tfv.text) { if (nv.selection != tfv.selection) active.clear(); tfv = nv } else setText(nv, active.toMap())
                },
                    textStyle = TextStyle(color = Ink, fontSize = 17.sp, fontFamily = Plex, textDirection = TextDirection.Content, textAlign = TextAlign.Start),
                    cursorBrush = SolidColor(Accent),
                    visualTransformation = Rich.transform(spans),
                    onTextLayout = { layout = it },
                    modifier = Modifier.fillMaxWidth().fillMaxHeight().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = down.changes.firstOrNull() ?: continue
                                if (ch.pressed) continue
                                val up = ch
                                val dur = up.uptimeMillis - up.previousUptimeMillis
                                val lr = layout ?: continue
                                val off = lr.getOffsetForPosition(up.position)
                                val t = tfv.text
                                if (off < t.length) {
                                    val ls = Rich.lineStart(t, off)
                                    if (off - ls <= 1 && ls < t.length && (t[ls] == '☐' || t[ls] == '☑') && up.position.x >= 0) {
                                        val box = lr.getBoundingBox(ls)
                                        if (kotlin.math.abs(up.position.x - box.center.x) < 70f && kotlin.math.abs(up.position.y - box.center.y) < 50f) {
                                            push(); replace(ls, ls + 1, if (t[ls] == '☐') "☑" else "☐", tfv.selection); save()
                                        }
                                    }
                                }
                            }
                        }
                    },
                    )
                }
            }
        }
    }
        if (qOpen) QuestionsCard(hz, tfv.text, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = BarSideMargin, end = BarSideMargin, bottom = BarBottomMargin + BarHeight + 12.dp)) { q -> val pre = if (tfv.text.isEmpty() || tfv.text.endsWith("\n")) "" else "\n"; insertAtCaret(pre + q + "\n"); qOpen = false }
        // toolbars
        GlassBar(hz, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = BarBottomMargin).heightIn(min = BarHeight), BarShape) {
            Column(Modifier.heightIn(min = BarHeight).padding(vertical = 4.dp, horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
                if (!tfv.selection.collapsed || active.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                    FBtn(Icons.Filled.FormatBold, isOn("b")) { inline("b") }
                    FBtn(Icons.Filled.FormatItalic, isOn("i")) { inline("i") }
                    FBtn(Icons.Filled.FormatUnderlined, isOn("u")) { inline("u") }
                    FBtn(Icons.Filled.FormatStrikethrough, isOn("s")) { inline("s") }
                    FBtn(Icons.Filled.Highlight, isOn("h")) { inline("h") }
                    FBtn(Icons.Filled.Code, isOn("c")) { inline("c") }
                    FBtn(Icons.Filled.Link, isOn("l"), enabled = !tfv.selection.collapsed) { if (isOn("l")) { spans = Rich.cut(spans, "l", tfv.selection.min, tfv.selection.max); save() } else linkDlg = true }
                }
                if (showFmt) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                    Box { FBtn(Icons.Filled.Title) { headMenu = true }
                        DropdownMenu(headMenu, { headMenu = false }, containerColor = Panel, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
                            val names = if (en) listOf("Title", "Subtitle", "Heading", "Subheading", "Section", "Subsection") else listOf("عنوان رئيسي", "عنوان فرعي", "عنوان", "عنوان صغير", "قسم", "قسم فرعي")
                            HEADS.forEachIndexed { i, h -> DropdownMenuItem(text = { T(names[i], (HEAD_SIZE[h]!! - 6).coerceAtLeast(14), true) }, onClick = { head(h); headMenu = false }) }
                            DropdownMenuItem(text = { T(if (en) "Body" else "نص عادي", 15) }, onClick = { body(); headMenu = false })
                        } }
                    FBtn(Icons.Filled.CheckBox) { listify("c") }
                    FBtn(Icons.Filled.FormatListBulleted) { listify("b") }
                    FBtn(Icons.Filled.FormatListNumbered) { listify("n") }
                    FBtn(Icons.Filled.FormatQuote) { listify("q") }
                    FBtn(Icons.Filled.DataObject) { codeBlock() }
                    FBtn(Icons.Filled.HorizontalRule) { rule() }
                    FBtn(Icons.Filled.FormatIndentIncrease) { indent(false) }
                    FBtn(Icons.Filled.FormatIndentDecrease) { indent(true) }
                }
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box { FBtn(Icons.Filled.Add) { attachMenu = true }
                        DropdownMenu(attachMenu, { attachMenu = false }, containerColor = barTint().copy(alpha = 0.96f), shape = BarShape.let { RoundedCornerShape(28.dp) }, tonalElevation = 0.dp, shadowElevation = 0.dp, border = BorderStroke(1.dp, GlassStroke)) {
                            @Composable fun item(txt: String, ic: ImageVector, f: () -> Unit) = DropdownMenuItem(text = { T(txt, 15) }, leadingIcon = { Icon(ic, null, tint = Ink) }, onClick = { attachMenu = false; f() })
                            item(if (en) "Photo / Video" else "صورة / فيديو", Icons.Filled.Image) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                            item(if (en) "File / PDF" else "ملف / PDF", Icons.Filled.AttachFile) { filePicker.launch(arrayOf("*/*")) }
                            item(if (en) "Audio recording" else "تسجيل صوتي", Icons.Filled.Mic) {
                                if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) audioDlg = true else audioPerm.launch(Manifest.permission.RECORD_AUDIO) }
                            item(if (en) "Dictation" else "إملاء صوتي", Icons.Filled.KeyboardVoice) { startDictation() }
                            item(if (en) "Tag" else "وسم", Icons.Filled.LocalOffer) { tagDlg = true }
                            item(if (en) "Location" else "الموقع", Icons.Filled.LocationOn) { locPerm.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }
                            item(if (en) "Template" else "قالب", Icons.Filled.Description) { tplDlg = true }
                            item(if (en) "Thabat" else "ثبات", Icons.Filled.Autorenew) { thabatDlg = true }
                        } }
                    FBtn(Icons.Filled.TextFields, showFmt) { showFmt = !showFmt }
                    FBtn(Icons.Filled.Undo, enabled = undo.isNotEmpty()) { doUndo() }
                    FBtn(Icons.Filled.Redo, enabled = redo.isNotEmpty()) { doRedo() }
                    FBtn(Icons.Filled.QuestionMark, qOpen) { qOpen = !qOpen }
                    Spacer(Modifier.weight(1f))
                    FBtn(Icons.Filled.KeyboardHide) { focus.clearFocus(); kb?.hide() }
                }
            }
        }
    }
    if (thabatDlg) {
        val hs = remember { loadHabits(ctx) }
        AlertDialog(onDismissRequest = { thabatDlg = false }, containerColor = Panel, title = { T(if (en) "Thabat: add habit progress" else "ثبات: أضف تقدم عادة", 18, true) },
            text = { Column { if (hs.isEmpty()) T(if (en) "No habits yet. Add one from the Thabat tab." else "مفيش عادات لسه. ضيف عادة من تاب ثبات.", 14, color = InkDim); hs.forEach { h -> T(h.name, 17, true, modifier = Modifier.fillMaxWidth().clickable { insertAtCaret((if (tfv.text.isEmpty() || tfv.text.endsWith("\n")) "" else "\n") + habitSnapshot(h, en) + "\n"); thabatDlg = false }.padding(vertical = 10.dp)) } } },
            confirmButton = { TextButton({ thabatDlg = false }) { T(if (en) "Close" else "إغلاق", 15, color = InkDim) } })
    }
    if (linkDlg) {
        var url by remember { mutableStateOf("https://") }
        AlertDialog(onDismissRequest = { linkDlg = false }, containerColor = Panel,
            title = { T(if (en) "Link" else "رابط", 18, true) },
            text = { BasicTextField(url, { url = it }, textStyle = TextStyle(color = Ink, fontSize = 16.sp, fontFamily = Plex, textDirection = TextDirection.Ltr), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp)) },
            confirmButton = { TextButton({ push(); spans = Rich.merge(spans + Sp("l", tfv.selection.min, tfv.selection.max, url)); save(); linkDlg = false }) { T(if (en) "OK" else "تمام", 15, true, Accent) } },
            dismissButton = { TextButton({ linkDlg = false }) { T(if (en) "Cancel" else "إلغاء", 15, color = InkDim) } })
    }
    if (tagDlg) {
        var tg by remember { mutableStateOf("") }
        val all = remember { store.tags(null) }
        AlertDialog(onDismissRequest = { tagDlg = false }, containerColor = Panel,
            title = { T(if (en) "Add tag" else "إضافة وسم", 18, true) },
            text = { Column {
                BasicTextField(tg, { tg = it }, textStyle = TextStyle(color = Ink, fontSize = 16.sp, fontFamily = Plex, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth().background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    all.filter { it !in tags }.forEach { x -> Box(Modifier.clip(RoundedCornerShape(50)).background(GlassFill).clickable { store.addTag(id, x); mrev++; tagDlg = false }.padding(horizontal = 10.dp, vertical = 5.dp)) { T("#$x", 12) } }
                }
            } },
            confirmButton = { TextButton({ val x = tg.trim().removePrefix("#"); if (x.isNotEmpty()) { store.addTag(id, x); mrev++ }; tagDlg = false }) { T(if (en) "Add" else "إضافة", 15, true, Accent) } },
            dismissButton = { TextButton({ tagDlg = false }) { T(if (en) "Cancel" else "إلغاء", 15, color = InkDim) } })
    }
    if (tplDlg) {
        AlertDialog(onDismissRequest = { tplDlg = false }, containerColor = Panel,
            title = { T(if (en) "Templates" else "القوالب", 18, true) },
            text = { Column { (if (en) templatesEn else templatesAr).forEach { (n, body) -> T(n, 16, modifier = Modifier.fillMaxWidth().clickable { insertAtCaret(body); tplDlg = false }.padding(vertical = 12.dp)) } } },
            confirmButton = {}, dismissButton = { TextButton({ tplDlg = false }) { T(if (en) "Close" else "إغلاق", 15, color = InkDim) } })
    }
    if (audioDlg) AudioDialog(id, en, { audioDlg = false }) { mrev++ }
    val vm = viewer
    if (vm != null) {
        val bmp by produceState<android.graphics.Bitmap?>(null, vm.path) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodeThumb(vm.path, "photo", 1600) } }
        Box(Modifier.fillMaxSize().background(Color(0xF2000000)).clickable { viewer = null }, contentAlignment = Alignment.Center) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
        }
    }
}

@Composable
fun AudioDialog(entryId: Long, en: Boolean, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val ctx = LocalContext.current
    var rec by remember { mutableStateOf<MediaRecorder?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    fun stop(save: Boolean) {
        try { rec?.stop() } catch (e: Throwable) {}
        try { rec?.release() } catch (e: Throwable) {}
        rec = null
        val f = file
        if (f != null) { if (save && f.length() > 0) { store.addMedia(entryId, f.absolutePath, "audio", f.name); onSaved() } else f.delete() }
        file = null
    }
    DisposableEffect(Unit) { onDispose { if (rec != null) stop(false) } }
    AlertDialog(onDismissRequest = { stop(false); onDismiss() }, containerColor = Panel,
        title = { T(if (en) "Audio recording" else "تسجيل صوتي", 18, true) },
        text = { T(if (rec == null) (if (en) "Tap Record to start." else "اضغط تسجيل للبدء.") else (if (en) "Recording..." else "بيسجل..."), 15) },
        confirmButton = {
            TextButton({
                if (rec == null) {
                    val dir = File(ctx.filesDir, "media"); dir.mkdirs()
                    val f = File(dir, "${System.currentTimeMillis()}_recording.m4a")
                    val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
                    try {
                        r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        r.setOutputFile(f.absolutePath); r.prepare(); r.start(); rec = r; file = f
                    } catch (e: Throwable) { r.release(); android.widget.Toast.makeText(ctx, "Recording failed", android.widget.Toast.LENGTH_SHORT).show() }
                } else { stop(true); onDismiss() }
            }) { T(if (rec == null) (if (en) "Record" else "تسجيل") else (if (en) "Stop & save" else "إيقاف وحفظ"), 15, true, Accent) }
        },
        dismissButton = { TextButton({ stop(false); onDismiss() }) { T(if (en) "Cancel" else "إلغاء", 15, color = InkDim) } })
}
