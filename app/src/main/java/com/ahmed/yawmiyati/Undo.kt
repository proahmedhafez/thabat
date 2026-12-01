package com.ahmed.yawmiyati

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class UndoItem(val ar: String, val en: String, val undo: () -> Unit)
object Undo {
    val stack = mutableStateListOf<UndoItem>()
    var last by mutableStateOf<UndoItem?>(null)
    var tick by mutableLongStateOf(0L)
}
var selActive by mutableStateOf(false)
val DANGER = Color(0xFFD05A5A)

fun pushUndo(ar: String, en: String, f: () -> Unit) {
    val it = UndoItem(ar, en, f); Undo.stack.add(it); if (Undo.stack.size > 40) Undo.stack.removeAt(0)
    Undo.last = it; Undo.tick = System.currentTimeMillis()
}
fun doUndo() {
    val it = Undo.stack.removeLastOrNull() ?: return
    try { it.undo() } catch (e: Throwable) {}
    Undo.last = null; dataRev++
}
/** Undo for data kept in preferences (reminders, habits): restores the raw stored value. */
fun pushPrefUndo(c: android.content.Context, key: String, old: String?, ar: String, en: String) {
    val ctx = c.applicationContext
    pushUndo(ar, en) {
        val e = prefs(ctx).edit(); if (old == null) e.remove(key) else e.putString(key, old); e.apply()
        scheduleAllRems(ctx); scheduleMilestones(ctx); updateWidgets(ctx)
    }
}

// entry actions, each one undoable
fun uArchive(ids: List<Long>, archive: Boolean) {
    val old = ids.associateWith { store.entry(it)?.archived ?: false }
    ids.forEach { store.setArchived(it, archive) }
    pushUndo(if (archive) "أرشفة" else "إلغاء الأرشفة", if (archive) "Archive" else "Unarchive") { old.forEach { (i, a) -> store.setArchived(i, a) } }
    dataRev++
}
fun uFav(e: E) { val o = e.fav; store.setFav(e.id, !o); pushUndo("المفضلة", "Favorite") { store.setFav(e.id, o) }; dataRev++ }
fun uTrash(ids: List<Long>, trash: Boolean) {
    ids.forEach { store.setDeleted(it, trash) }
    pushUndo(if (trash) "حذف" else "استرجاع", if (trash) "Delete" else "Restore") { ids.forEach { store.setDeleted(it, !trash) } }
    dataRev++
}
fun uMove(ids: List<Long>, jid: Long) {
    val old = ids.associateWith { store.entry(it)?.journalId ?: jid }
    ids.forEach { store.setJournal(it, jid) }
    pushUndo("نقل", "Move") { old.forEach { (i, j) -> store.setJournal(i, j) } }
    dataRev++
}
fun uDate(e: E, ms: Long) { val o = e.created; store.setCreated(e.id, ms); pushUndo("تغيير التاريخ", "Change date") { store.setCreated(e.id, o) }; dataRev++ }
fun uRename(ids: List<Long>, title: String) {
    val old = ids.mapNotNull { id -> store.entry(id)?.let { id to it } }
    old.forEach { (id, e) -> store.updateEntry(id, title, e.body, e.spans) }
    pushUndo("تغيير العنوان", "Rename") { old.forEach { (id, e) -> store.updateEntry(id, e.title, e.body, e.spans) } }
    dataRev++
}
fun uRemoveTag(tag: String) {
    val ids = store.entriesWithTag(tag).toList()
    ids.forEach { store.delTag(it, tag) }
    pushUndo("حذف وسم", "Remove tag") { ids.forEach { store.addTag(it, tag) } }
    dataRev++
}

@Composable
fun UndoSnack(en: Boolean, modifier: Modifier = Modifier) {
    val l = Undo.last; val t = Undo.tick
    LaunchedEffect(t) { delay(5000); if (Undo.tick == t) Undo.last = null }
    if (l != null) Row(modifier.clip(RoundedCornerShape(50)).background(Panel).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(50)).clickable { doUndo() }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        T(if (en) l.en else l.ar, 14, color = Ink); Spacer(Modifier.width(16.dp)); T(if (en) "Undo" else "تراجع", 14, true, Accent)
    }
}

/** Rounded dark glass action list used by every long-press menu. Items: label, danger?, action. */
class Act(val label: String, val danger: Boolean = false, val run: () -> Unit)
@Composable
fun ActionSheet(title: String, acts: List<Act>, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, shape = RoundedCornerShape(26.dp), title = { TU(title, 16, true, maxLines = 1) },
        text = { Column { acts.forEach { a -> T(a.label, 16, color = if (a.danger) DANGER else Ink, modifier = Modifier.fillMaxWidth().clickable { onDismiss(); a.run() }.padding(vertical = 12.dp)) } } }, confirmButton = {})
}
@Composable
fun ConfirmDlg(title: String, body: String, en: Boolean, okLabel: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, shape = RoundedCornerShape(26.dp), title = { T(title, 18, true) }, text = { T(body, 14, color = InkDim) },
        confirmButton = { TextButton({ onDismiss(); onOk() }) { T(okLabel, 15, true, DANGER) } },
        dismissButton = { TextButton(onDismiss) { T(if (en) "Cancel" else "إلغاء", 15, color = InkDim) } })
}

@Composable
fun EntrySheet(e: E, en: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) {
    fun s(a: String, b: String) = if (en) b else a
    ActionSheet(e.title.ifBlank { e.body.lines().firstOrNull { it.isNotBlank() } ?: "" }.take(40), listOf(
        Act(s("فتح", "Open")) { onOpen() },
        Act(if (e.archived) s("إلغاء الأرشفة", "Unarchive") else s("أرشفة", "Archive")) { uArchive(listOf(e.id), !e.archived) },
        Act(if (e.fav) s("شيل من المفضلة", "Remove favorite") else s("مفضلة", "Favorite")) { uFav(e) },
        Act(s("حذف", "Delete"), true) { uTrash(listOf(e.id), true) }), onDismiss)
}
