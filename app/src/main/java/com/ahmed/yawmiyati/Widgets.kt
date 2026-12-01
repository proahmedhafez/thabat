package com.ahmed.yawmiyati

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate

private fun openPi(c: Context, dest: String, code: Int): PendingIntent = PendingIntent.getActivity(c, code,
    Intent(c, MainActivity::class.java).setAction("w_$dest").putExtra("dest", dest).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

private class Wctx(val c: Context) {
    val en = prefs(c).getBoolean("en", false)
    init { clock24 = prefs(c).getBoolean("clock24", false) }
    fun s(a: String, b: String) = if (en) b else a
    fun n(x: Int) = if (en) x.toString() else arabicDigits(x.toString())
}

abstract class BaseWidget : AppWidgetProvider() {
    abstract fun build(c: Context): RemoteViews
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val rv = try { build(c) } catch (e: Throwable) { RemoteViews(c.packageName, R.layout.widget_new) }
        ids.forEach { m.updateAppWidget(it, rv) }
    }
}

class StatsWidget : BaseWidget() {
    override fun build(c: Context): RemoteViews {
        val w = Wctx(c); val rv = RemoteViews(c.packageName, R.layout.widget_stats)
        val st = computeStats(Store(c.applicationContext).let { it.entries(null, false) }, emptyList(), { emptyList() }, 0)
        val bestT = loadHabits(c).maxOfOrNull { habitBest(it) } ?: 0L
        rv.setTextViewText(R.id.title, w.s("ثبات · إحصائيات", "Thabat · Statistics"))
        rv.setTextViewText(R.id.av, w.n(st.entries)); rv.setTextViewText(R.id.al, w.s("مدخلات", "Entries"))
        rv.setTextViewText(R.id.bv, w.n(st.days)); rv.setTextViewText(R.id.bl, w.s("أيام تدوين", "Writing days"))
        rv.setTextViewText(R.id.cv, w.n(st.curStreak)); rv.setTextViewText(R.id.cl, w.s("السلسلة", "Streak"))
        rv.setTextViewText(R.id.dv, w.n(bestT.toInt())); rv.setTextViewText(R.id.dl, w.s("أطول ثبات", "Best Thabat"))
        rv.setOnClickPendingIntent(R.id.root, openPi(c, "stats", 21))
        return rv
    }
}

class NewEntryWidget : BaseWidget() {
    override fun build(c: Context): RemoteViews {
        val w = Wctx(c); val rv = RemoteViews(c.packageName, R.layout.widget_new)
        rv.setTextViewText(R.id.title, w.s("مدخل جديد", "New entry"))
        rv.setTextViewText(R.id.sub, dateStr(LocalDate.now(), w.en))
        rv.setOnClickPendingIntent(R.id.root, openPi(c, "new", 22))
        return rv
    }
}

class RemindWidget : BaseWidget() {
    override fun build(c: Context): RemoteViews {
        val w = Wctx(c); val rv = RemoteViews(c.packageName, R.layout.widget_list)
        rv.setTextViewText(R.id.title, w.s("ثبات · التذكيرات", "Thabat · Reminders"))
        val now = System.currentTimeMillis()
        val up = loadRems(c).filter { it.on }.mapNotNull { r -> nextFire(r, now)?.let { r to it } }.sortedBy { it.second }.take(3)
        val rows = listOf(Triple(R.id.r1, R.id.a1, R.id.b1), Triple(R.id.r2, R.id.a2, R.id.b2), Triple(R.id.r3, R.id.a3, R.id.b3))
        rows.forEachIndexed { i, (r, a, b) ->
            if (i < up.size) {
                val (rem, t) = up[i]
                val dt = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault())
                val day = if (dt.toLocalDate() == LocalDate.now()) w.s("النهارده", "Today") else if (dt.toLocalDate() == LocalDate.now().plusDays(1)) w.s("بكرة", "Tomorrow") else dateStr(dt.toLocalDate(), w.en)
                rv.setViewVisibility(r, View.VISIBLE)
                rv.setTextViewText(a, if (rem.journal) w.s("تذكير الكتابة", "Writing reminder") else rem.text.ifBlank { w.s("تذكير", "Reminder") })
                rv.setTextViewText(b, day + " · " + hmT(dt.hour * 60 + dt.minute, w.en))
            } else rv.setViewVisibility(r, View.GONE)
        }
        rv.setViewVisibility(R.id.empty, if (up.isEmpty()) View.VISIBLE else View.GONE)
        rv.setTextViewText(R.id.empty, w.s("مفيش تذكيرات شغالة. اضغط للإضافة.", "No active reminders. Tap to add."))
        rv.setOnClickPendingIntent(R.id.root, openPi(c, "remind", 23))
        return rv
    }
}

class HabitsWidget : BaseWidget() {
    override fun build(c: Context): RemoteViews {
        val w = Wctx(c); val rv = RemoteViews(c.packageName, R.layout.widget_list)
        rv.setTextViewText(R.id.title, w.s("ثبات · عاداتي", "Thabat · Habits"))
        val hs = loadHabits(c).take(3)
        val rows = listOf(Triple(R.id.r1, R.id.a1, R.id.b1), Triple(R.id.r2, R.id.a2, R.id.b2), Triple(R.id.r3, R.id.a3, R.id.b3))
        rows.forEachIndexed { i, (r, a, b) ->
            if (i < hs.size) {
                val h = hs[i]; val d = habitDays(h).toInt()
                rv.setViewVisibility(r, View.VISIBLE)
                rv.setTextViewText(a, h.name)
                rv.setTextViewText(b, if (h.kind == 1) (if (w.en) "${w.n(d)} day streak" else "${w.n(d)} يوم متتالي") else (if (w.en) "${w.n(d)} days" else "${w.n(d)} يوم"))
            } else rv.setViewVisibility(r, View.GONE)
        }
        rv.setViewVisibility(R.id.empty, if (hs.isEmpty()) View.VISIBLE else View.GONE)
        rv.setTextViewText(R.id.empty, w.s("ضيف أول عادة من تاب ثبات.", "Add your first habit in the Thabat tab."))
        rv.setOnClickPendingIntent(R.id.root, openPi(c, "thabat", 24))
        return rv
    }
}

fun updateWidgets(c: Context) {
    try {
        val m = AppWidgetManager.getInstance(c)
        listOf(StatsWidget(), NewEntryWidget(), RemindWidget(), HabitsWidget()).forEach { p ->
            val ids = m.getAppWidgetIds(ComponentName(c, p.javaClass))
            if (ids.isNotEmpty()) p.onUpdate(c, m, ids)
        }
    } catch (e: Throwable) {}
}
