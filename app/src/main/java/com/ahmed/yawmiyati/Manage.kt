package com.ahmed.yawmiyati

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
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

/** -1 closed, 0 journals tab, 1 tags tab. */
var manageOpen by mutableIntStateOf(-1)

fun defJid(ctx: android.content.Context, js: List<J>): Long { val id = prefs(ctx).getLong("default_journal", -1); return js.firstOrNull { it.id == id }?.id ?: js.first().id }
fun jArchived(ctx: android.content.Context, id: Long) = prefs(ctx).getStringSet("jarch", emptySet())!!.contains(id.toString())
fun tagColor(ctx: android.content.Context, tag: String): Color { val c = prefs(ctx).getLong("tagc_$tag", 0L); return if (c == 0L) Accent else Color(c) }

fun jDelete(j: J, moveTo: Long?, ar: String, en: String) {
    val origIds = store.journals().map { it.id }; val sort = origIds.indexOf(j.id)
    val act = store.entries(j.id, false).map { it.id }; val trashed = store.entries(j.id, true).map { it.id }
    val fallback = moveTo ?: origIds.first { it != j.id }
    if (moveTo != null) act.forEach { store.setJournal(it, moveTo) } else act.forEach { store.setDeleted(it, true) }
    trashed.forEach { store.setJournal(it, fallback) }
    store.deleteJournal(j.id)
    pushUndo(ar, en) {
        store.insJournal(j.id, j.name, j.color, sort.coerceAtLeast(0)); store.reorderJournals(origIds)
        (act + trashed).forEach { store.setJournal(it, j.id) }
        if (moveTo == null) act.forEach { store.setDeleted(it, false) }
        trashed.forEach { store.setDeleted(it, true) }
    }
    dataRev++
}
fun uRenameTag(old: String, new: String, ctx: android.content.Context) {
    val ids = store.entriesWithTag(old).toList(); val had = store.entriesWithTag(new)
    ids.forEach { store.delTag(it, old); store.addTag(it, new) }
    val p = prefs(ctx); val extra = p.getStringSet("tag_extra", emptySet())!!.toMutableSet(); val wasExtra = extra.remove(old); if (wasExtra) p.edit().putStringSet("tag_extra", extra).apply()
    pushUndo("تغيير اسم وسم", "Rename tag") { ids.filter { it !in had }.forEach { store.delTag(it, new) }; ids.forEach { store.addTag(it, old) }; if (wasExtra) { val e = prefs(ctx).getStringSet("tag_extra", emptySet())!!.toMutableSet(); e.add(old); prefs(ctx).edit().putStringSet("tag_extra", e).apply() } }
    dataRev++
}

@Composable
fun ManageScreen(en: Boolean, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    fun s(a: String, b: String) = if (en) b else a
    var tab by remember { mutableStateOf(if (manageOpen == 1) 1 else 0) }
    var ver by remember { mutableStateOf(0) }
    val dRev = dataRev
    val js = remember(ver, dRev) { store.journals() }
    val counts = remember(ver, dRev) { js.associate { it.id to store.entries(it.id, false).size } }
    var jMenu by remember { mutableStateOf<J?>(null) }
    var jEdit by remember { mutableStateOf<J?>(null) }
    var jDel by remember { mutableStateOf<J?>(null) }
    var jMerge by remember { mutableStateOf<J?>(null) }
    var newJ by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var tMenu by remember { mutableStateOf<String?>(null) }
    var tRen by remember { mutableStateOf<String?>(null) }
    var tCol by remember { mutableStateOf<String?>(null) }
    var tDel by remember { mutableStateOf<String?>(null) }
    var newT by remember { mutableStateOf("") }
    fun bump() { ver++; onChanged() }
    BackHandlerCompat { manageOpen = -1 }
    @Composable fun field(v: String, hint: String, m: Modifier = Modifier.fillMaxWidth(), set: (String) -> Unit) = BasicTextField(v, set, textStyle = TextStyle(color = Ink, fontSize = 16.sp, fontFamily = Plex, textDirection = TextDirection.Content), cursorBrush = SolidColor(Accent), singleLine = true,
        modifier = m.background(GlassFill, RoundedCornerShape(12.dp)).padding(12.dp), decorationBox = { inner -> Box { if (v.isEmpty()) T(hint, 15, color = InkDim); inner() } })
    @Composable fun pill(l: String, on: Boolean, m: Modifier = Modifier, f: () -> Unit) = Box(m.clip(RoundedCornerShape(50)).background(if (on) Accent else GlassFill).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(50)).clickable(onClick = f).padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) { T(l, 14, true, if (on) OnAccent else InkDim) }
    Column(Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().navigationBarsPadding().padding(horizontal = ScreenPad)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            IconButton({ manageOpen = -1 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Ink) }
            T(s("إدارة الدفاتر والوسوم", "Manage journals & tags"), 24, true, modifier = Modifier.weight(1f), maxLines = 1)
            if (Undo.stack.isNotEmpty()) IconButton({ doUndo(); bump() }) { Icon(Icons.AutoMirrored.Filled.Undo, null, tint = Accent) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pill(s("الدفاتر", "Journals"), tab == 0, Modifier.weight(1f)) { tab = 0 }
            pill(s("الوسوم", "Tags"), tab == 1, Modifier.weight(1f)) { tab = 1 }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (tab == 0) {
                val defId = defJid(ctx, js)
                js.forEachIndexed { i, j ->
                    val arch = jArchived(ctx, j.id)
                    GlassCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { jMenu = j }.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(Color(j.color)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                                TU(j.name, 18, true, maxLines = 1)
                                T((if (en) "${counts[j.id] ?: 0} entries" else arabicDigits((counts[j.id] ?: 0).toString()) + " مدخل") + (if (j.id == defId) s(" · الافتراضي", " · default") else "") + (if (arch) s(" · مؤرشف", " · archived") else ""), 12, color = InkDim)
                            }
                            IconButton({ if (i > 0) { val l = js.map { it.id }.toMutableList(); l.add(i - 1, l.removeAt(i)); store.reorderJournals(l); bump() } }, Modifier.size(38.dp)) { Icon(Icons.Filled.KeyboardArrowUp, null, tint = if (i > 0) Ink else InkDim) }
                            IconButton({ if (i < js.size - 1) { val l = js.map { it.id }.toMutableList(); l.add(i + 1, l.removeAt(i)); store.reorderJournals(l); bump() } }, Modifier.size(38.dp)) { Icon(Icons.Filled.KeyboardArrowDown, null, tint = if (i < js.size - 1) Ink else InkDim) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Accent).clickable { newJ = true }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) { T(s("+ دفتر جديد", "+ New journal"), 16, true, OnAccent) }
                T(s("اضغط على الدفتر للتعديل والدمج والأرشفة والحذف. الأسهم بتغيّر الترتيب.", "Tap a journal to edit, merge, archive or delete. Arrows change the order."), 12, color = InkDim, modifier = Modifier.padding(top = 12.dp, bottom = 24.dp))
            } else {
                val extra = prefs(ctx).getStringSet("tag_extra", emptySet())!!
                val all = remember(ver, dRev) { (store.tags(null) + extra).distinct().sorted() }
                field(q, s("ابحث في الوسوم", "Search tags")) { q = it }
                Spacer(Modifier.height(8.dp))
                all.filter { q.isBlank() || it.contains(q.trim(), true) }.forEach { tg ->
                    val n = remember(ver, dRev, tg) { store.entriesWithTag(tg).size }
                    GlassCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { tMenu = tg }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(tagColor(ctx, tg)))
                            Spacer(Modifier.width(12.dp))
                            TU("#$tg", 17, true, modifier = Modifier.weight(1f).padding(end = 8.dp), maxLines = 1)
                            T(if (en) "$n" else arabicDigits(n.toString()), 14, true, Accent)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    field(newT, s("اسم وسم جديد", "New tag name"), Modifier.weight(1f)) { newT = it }
                    Spacer(Modifier.width(8.dp))
                    pill(s("إضافة", "Add"), true) { val n = newT.trim().trimStart('#'); if (n.isNotBlank()) { val e = prefs(ctx).getStringSet("tag_extra", emptySet())!!.toMutableSet(); e.add(n); prefs(ctx).edit().putStringSet("tag_extra", e).apply(); newT = ""; bump() } }
                }
                T(s("الوسم الجديد بيظهر هنا، وتضيفه لمدخل من المحرر بنفس الاسم.", "A new tag shows here; attach it to an entry from the editor with the same name."), 12, color = InkDim, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
            }
        }
    }
    // journal actions
    jMenu?.let { j ->
        val arch = jArchived(ctx, j.id)
        ActionSheet(j.name, listOf(
            Act(s("تعديل (الاسم واللون والوصف)", "Edit (name, color, description)")) { jEdit = j },
            Act(s("اجعله الدفتر الافتراضي", "Set as default journal")) { prefs(ctx).edit().putLong("default_journal", j.id).apply(); bump() },
            Act(if (arch) s("إلغاء الأرشفة", "Unarchive") else s("أرشفة (يختفي من القائمة الجانبية)", "Archive (hide from the side panel)")) {
                val old = prefs(ctx).getStringSet("jarch", emptySet())!!.toSet(); val n = old.toMutableSet(); if (arch) n.remove(j.id.toString()) else n.add(j.id.toString())
                prefs(ctx).edit().putStringSet("jarch", n).apply(); pushUndo("أرشفة دفتر", "Archive journal") { prefs(ctx).edit().putStringSet("jarch", old).apply() }; bump() },
            Act(s("دمج في دفتر تاني", "Merge into another journal")) { if (js.size > 1) jMerge = j },
            Act(s("حذف", "Delete"), true) { if (js.size > 1) jDel = j })) { jMenu = null }
    }
    jEdit?.let { j -> JournalDialog(j, js, en, { jEdit = null }) { bump(); concealRev++ } }
    if (newJ) NewJournalDialog(en, { newJ = false }) { n, c -> store.addJournal(n, c); newJ = false; bump() }
    jMerge?.let { j ->
        AlertDialog(onDismissRequest = { jMerge = null }, containerColor = Panel, shape = RoundedCornerShape(26.dp), title = { T(s("دمج \"${j.name}\" في...", "Merge \"${j.name}\" into..."), 17, true) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { T(s("كل مدخلات الدفتر هتنتقل، والدفتر ده هيتشال. تقدر تتراجع.", "All its entries move over and this journal is removed. You can undo."), 13, color = InkDim); js.filter { it.id != j.id }.forEach { t -> T(t.name, 16, modifier = Modifier.fillMaxWidth().clickable { jMerge = null; jDelete(j, t.id, "دمج دفاتر", "Merge journals"); bump() }.padding(vertical = 12.dp)) } } },
            confirmButton = {}, dismissButton = { TextButton({ jMerge = null }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
    }
    jDel?.let { j ->
        var moveTo by remember(j.id) { mutableStateOf<Long?>(js.first { it.id != j.id }.id) }
        AlertDialog(onDismissRequest = { jDel = null }, containerColor = Panel, shape = RoundedCornerShape(26.dp), title = { T(s("حذف \"${j.name}\"؟", "Delete \"${j.name}\"?"), 17, true) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                T(s("إيه اللي يحصل لمدخلات الدفتر (${arabicDigits((counts[j.id] ?: 0).toString())})؟", "What happens to its ${counts[j.id] ?: 0} entries?"), 14, color = InkDim)
                Spacer(Modifier.height(8.dp))
                js.filter { it.id != j.id }.forEach { t -> Row(Modifier.fillMaxWidth().clickable { moveTo = t.id }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(moveTo == t.id, { moveTo = t.id }, colors = RadioButtonDefaults.colors(selectedColor = Accent)); T(s("انقلها إلى ", "Move to ") + t.name, 15) } }
                Row(Modifier.fillMaxWidth().clickable { moveTo = null }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(moveTo == null, { moveTo = null }, colors = RadioButtonDefaults.colors(selectedColor = DANGER)); T(s("احذفها كمان (تروح المهملات)", "Delete them too (go to Trash)"), 15, color = DANGER) }
                T(s("تقدر تتراجع بعد الحذف.", "You can undo after deleting."), 12, color = InkDim)
            } },
            confirmButton = { TextButton({ val m = moveTo; jDel = null; jDelete(j, m, "حذف دفتر", "Delete journal"); if (prefs(ctx).getLong("default_journal", -1) == j.id) prefs(ctx).edit().remove("default_journal").apply(); bump() }) { T(s("حذف", "Delete"), 15, true, DANGER) } },
            dismissButton = { TextButton({ jDel = null }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
    }
    // tag actions
    tMenu?.let { tg -> ActionSheet("#$tg", listOf(
        Act(s("تغيير الاسم / دمج في وسم تاني", "Rename / merge into another tag")) { tRen = tg },
        Act(s("تغيير اللون", "Change color")) { tCol = tg },
        Act(s("حذف من كل المدخلات", "Delete from all entries"), true) { tDel = tg }), { tMenu = null }) }
    tRen?.let { tg ->
        var nn by remember(tg) { mutableStateOf(tg) }
        AlertDialog(onDismissRequest = { tRen = null }, containerColor = Panel, shape = RoundedCornerShape(26.dp), title = { T(s("اسم الوسم", "Tag name"), 17, true) },
            text = { Column { field(nn, tg) { nn = it }; T(s("لو الاسم موجود قبل كده، الوسمين هيتدمجوا.", "If the name already exists, the two tags merge."), 12, color = InkDim, modifier = Modifier.padding(top = 8.dp)) } },
            confirmButton = { TextButton({ val n = nn.trim().trimStart('#'); tRen = null; if (n.isNotBlank() && n != tg) { val c = prefs(ctx).getLong("tagc_$tg", 0L); uRenameTag(tg, n, ctx); if (c != 0L && prefs(ctx).getLong("tagc_$n", 0L) == 0L) prefs(ctx).edit().putLong("tagc_$n", c).apply(); bump() } }) { T(s("حفظ", "Save"), 15, true, Accent) } },
            dismissButton = { TextButton({ tRen = null }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } })
    }
    tCol?.let { tg -> AlertDialog(onDismissRequest = { tCol = null }, containerColor = Panel, shape = RoundedCornerShape(26.dp), title = { T(s("لون الوسم", "Tag color"), 17, true) },
        text = { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { (listOf(0xFF7FD8C6L) + palette).distinct().forEach { c -> Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)).clickable { val old = prefs(ctx).getLong("tagc_$tg", 0L); prefs(ctx).edit().putLong("tagc_$tg", c).apply(); pushUndo("لون وسم", "Tag color") { prefs(ctx).edit().putLong("tagc_$tg", old).apply() }; tCol = null; bump() }) } } },
        confirmButton = {}, dismissButton = { TextButton({ tCol = null }) { T(s("إلغاء", "Cancel"), 15, color = InkDim) } }) }
    tDel?.let { tg -> ConfirmDlg(s("حذف #$tg؟", "Delete #$tg?"), s("هيتشال من كل المدخلات وتقدر تتراجع.", "It is removed from every entry. You can undo."), en, s("حذف", "Delete"), { tDel = null }) {
        uRemoveTag(tg); val e = prefs(ctx).getStringSet("tag_extra", emptySet())!!.toMutableSet(); if (e.remove(tg)) prefs(ctx).edit().putStringSet("tag_extra", e).apply(); bump() } }
}
