package app.iqamahub.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.alarms.Alarms
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread

/** Small home-screen widget: the next prayer and a countdown. */
class NextWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.update(ctx)
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Widgets.REFRESH) Widgets.update(ctx) else super.onReceive(ctx, intent)
    }
}

/** Wide home-screen widget: the day's prayers with adhan and iqama, the next one marked, and the countdown. */
class DayWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.update(ctx)
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)
}

/** Widget with the next adhan or iqama, the weather (fetched every hour, see Weather) and the dua and hadith cards. */
class InfoWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        Widgets.update(ctx)
        val done = goAsync() // the hourly update (updatePeriodMillis): fetch the weather off the main thread, then redraw
        thread { try { Weather.fetch(ctx); Widgets.update(ctx) } finally { done.finish() } }
    }
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)
}

/** Ramadan widget: the countdown to Ramadan (or its day) and the dua to reach it. */
class RamadanWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.update(ctx)
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)
}

/** A widget's look, picked on the setup screen (WidgetSetup): its layouts and the colours for the next prayer's row. */
enum class Style(val next: Int, val day: Int, val info: Int, val ramadan: Int, val ink: Int, val accent: Int, val rowOn: Int) {
    PAPER(R.layout.widget_next, R.layout.widget_day, R.layout.widget_info, R.layout.widget_ramadan,
        R.color.ink, R.color.accent, R.drawable.widget_row_on),
    WHITE(R.layout.widget_next_white, R.layout.widget_day_white, R.layout.widget_info_white, R.layout.widget_ramadan_white,
        R.color.w_white_ink, R.color.w_white_accent, R.drawable.widget_row_on_white),
    DARK(R.layout.widget_next_dark, R.layout.widget_day_dark, R.layout.widget_info_dark, R.layout.widget_ramadan_dark,
        R.color.w_dark_ink, R.color.w_dark_accent, R.drawable.widget_row_on_dark),
}

/**
 * Draws both widgets from the prayer times the page handed over (kept with the alerts, see Alarms), and sets one alarm
 * for the next adhan or iqama to draw them again. Also drawn when the page hands over new times, and after a restart
 * or a clock change (AlarmReceiver).
 */
object Widgets {
    const val REFRESH = "app.iqamahub.WIDGETS"
    private val NAMES = intArrayOf(R.id.name0, R.id.name1, R.id.name2, R.id.name3, R.id.name4, R.id.name5)
    private val ADHANS = intArrayOf(R.id.adhan0, R.id.adhan1, R.id.adhan2, R.id.adhan3, R.id.adhan4, R.id.adhan5)
    private val IQAMAS = intArrayOf(R.id.iqama0, R.id.iqama1, R.id.iqama2, R.id.iqama3, R.id.iqama4, R.id.iqama5)
    // each card: the card, what it is, the Arabic, the English, the source
    private val CARDS = listOf(intArrayOf(R.id.card1, R.id.kind1, R.id.ar1, R.id.en1, R.id.src1), intArrayOf(R.id.card2, R.id.kind2, R.id.ar2, R.id.en2, R.id.src2))
    private val ROWS = intArrayOf(R.id.row0, R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5)

    // Each widget's look, kept where it can be read before the phone is first unlocked (as the alerts are, see Alarms)
    private fun looks(ctx: Context) = ctx.createDeviceProtectedStorageContext().getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun style(ctx: Context, id: Int): Style = Style.entries.getOrNull(looks(ctx).getInt("style$id", 0)) ?: Style.PAPER

    fun setStyle(ctx: Context, id: Int, style: Style) = looks(ctx).edit().putInt("style$id", style.ordinal).apply()

    fun forget(ctx: Context, ids: IntArray) = looks(ctx).edit().apply { ids.forEach { remove("style$it") } }.apply()

    fun update(ctx: Context) {
        val wm = AppWidgetManager.getInstance(ctx)
        val small = wm.getAppWidgetIds(ComponentName(ctx, NextWidget::class.java))
        val wide = wm.getAppWidgetIds(ComponentName(ctx, DayWidget::class.java))
        val info = wm.getAppWidgetIds(ComponentName(ctx, InfoWidget::class.java))
        val rm = wm.getAppWidgetIds(ComponentName(ctx, RamadanWidget::class.java))
        if (small.isEmpty() && wide.isEmpty() && info.isEmpty() && rm.isEmpty()) return
        val now = System.currentTimeMillis()
        val plan = Alarms.plan(ctx)
        val days = WidgetPlan.days(plan)
        val next = WidgetPlan.next(days, now)
        val today = LocalDate.now()
        val cards = WidgetPlan.today(days, today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())?.cards.orEmpty()
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        for (id in small) wm.updateAppWidget(id, RemoteViews(ctx.packageName, style(ctx, id).next).also { head(ctx, it, next, now, open) })
        for (id in wide) wm.updateAppWidget(id, style(ctx, id).let { st -> RemoteViews(ctx.packageName, st.day).also { v ->
            head(ctx, v, next, now, open)
            val rows = next?.day?.rows.orEmpty()
            v.setTextViewText(R.id.date, next?.day?.label.orEmpty())
            for (i in ROWS.indices) {
                val r = rows.getOrNull(i)
                v.setViewVisibility(ROWS[i], if (r == null) View.GONE else View.VISIBLE)
                if (r == null) continue
                v.setTextViewText(NAMES[i], r.name)
                v.setTextViewText(ADHANS[i], r.a)
                v.setTextViewText(IQAMAS[i], r.i)
                val on = i == next?.index
                val color = ctx.getColor(if (on) st.accent else st.ink)
                for (t in intArrayOf(NAMES[i], ADHANS[i], IQAMAS[i])) v.setTextColor(t, color)
                v.setInt(ROWS[i], "setBackgroundResource", if (on) st.rowOn else 0)
            }
        } })
        for (id in info) wm.updateAppWidget(id, style(ctx, id).let { st -> RemoteViews(ctx.packageName, st.info).also { v ->
            head(ctx, v, next, now, open)
            val wx = Weather.line(ctx)
            v.setTextViewText(R.id.weather, wx.orEmpty())
            v.setViewVisibility(R.id.weather, if (wx == null) View.GONE else View.VISIBLE)
            // the dua and the hadith, one above the other (a widget's only swipeable stack fans its cards over each other)
            for ((i, ids) in CARDS.withIndex()) {
                val c = cards.getOrNull(i)
                v.setViewVisibility(ids[0], if (c == null) View.GONE else View.VISIBLE)
                if (c != null) for ((t, text) in ids.drop(1).zip(listOf(c.kind, c.ar, c.en, c.src))) v.setTextViewText(t, text)
            }
            v.setViewVisibility(R.id.empty, if (cards.isEmpty()) View.VISIBLE else View.GONE)
        } })
        val ramadan = WidgetPlan.ramadan(plan)
        val line = ramadan?.let { WidgetPlan.ramadanLine(it, today) }
        for (id in rm) wm.updateAppWidget(id, RemoteViews(ctx.packageName, style(ctx, id).ramadan).also { v ->
            v.setOnClickPendingIntent(R.id.widget, open)
            v.setTextViewText(R.id.rm_text, line?.first ?: ctx.getString(R.string.widget_open))
            val dua = if (line?.second == true) ramadan else null
            for ((view, text) in listOf(R.id.rm_ar to dua?.ar, R.id.rm_tr to dua?.tr, R.id.rm_en to dua?.en)) {
                v.setTextViewText(view, text.orEmpty())
                v.setViewVisibility(view, if (text.isNullOrEmpty()) View.GONE else View.VISIBLE)
            }
        })
        // again at the next adhan or iqama, or at midnight for the new day's cards and Ramadan count, whichever is first
        val midnight = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        refreshAt(ctx, minOf(next?.at ?: midnight, midnight))
    }

    // The top of both widgets: "Asr in" / "Dhuhr iqama in", a countdown the launcher ticks by itself, and the time
    private fun head(ctx: Context, v: RemoteViews, next: Next?, now: Long, open: PendingIntent) {
        v.setOnClickPendingIntent(R.id.widget, open)
        if (next == null) {
            v.setTextViewText(R.id.what, ctx.getString(R.string.widget_open))
            v.setViewVisibility(R.id.count, View.GONE)
            v.setTextViewText(R.id.at, "")
            return
        }
        val r = next.row
        v.setTextViewText(R.id.what, ctx.getString(if (next.iqama) R.string.widget_iqama_in else R.string.widget_in, r.name))
        v.setViewVisibility(R.id.count, View.VISIBLE)
        v.setChronometer(R.id.count, SystemClock.elapsedRealtime() + (next.at - now), null, true)
        v.setChronometerCountDown(R.id.count, true)
        v.setTextViewText(R.id.at, if (next.iqama) r.i else r.a)
    }

    private fun refreshAt(ctx: Context, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, NextWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // not a wake-up alarm: while the phone sleeps nobody sees the widget, and it comes when the phone next wakes
        try { am.setExact(AlarmManager.RTC, at + 500, pi) } catch (e: SecurityException) { am.set(AlarmManager.RTC, at + 500, pi) }
    }
}
