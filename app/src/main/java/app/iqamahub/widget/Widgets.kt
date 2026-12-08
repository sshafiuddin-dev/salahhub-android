package app.iqamahub.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.alarms.Alarms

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

/** A widget's look, picked on the setup screen (WidgetSetup): its layouts and the colours for the next prayer's row. */
enum class Style(val next: Int, val day: Int, val ink: Int, val accent: Int, val rowOn: Int) {
    PAPER(R.layout.widget_next, R.layout.widget_day, R.color.ink, R.color.accent, R.drawable.widget_row_on),
    WHITE(R.layout.widget_next_white, R.layout.widget_day_white, R.color.w_white_ink, R.color.w_white_accent, R.drawable.widget_row_on_white),
    DARK(R.layout.widget_next_dark, R.layout.widget_day_dark, R.color.w_dark_ink, R.color.w_dark_accent, R.drawable.widget_row_on_dark),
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
        if (small.isEmpty() && wide.isEmpty()) return
        val now = System.currentTimeMillis()
        val next = WidgetPlan.next(WidgetPlan.days(Alarms.plan(ctx)), now)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        for (id in small) wm.updateAppWidget(id, RemoteViews(ctx.packageName, style(ctx, id).next).also { head(ctx, it, next, now, open) })
        for (id in wide) wm.updateAppWidget(id, style(ctx, id).let { st -> RemoteViews(ctx.packageName, st.day).also { v ->
            head(ctx, v, next, now, open)
            val rows = next?.day?.rows.orEmpty()
            v.setTextViewText(R.id.date, next?.day?.label.orEmpty())
            for (i in ROWS.indices) {
                val r = rows.getOrNull(i)
                v.setViewVisibility(ROWS[i], if (r == null) android.view.View.GONE else android.view.View.VISIBLE)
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
        refreshAt(ctx, next?.at)
    }

    // The top of both widgets: "Asr in" / "Dhuhr iqama in", a countdown the launcher ticks by itself, and the time
    private fun head(ctx: Context, v: RemoteViews, next: Next?, now: Long, open: PendingIntent) {
        v.setOnClickPendingIntent(R.id.widget, open)
        if (next == null) {
            v.setTextViewText(R.id.what, ctx.getString(R.string.widget_open))
            v.setViewVisibility(R.id.count, android.view.View.GONE)
            v.setTextViewText(R.id.at, "")
            return
        }
        val r = next.row
        v.setTextViewText(R.id.what, ctx.getString(if (next.iqama) R.string.widget_iqama_in else R.string.widget_in, r.name))
        v.setViewVisibility(R.id.count, android.view.View.VISIBLE)
        v.setChronometer(R.id.count, SystemClock.elapsedRealtime() + (next.at - now), null, true)
        v.setChronometerCountDown(R.id.count, true)
        v.setTextViewText(R.id.at, if (next.iqama) r.i else r.a)
    }

    private fun refreshAt(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, NextWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (at == null) return am.cancel(pi)
        // not a wake-up alarm: while the phone sleeps nobody sees the widget, and it comes when the phone next wakes
        try { am.setExact(AlarmManager.RTC, at + 500, pi) } catch (e: SecurityException) { am.set(AlarmManager.RTC, at + 500, pi) }
    }
}
