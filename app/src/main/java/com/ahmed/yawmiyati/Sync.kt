package com.ahmed.yawmiyati

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import org.json.JSONArray
import org.json.JSONObject

object SyncState {
    var st by mutableStateOf("idle") // idle, syncing, ok, offline, waitwifi, needsignin, failed
    var last by mutableLongStateOf(0L)
    var err by mutableStateOf("")
    var startedAt = 0L
}

/** Marks the moment of the last local change; the app syncs 60 s after the last one. */
object Sync {
    var dirtyAt = 0L
    fun dirty() { dirtyAt = System.currentTimeMillis() }
    fun clearDirty() { dirtyAt = 0L }
}

private val NO_SYNC = setOf("pin", "bio", "last_backup", "last_sync", "place_asked", "locked")
private fun syncable(k: String) = k !in NO_SYNC && !k.startsWith("pend_") && !k.startsWith("last_") && !k.startsWith("sync_") && k != "device_id"

fun settingsJson(ctx: Context): String {
    val o = JSONObject()
    for ((k, v) in prefs(ctx).all) {
        if (!syncable(k)) continue
        val a = when (v) { is Boolean -> JSONArray().put("b").put(v); is Int -> JSONArray().put("i").put(v); is Long -> JSONArray().put("l").put(v); is Float -> JSONArray().put("f").put(v.toDouble()); is String -> JSONArray().put("s").put(v); else -> null }
        if (a != null) o.put(k, a)
    }
    return o.toString()
}

fun applySettings(ctx: Context, json: String) {
    val o = JSONObject(json); val e = prefs(ctx).edit()
    for (k in o.keys()) {
        if (!syncable(k)) continue
        val a = o.getJSONArray(k)
        when (a.getString(0)) { "b" -> e.putBoolean(k, a.getBoolean(1)); "i" -> e.putInt(k, a.getInt(1)); "l" -> e.putLong(k, a.getLong(1)); "f" -> e.putFloat(k, a.getDouble(1).toFloat()); "s" -> e.putString(k, a.getString(1)) }
    }
    e.commit()
}

fun autoSyncOn(c: Context) = prefs(c).getBoolean("auto_sync", true)

/**
 * Merge sync (SYNC-SPEC v1): every entry travels on its own, both-sides edits are kept,
 * deletes are tombstones and nothing is removed without a safety copy.
 */
fun syncNow(ctx: Context, manual: Boolean = false) {
    val p = prefs(ctx)
    val nowMs = System.currentTimeMillis()
    if (SyncState.st == "syncing") {
        if (nowMs - SyncState.startedAt < 3 * 60_000L) return
        SyncInfo.lastError = "A previous sync hung for over 3 minutes and was dropped"      // never stay stuck on "Syncing..."
    }
    if (SyncState.last == 0L) SyncState.last = p.getLong("last_sync", 0L)
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = try { cm.getNetworkCapabilities(cm.activeNetwork) } catch (e: Throwable) { null }
    if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) { SyncState.st = "offline"; return }
    val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    if (!manual && p.getBoolean("sync_wifi_only", true) && !wifi) { SyncState.st = "waitwifi"; return }
    SyncState.st = "syncing"; SyncState.startedAt = nowMs
    val gen = nowMs
    val handler = android.os.Handler(android.os.Looper.getMainLooper())
    // watchdogs: Google's authorization step and the whole run must each finish, or the card shows an error instead of an endless spinner
    var gotAuth = false
    handler.postDelayed({ if (SyncState.st == "syncing" && SyncState.startedAt == gen && !gotAuth) { SyncState.st = "needsignin"; SyncInfo.lastError = "Google did not answer the sign-in request. Open Settings and tap \"Link Google Drive\"" } }, 25_000L)
    handler.postDelayed({ if (SyncState.st == "syncing" && SyncState.startedAt == gen) { SyncState.st = "failed"; SyncState.err = "timeout"; SyncInfo.lastError = "Sync took over 4 minutes and was stopped (slow network or very large media). It will retry." } }, 240_000L)
    val req = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE))).build()
    Identity.getAuthorizationClient(ctx).authorize(req)
        .addOnSuccessListener { res ->
            gotAuth = true
            if (SyncState.startedAt != gen) return@addOnSuccessListener
            val t = res.accessToken
            if (res.hasResolution() || t == null) { SyncState.st = "needsignin"; SyncInfo.lastError = "Google needs you to sign in again: tap Sync now"; return@addOnSuccessListener }
            Thread {
                try {
                    val app = ctx.applicationContext
                    val en = prefs(app).getBoolean("en", false)
                    val eng = MergeEngine(app, store, DriveRemote(t, prefs(ctx.applicationContext)), en)
                    val r = eng.run()
                    if (SyncState.startedAt != gen) return@Thread
                    SyncInfo.lastPushed = eng.pushedBytes
                    SyncInfo.lastPulled = eng.pulledBytes
                    SyncInfo.lastResult = r
                    val now = System.currentTimeMillis()
                    SyncInfo.lastError = if (r == "ok" || r == "idle" || r == "empty" || r == "busy") "" else (if (r == "restore-first") "Restore your Drive backup first" else "Sync did not finish ($r)")
                    when (r) {
                        "ok" -> { SyncState.last = now; SyncState.err = ""; SyncState.st = "ok"; Sync.clearDirty(); dataRev++ }
                        "idle", "empty" -> { SyncState.last = now; SyncState.err = ""; SyncState.st = "ok"; Sync.clearDirty() }
                        "busy" -> {
                            // another device holds the sync lease: not a failure, not a success, and nothing was written
                            SyncState.err = if (en) "Another device is syncing right now, will retry" else "جهاز تاني بيتزامن دلوقتي، هيحاول تاني"
                            SyncState.st = "busy"
                            handler.postDelayed({ if (SyncState.st == "busy") syncNow(ctx, manual) }, 20_000L + (Math.random() * 20_000L).toLong())
                        }
                        "restore-first" -> { SyncState.err = if (en) "Restore your Drive backup first" else "استرجع النسخة من درايف الأول"; SyncState.st = "failed" }
                        else -> { SyncState.err = if (en) "Will retry" else "هيحاول تاني"; SyncState.st = "failed" }
                    }
                } catch (e: Throwable) { SyncState.err = e.message ?: e.javaClass.simpleName; SyncState.st = "failed"; SyncInfo.lastError = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date()) + " " + SyncState.err }
            }.start()
        }
        .addOnCanceledListener { gotAuth = true; if (SyncState.startedAt == gen) { SyncState.st = "failed"; SyncInfo.lastError = "Google sign-in was cancelled" } }
        .addOnFailureListener { e -> gotAuth = true; SyncState.err = e.message ?: ""; SyncState.st = "failed"; SyncInfo.lastError = "Google sign-in: " + (e.message ?: e.javaClass.simpleName) }
}

fun syncOnLifecycle(ctx: Context, stop: Boolean) {
    val p = prefs(ctx)
    if (!autoSyncOn(ctx)) return
    val last = p.getLong("last_sync", 0L)
    val age = System.currentTimeMillis() - last
    if (stop) { if (age > 20 * 60_000L) syncNow(ctx, false) }
    else if (age > 10 * 60_000L) syncNow(ctx, false)
}

/** Ticker while the app is open: 60 s after the last local change, and every 10 minutes. */
fun syncTick(ctx: Context) {
    if (!autoSyncOn(ctx) || SyncState.st == "syncing") return
    val now = System.currentTimeMillis()
    val last = prefs(ctx).getLong("last_sync", 0L)
    if (Sync.dirtyAt > 0 && now - Sync.dirtyAt > 60_000L && Sync.dirtyAt > last) { syncNow(ctx, false); return }
    if (now - last > 10 * 60_000L) syncNow(ctx, false)
}

@Composable
fun SyncIcon(sz: Int = 22) {
    val s = SyncState.st
    val rot by rememberInfiniteTransition(label = "sy").animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "r")
    val icon = when (s) { "syncing" -> Icons.Filled.Sync; "ok" -> Icons.Filled.CloudDone; "offline", "waitwifi", "busy" -> Icons.Filled.CloudQueue; "failed", "needsignin" -> Icons.Filled.SyncProblem; else -> Icons.Filled.CloudQueue }
    val tint = when (s) { "failed", "needsignin" -> androidx.compose.ui.graphics.Color(0xFFD9534F); "ok", "syncing" -> Accent; else -> InkDim }
    Icon(icon, null, tint = tint, modifier = Modifier.size(sz.dp).then(if (s == "syncing") Modifier.rotate(rot) else Modifier))
}

fun syncText(en: Boolean): String {
    fun s(ar: String, e: String) = if (en) e else ar
    return when (SyncState.st) {
        "syncing" -> s("جاري المزامنة...", "Syncing...")
        "ok" -> s("تمت المزامنة", "Synced") + " " + timeStr(SyncState.last, en)
        "offline" -> s("مفيش نت. هتتزامن لما يرجع", "Offline. Will sync when back online")
        "waitwifi" -> s("مستني الواي فاي", "Waiting for Wi-Fi")
        "needsignin" -> s("محتاج تسجيل دخول جوجل: اضغط زامن الآن مرة", "Google sign-in needed: tap Sync now once")
        "busy" -> s("جهاز تاني بيتزامن دلوقتي، هيحاول تاني", "Another device is syncing right now, will retry")
        "failed" -> s("فشلت المزامنة", "Sync failed") + (if (SyncState.err.isNotEmpty()) " [" + SyncState.err.take(80) + "]" else "")
        else -> if (SyncState.last > 0) s("آخر مزامنة ", "Last sync ") + timeStr(SyncState.last, en) else s("لسه ما اتزامنش", "Not synced yet")
    }
}
