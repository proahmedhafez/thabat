package com.ahmed.yawmiyati

import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.ui.graphics.SolidColor
import java.time.Instant
import java.time.ZoneId
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

val Plex = FontFamily(Font(R.font.plex_regular, FontWeight.Normal), Font(R.font.plex_bold, FontWeight.Bold))
object Theme {
    var dark by mutableStateOf(true)      // target
    var t by mutableFloatStateOf(1f)      // animated 0 = light, 1 = dark
}
private fun mix(l: Color, d: Color) = androidx.compose.ui.graphics.lerp(l, d, Theme.t)
val GlassFill: Color get() = mix(Color(0xA6FFFFFF), Color(0x14FFFFFF))   // translucent card fill
val GlassStroke: Color get() = mix(Color(0xCCFFFFFF), Color(0x33FFFFFF))     // light rim
val Ink: Color get() = mix(Color(0xFF1A2A22), Color(0xFFF0F6F4))
val InkDim: Color get() = mix(Color(0xFF6E7870), Color(0xFF8CA0A0))
val Accent: Color get() = mix(Color(0xFF2E7D68), Color(0xFF7FD8C6))
val OnAccent: Color get() = mix(Color(0xFFFFFFFF), Color(0xFF0A141C))
val Soft: Color get() = mix(Color(0xFFD3E3D8), Color(0xFF24474C))
val Panel: Color get() = mix(Color(0xFFF7F5EE), Color(0xFF14212A))
val BgColor: Color get() = mix(Color(0xFFF3F1E8), Color(0xFF0A141C))
val BgBrush: Brush get() = Brush.linearGradient(
    listOf(mix(Color(0xFFD2E2D6), Color(0xFF124047)), BgColor, mix(Color(0xFFD0DCE8), Color(0xFF182C4C))),
    start = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f), end = androidx.compose.ui.geometry.Offset(0f, Float.POSITIVE_INFINITY))
fun setDark(ctx: android.content.Context, d: Boolean) { Theme.dark = d; prefs(ctx).edit().putBoolean("dark", d).commit() }

lateinit var store: Store

var navTarget by mutableStateOf("")

class MainActivity : androidx.fragment.app.FragmentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent); setIntent(intent)
        intent.getStringExtra("dest")?.let { navTarget = it }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(applicationContext)
        intent?.getStringExtra("dest")?.let { navTarget = it }
        ensureChannels(applicationContext)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 77)
        Theme.dark = prefs(this).getBoolean("dark", true); Theme.t = if (Theme.dark) 1f else 0f
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if (Theme.dark) 0xFF0A141C.toInt() else 0xFFF3F1E8.toInt()))
        enableEdgeToEdge()
        skipOnboardingForExisting(this)
        setContent {
            val pr = prefs(this)
            var en by remember { mutableStateOf(pr.getBoolean("en", false)) }
            var locked by remember { mutableStateOf(pr.getString("pin", null) != null) }
            var langChosen by remember { mutableStateOf(pr.getBoolean("lang_chosen", false)) }
            var tourDone by remember { mutableStateOf(pr.getBoolean("tour_done", false)) }
            var welcome by remember { mutableStateOf(shouldShowWelcome(this@MainActivity)) }
            DisposableEffect(Unit) {
                val ob = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP && pr.getString("pin", null) != null) locked = true; if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) syncOnLifecycle(applicationContext, true); if (ev == androidx.lifecycle.Lifecycle.Event.ON_START) syncOnLifecycle(applicationContext, false) }
                androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(ob)
                onDispose { androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.removeObserver(ob) }
            }
            remember { clock24 = pr.getBoolean("clock24", false) }
            LaunchedEffect(Unit) { scheduleEverything(applicationContext) }
            // 60 s after the last local change, and every 10 minutes while the app is open
            LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); try { syncTick(applicationContext) } catch (e: Throwable) {} } }
            val tState = androidx.compose.animation.core.animateFloatAsState(if (Theme.dark) 1f else 0f, androidx.compose.animation.core.tween(550, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "theme")
            val vw = androidx.compose.ui.platform.LocalView.current
            LaunchedEffect(Unit) { snapshotFlow { tState.value }.collect { Theme.t = it } }
            SideEffect {
                val c = androidx.core.view.WindowCompat.getInsetsController(window, vw)
                c.isAppearanceLightStatusBars = !Theme.dark; c.isAppearanceLightNavigationBars = !Theme.dark
            }
            CompositionLocalProvider(LocalLayoutDirection provides if (en) LayoutDirection.Ltr else LayoutDirection.Rtl) {
                when {
                    !langChosen -> LanguageScreen { isEn ->
                        en = isEn; pr.edit().putBoolean("en", isEn).putBoolean("lang_chosen", true).commit(); langChosen = true
                    }
                    !tourDone -> TourScreen(en) { pr.edit().putBoolean("tour_done", true).commit(); tourDone = true }
                    locked -> LockScreen(en) { locked = false }
                    welcome -> WelcomeScreen(en) { welcome = false }
                    else -> App(en) { en = !en; pr.edit().putBoolean("en", en).commit() }
                }
            }
        }
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(22.dp), content: @Composable () -> Unit) {
    Box(modifier.clip(shape).background(GlassFill).border(BorderStroke(1.dp, GlassStroke), shape)) { content() }
}

@Composable
fun T(text: String, size: Int = 15, bold: Boolean = false, color: Color = Ink, modifier: Modifier = Modifier, align: TextAlign? = null, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, fontSize = size.sp, fontFamily = Plex, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align ?: TextAlign.Start, maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = TextStyle(lineHeight = (size * 1.5).sp, textDirection = TextDirection.Content))


fun isRtlText(s: String): Boolean { for (ch in s) { if (ch.isLetter()) return Character.getDirectionality(ch).let { it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }; return false }
/** User-written text: direction and alignment follow the text itself, independent of the app language. */
@Composable
fun TU(text: String, size: Int = 15, bold: Boolean = false, color: Color = Ink, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    // The caller's modifier (weight, padding, click) stays OUTSIDE the direction override, so padding(end) and weight
    // resolve in the surrounding layout. Only the text itself flips direction, per its first strong character.
    val rtl = isRtlText(text)
    androidx.compose.foundation.layout.Box(modifier.fillMaxWidth()) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides (if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr)) {
            T(text, size, bold, color, Modifier.fillMaxWidth(), if (rtl) androidx.compose.ui.text.style.TextAlign.Right else androidx.compose.ui.text.style.TextAlign.Left, maxLines)
        }
    }
}
fun arabicDigits(s: String) = s.map { if (it in '0'..'9') ('٠' + (it - '0')) else it }.joinToString("")
val monthNames = listOf("يناير","فبراير","مارس","أبريل","مايو","يونيو","يوليو","أغسطس","سبتمبر","أكتوبر","نوفمبر","ديسمبر")
val dayNames = mapOf(DayOfWeek.SUNDAY to "الأحد", DayOfWeek.MONDAY to "الاثنين", DayOfWeek.TUESDAY to "الثلاثاء", DayOfWeek.WEDNESDAY to "الأربعاء", DayOfWeek.THURSDAY to "الخميس", DayOfWeek.FRIDAY to "الجمعة", DayOfWeek.SATURDAY to "السبت")
fun arabicDate(d: LocalDate) = "${dayNames[d.dayOfWeek]} ${arabicDigits(d.dayOfMonth.toString())} ${monthNames[d.monthValue - 1]} ${arabicDigits(d.year.toString())}"
