package com.ahmed.yawmiyati

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState

/** One horizontal margin for every screen, one gap between cards, one gap inside a card. */
val ScreenPad = 16.dp
val CardGap = 12.dp
val RowGap = 8.dp

private fun s(en: Boolean, ar: String, e: String) = if (en) e else ar

/** First launch, step 1: pick the language the app opens in. */
@Composable
fun LanguageScreen(onPick: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().navigationBarsPadding().padding(horizontal = ScreenPad * 1.5f),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(GlassFill).border(BorderStroke(1.dp, GlassStroke), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Translate, null, tint = Accent, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(24.dp))
        T("اختر اللغة  ·  Choose your language", 22, true, Ink, Modifier.fillMaxWidth(), TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        T("تقدر تغيّرها في أي وقت من الإعدادات  ·  You can change it later in Settings", 13, color = InkDim, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(32.dp))
        LangCard("العربية", "العربية", "ابدأ بالعربي", true) { onPick(false) }
        Spacer(Modifier.height(CardGap))
        LangCard("English", "English", "Start in English", false) { onPick(true) }
    }
}

@Composable
private fun LangCard(title: String, sub: String, cta: String, ar: Boolean, onPick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { onPick() }.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Soft), contentAlignment = Alignment.Center) {
                T(if (ar) "ع" else "A", 22, true, Accent)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                T(title, 19, true, Ink)
                T(cta, 13, color = InkDim, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(Icons.Filled.KeyboardArrowLeft, null, tint = InkDim)
        }
    }
}

private data class TourPage(val icon: androidx.compose.ui.graphics.vector.ImageVector, val arT: String, val enT: String, val arB: String, val enB: String)

private val tourPages = listOf(
    TourPage(Icons.Filled.EditNote, "كل يومياتك في مكان واحد", "All your journaling in one place",
        "اكتب بحرية، نظّم في دفاتر، أضف صور وصوت ووسوم، وكل حاجة بتتحفظ على جهازك.",
        "Write freely, organise into journals, add photos, audio and tags. Everything is saved on your device."),
    TourPage(Icons.Filled.Insights, "تقويم وإحصائيات وتذكيرات", "Calendar, stats and reminders",
        "شوف أيامك على التقويم، تابع عاداتك وأرقامك، وفكّرك تكتب في نفس الوقت كل يوم.",
        "See your days on a calendar, follow your habits and numbers, and get a reminder to write at the same time each day."),
    TourPage(Icons.Filled.CloudSync, "نسخة على درايف من غير ما تضيع حاجة", "A Drive copy that never loses a thing",
        "كل مذكرة بتترفع لوحدها. لو عدّلت على الموبايل والكمبيوتر، الاتنين بيتدمجوا والنسختين بتتحفظوا.",
        "Every entry travels on its own. Edit on your phone and your computer and both merges, keeping both versions.")
)

/** First launch, step 2: a short tour. */
@Composable
fun TourScreen(en: Boolean, onDone: () -> Unit) {
    val pager = rememberPagerState(pageCount = { tourPages.size })
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
            Box(Modifier.clip(RoundedCornerShape(50)).clickable { onDone() }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                T(s(en, "تخطي", "Skip"), 14, true, InkDim)
            }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            val pg = tourPages[i]
            Column(Modifier.fillMaxSize().padding(horizontal = ScreenPad * 1.5f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(GlassFill).border(BorderStroke(1.dp, GlassStroke), RoundedCornerShape(28.dp)), contentAlignment = Alignment.Center) {
                    Icon(pg.icon, null, tint = Accent, modifier = Modifier.size(44.dp))
                }
                Spacer(Modifier.height(28.dp))
                T(s(en, pg.arT, pg.enT), 24, true, Ink, Modifier.fillMaxWidth(), TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                T(s(en, pg.arB, pg.enB), 15, color = InkDim, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPad * 1.5f, vertical = ScreenPad), horizontalArrangement = Arrangement.Center) {
            repeat(tourPages.size) { i ->
                val on = pager.currentPage == i
                Box(Modifier.padding(horizontal = 4.dp).size(if (on) 9.dp else 7.dp).clip(CircleShape).background(if (on) Accent else Soft))
            }
        }
        Button(
            { if (pager.currentPage == tourPages.size - 1) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPad * 1.5f).height(52.dp)
        ) {
            T(if (pager.currentPage == tourPages.size - 1) s(en, "يلا نبدأ", "Get started") else s(en, "التالي", "Next"), 16, true, OnAccent)
        }
        Spacer(Modifier.height(ScreenPad))
    }
}

fun onboardingPending(ctx: Context): Boolean {
    val p = prefs(ctx)
    return !p.getBoolean("lang_chosen", false) || !p.getBoolean("tour_done", false)
}

/** An install that already has data never sees the first-launch screens again. */
fun skipOnboardingForExisting(ctx: Context) {
    val p = prefs(ctx)
    if (p.getBoolean("welcome_done", false)) p.edit().putBoolean("lang_chosen", true).putBoolean("tour_done", true).apply()
}
