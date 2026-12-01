package com.ahmed.yawmiyati

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

object QBank {
    val cats = listOf("يومي", "مشاعر", "ناس", "أهداف", "امتنان", "ندم")
    val bank: Map<String, List<String>> = mapOf(
        "يومي" to listOf(
            "إيه أكتر لحظة في اليوم خلتك مبسوط؟ وليه هي بالذات؟",
            "لو هتحكي يومك النهارده في تلات جمل، هتقول إيه؟",
            "إيه أول حاجة عملتها الصبح؟ وكان إحساسك إيه وقتها؟",
            "إيه الحاجة اللي خدت وقت أطول من اللي كنت متخيله النهارده؟",
            "مين آخر شخص كلمته النهارده؟ وكنتوا بتتكلموا في إيه؟",
            "إيه أحسن أكلة أكلتها النهارده؟ كنت مع مين؟",
            "لو اليوم ده فيلم، هيسموه إيه؟",
            "إيه الحاجة الصغيرة اللي حصلت النهارده وماحدش لاحظها غيرك؟",
            "إيه اللي اتعلمته النهارده، حتى لو حاجة بسيطة؟",
            "لو رجع بيك الزمن للصبح، كنت هتغير إيه في يومك؟"),
        "مشاعر" to listOf(
            "حاسس بإيه دلوقتي بالظبط؟ حاول توصفه بأكتر من كلمة.",
            "إيه آخر حاجة خلتك تضحك من قلبك؟",
            "إيه آخر حاجة ضايقتك؟ وكنت محتاج إيه وقتها؟",
            "لو مشاعرك النهارده كانت طقس، هتبقى إزاي؟ ليه؟",
            "إيه اللي شاغل بالك في الفترة دي؟",
            "إيه الحاجة اللي نفسك تقولها بصوت عالي ومش قادر؟",
            "إمتى آخر مرة حسيت بالراحة الحقيقية؟ كنت بتعمل إيه؟",
            "إيه اللي بيقلقك أكتر حاجة؟ وإيه اللي في إيدك تعمله فيه؟",
            "إيه الحاجة اللي لو عملتها دلوقتي هتحسسك بتحسن ولو شوية؟",
            "إيه الشعور اللي بتحاول تتجنبه الأيام دي؟ وليه؟"),
        "ناس" to listOf(
            "مين الشخص اللي وجوده بيفرق معاك أكتر؟ وإيه اللي بتحبه فيه؟",
            "مين وحشك الفترة دي؟ وإيه اللي نفسك تقوله له؟",
            "إيه أحلى حاجة حد عملها معاك مؤخرا؟",
            "فيه حد محتاج تسامحه أو تعتذر له؟ إيه اللي بيمنعك؟",
            "مين الشخص اللي بتتعلم منه؟ إيه اللي اتعلمته؟",
            "لو تقدر تقضي يوم مع أي حد، هيبقى مين وهتعملوا إيه؟",
            "إيه أول حاجة بتفتكرها لما تفتكر العيلة؟",
            "مين الصاحب اللي ممكن تتصل بيه في أي وقت؟ ليه هو بالذات؟",
            "إيه الحاجة اللي نفسك الناس تفهمها عنك؟"),
        "أهداف" to listOf(
            "إيه أهم حاجة عايز تحققها الشهر ده؟",
            "لو مفيش حاجة هتمنعك، إيه اللي هتبدأ فيه بكرة؟",
            "إيه الخطوة الصغيرة اللي تقدر تعملها الأسبوع ده لهدفك؟",
            "بتشوف نفسك فين بعد سنة من النهارده؟",
            "إيه العادة اللي نفسك تبنيها؟ وإيه أصغر نسخة منها تقدر تبدأ بيها؟",
            "إيه اللي بيشغلك عن أهدافك أكتر حاجة؟",
            "إيه الحلم اللي كنت بتحلم بيه وانت صغير؟ لسه موجود؟",
            "لو هتختار كلمة واحدة تمشي بيها الشهر الجاي، هتبقى إيه؟",
            "إيه الإنجاز اللي فخور بيه ومحدش شافه؟"),
        "امتنان" to listOf(
            "اكتب تلات حاجات ممتن ليها النهارده.",
            "مين الشخص اللي نفسك تشكره؟ وإيه اللي هتقوله؟",
            "إيه النعمة اللي بتاخدها كأنها عادية وهي مش عادية؟",
            "إيه الحاجة اللي حصلت وكانت أحسن من توقعك؟",
            "إيه المكان اللي بيحسسك بالأمان؟ وليه؟",
            "إيه حاجة بسيطة النهارده خلت يومك أحسن؟",
            "إيه الصفة اللي فيك ممتن إنها معاك؟",
            "إيه الذكرى اللي بتفرحك كل ما تفتكرها؟"),
        "ندم" to listOf(
            "فيه حاجة ندمان إنك عملتها أو ماعملتهاش؟ إيه اللي اتعلمته منها؟",
            "لو تقدر ترجع لموقف واحد، هتختار إيه؟ وهتتصرف إزاي؟",
            "إيه الكلمة اللي قلتها وكان نفسك ماتقولهاش؟",
            "إيه القرار اللي لسه بتفكر فيه؟ وإيه اللي بيمنعك تسيبه؟",
            "إيه الحاجة اللي بتأجلها من زمان؟ وليه؟",
            "تقدر تسامح نفسك على إيه النهارده؟",
            "إيه اللي كنت هتنصح بيه نفسك من سنة؟"))
    val follow: List<Pair<List<String>, String>> = listOf(
        listOf("مرهق", "تعبان", "تعب", "مجهد", "مرهقة", "تعبانة") to "إيه اللي أرهقك النهارده؟ وإيه اللي ممكن يريحك؟",
        listOf("زعلان", "زعلت", "ضايقني", "متضايق", "زعلانة") to "إيه اللي زعلك بالظبط؟ وكنت محتاج إيه وقتها؟",
        listOf("مبسوط", "فرحان", "سعيد", "فرحت", "مبسوطة") to "إيه اللي فرحك؟ وإزاي تقدر تعمله تاني؟",
        listOf("قلقان", "خايف", "توتر", "قلق", "متوتر", "خوف") to "إيه أكتر حاجة قلقاك؟ وإيه اللي في إيدك تعمله فيها؟",
        listOf("ماما", "بابا", "أمي", "أبويا", "أخويا", "أختي", "العيلة") to "إيه اللي نفسك تقوله له أو لها ومش قادر؟",
        listOf("صاحبي", "صديقي", "صحابي", "الشباب") to "إيه اللي بتحبه في صحوبيتكم؟ وإيه اللي كان ممكن يبقى أحسن؟",
        listOf("شغل", "مذاكرة", "امتحان", "كلية", "دراسة", "مشروع") to "إيه الخطوة الجاية بالظبط؟ وإيه اللي مخوفك فيها؟",
        listOf("ندمان", "غلطت", "غلطة", "ياريت") to "إيه اللي اتعلمته من الموقف ده؟ وهتعمل إيه مختلف؟",
        listOf("لوحدي", "وحيد", "وحدة", "مفيش حد") to "مين الشخص اللي ممكن تتكلم معاه النهارده؟ وإيه اللي هتقوله؟",
        listOf("هدف", "حلم", "نفسي", "عايز") to "إيه أصغر خطوة تقدر تعملها بكرة في الاتجاه ده؟",
        listOf("نمت", "نوم", "أرق", "سهران") to "إيه اللي بيأثر على نومك الأيام دي؟",
        listOf("غضبان", "متعصب", "نرفزة", "عصبي", "زعل") to "إيه اللي ضغط عليك؟ وإيه اللي كان هيهديك؟")
    fun followUp(text: String): String? {
        var best: String? = null; var pos = -1
        for ((keys, q) in follow) for (k in keys) { val i = text.lastIndexOf(k); if (i > pos) { pos = i; best = q } }
        return best
    }
}

@Composable
fun QuestionsCard(hz: dev.chrisbanes.haze.HazeState, body: String, modifier: Modifier, onInsert: (String) -> Unit) {
    var cat by remember { mutableStateOf(-1) }
    var seed by remember { mutableStateOf((0..1000).random()) }
    val pool = if (cat < 0) QBank.cats.flatMap { QBank.bank[it]!! } else QBank.bank[QBank.cats[cat]]!!
    val q = pool[(seed * 7 + 3) % pool.size]
    val fu = remember(body) { QBank.followUp(body) }
    val qcat = QBank.cats.firstOrNull { QBank.bank[it]!!.contains(q) } ?: ""
    GlassBar(hz, modifier, RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(18.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                val all = listOf("الكل") + QBank.cats
                all.forEachIndexed { i, l ->
                    val on = (i - 1) == cat
                    Box(Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50)).background(if (on) Accent else Soft).clickable { cat = i - 1; seed++ }.padding(horizontal = 12.dp, vertical = 6.dp)) { T(l, 13, true, if (on) OnAccent else InkDim) }
                }
            }
            Spacer(Modifier.height(10.dp))
            T(qcat, 12, true, InkDim)
            T(q, 20, true, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(50)).background(Accent).clickable { onInsert(q) }.padding(horizontal = 18.dp, vertical = 11.dp)) { T("اكتب السؤال في المذكرة", 14, true, OnAccent) }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.clip(RoundedCornerShape(50)).background(Soft).clickable { seed++ }.padding(horizontal = 18.dp, vertical = 11.dp)) { T("سؤال تاني", 14, true, Accent) }
            }
            if (fu != null) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(InkDim.copy(alpha = 0.3f)))
                Column(Modifier.fillMaxWidth().clickable { onInsert(fu) }.padding(top = 10.dp)) {
                    T("متابعة بناءً على كتابتك (اضغط للإضافة)", 12, true, InkDim)
                    T(fu, 17, true)
                }
            }
        }
    }
}
