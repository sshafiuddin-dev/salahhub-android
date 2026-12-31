package app.iqamahub.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.alarms.Alarms
import app.iqamahub.car.CarService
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

/** Quran player widget: the last recitation with previous, play/pause and next, which drive the app's one player (CarService). Redrawn when that changes. */
class QuranWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.quran(ctx)
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, options: android.os.Bundle) = Widgets.quran(ctx) // resized: 2x1 drops previous and next, taller adds the lists
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == TAB) Widgets.setQuranTab(ctx, intent.getIntExtra("tab", 0).coerceIn(0, 2)) else super.onReceive(ctx, intent)
    }
    companion object { const val TAB = "app.iqamahub.QURAN_TAB" }
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)
}

/** "Quran player with playlists": the same player, always with the large layout (title, round buttons, tabs and list) at whatever height the launcher reports. */
class QuranLargeWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.quran(ctx)
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, options: android.os.Bundle) = Widgets.quran(ctx)
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)
}

/** A widget's look, picked on the setup screen (WidgetSetup): its layouts and the colours for the next prayer's row. */
enum class Style(val next: Int, val day: Int, val info: Int, val card: Int, val ramadan: Int, val quran: Int, val adhkar: Int, val ink: Int, val accent: Int, val rowOn: Int, val bg: Int = 0, val fills: Int = 0) {
    PAPER(R.layout.widget_next, R.layout.widget_day, R.layout.widget_info, R.layout.widget_card, R.layout.widget_ramadan, R.layout.widget_quran, R.layout.widget_adhkar,
        R.color.ink, R.color.accent, R.drawable.widget_row_on, R.drawable.widget_bg, R.array.widget_fill_paper),
    WHITE(R.layout.widget_next_white, R.layout.widget_day_white, R.layout.widget_info_white, R.layout.widget_card_white, R.layout.widget_ramadan_white, R.layout.widget_quran_white, R.layout.widget_adhkar_white,
        R.color.w_white_ink, R.color.w_white_accent, R.drawable.widget_row_on_white),
    DARK(R.layout.widget_next_dark, R.layout.widget_day_dark, R.layout.widget_info_dark, R.layout.widget_card_dark, R.layout.widget_ramadan_dark, R.layout.widget_quran_dark, R.layout.widget_adhkar_dark,
        R.color.w_dark_ink, R.color.w_dark_accent, R.drawable.widget_row_on_dark),
    // last, because a widget keeps its look by number
    ROUNDED(R.layout.widget_next_rounded, R.layout.widget_day_rounded, R.layout.widget_info_rounded, R.layout.widget_card_rounded, R.layout.widget_ramadan_rounded, R.layout.widget_quran_rounded, R.layout.widget_adhkar_rounded,
        R.color.ink, R.color.r_green, R.drawable.widget_row_on_rounded, R.drawable.widget_bg_rounded, R.array.widget_fill_rounded),
    LIQUID(R.layout.widget_next_liquid, R.layout.widget_day_liquid, R.layout.widget_info_liquid, R.layout.widget_card_liquid, R.layout.widget_ramadan_liquid, R.layout.widget_quran_liquid, R.layout.widget_adhkar_liquid,
        R.color.lg_ink, R.color.lg_accent, R.drawable.widget_row_on_liquid, R.drawable.widget_bg_liquid, R.array.widget_fill_liquid),
    LIQUID_DARK(R.layout.widget_next_liquid_dark, R.layout.widget_day_liquid_dark, R.layout.widget_info_liquid_dark, R.layout.widget_card_liquid_dark, R.layout.widget_ramadan_liquid_dark, R.layout.widget_quran_liquid_dark, R.layout.widget_adhkar_liquid_dark,
        R.color.lgd_ink, R.color.lgd_accent, R.drawable.widget_row_on_liquid_dark, R.drawable.widget_bg_liquid_dark, R.array.widget_fill_liquid_dark),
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

    // A widget with no setup screen (they are listed on the Razr's outer screen only without one) has no look of its own: it follows the shared one
    fun style(ctx: Context, id: Int): Style = Style.entries.getOrNull(looks(ctx).getInt("style$id", looks(ctx).getInt("shared", 0))) ?: Style.PAPER

    /** The shared look, picked in the app (WidgetSetup with SHARED): Next prayer, Quran player and Adhkar counter all follow it, those already placed too. */
    fun setShared(ctx: Context, style: Style, pct: Int) {
        val wm = AppWidgetManager.getInstance(ctx)
        val e = looks(ctx).edit().putInt("shared", style.ordinal).putInt("bgshared", pct)
        // by name, as the Adhkar counter arrives in its own change
        for (c in listOf("NextWidget", "QuranWidget", "QuranLargeWidget", "AdhkarWidget"))
            for (i in wm.getAppWidgetIds(ComponentName(ctx.packageName, "app.iqamahub.widget.$c"))) e.remove("style$i").remove("bg$i")
        e.apply()
        update(ctx)
    }

    fun setStyle(ctx: Context, id: Int, style: Style) = looks(ctx).edit().putInt("style$id", style.ordinal).apply()

    // How solid the background is, 0 to 100 in tens; -1 leaves the look as designed
    fun opacity(ctx: Context, id: Int): Int = looks(ctx).getInt("bg$id", looks(ctx).getInt("bgshared", -1))

    fun setOpacity(ctx: Context, id: Int, pct: Int) = looks(ctx).edit().putInt("bg$id", pct).apply()

    fun forget(ctx: Context, ids: IntArray) = looks(ctx).edit().apply { ids.forEach { remove("style$it"); remove("bg$it") } }.apply()

    // The two text-only looks have no background to change. Set every time, as the launcher keeps what was set before
    fun paint(ctx: Context, v: RemoteViews, style: Style, pct: Int) {
        if (style.bg == 0) return
        val fill = when {
            pct < 0 -> style.bg
            pct < 10 -> 0
            else -> ctx.resources.obtainTypedArray(style.fills).let { a -> a.getResourceId(pct / 10 - 1, style.bg).also { a.recycle() } }
        }
        v.setInt(R.id.widget, "setBackgroundResource", fill)
    }

    /** The Quran widgets: the surah and reciter, and the buttons that fit. Previous and next only while a recitation is loaded and the widget is wide enough. */
    fun quran(ctx: Context) {
        val wm = AppWidgetManager.getInstance(ctx)
        val largeIds = wm.getAppWidgetIds(ComponentName(ctx, QuranLargeWidget::class.java)).toSet()
        val ids = wm.getAppWidgetIds(ComponentName(ctx, QuranWidget::class.java)) + largeIds
        if (ids.isEmpty()) return
        val last = CarService.lastPlace(ctx)
        val playing = CarService.playing
        val loaded = CarService.loaded
        val open = PendingIntent.getActivity(ctx, 3, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.TAB, "quran"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun press(code: Int, button: String) = PendingIntent.getService(ctx, code, CarService.widgetButton(ctx, button), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        for (id in ids) {
            val st = style(ctx, id)
            val opts = wm.getAppWidgetOptions(id)
            val wide = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) >= 200
            // MIN_HEIGHT is the height in landscape and MAX_HEIGHT the height in portrait, and launchers fill them differently: take the one for how the phone is held
            val portrait = ctx.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val h = opts.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                .takeIf { it > 0 } ?: opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 50)
            val large = id in largeIds // the "with playlists" widget is always the large one
            val list = (large || h >= 110) && wide // taller than one row: the first favourites or playlists; taller still: the switch between them
            val tabs = (large || h >= 170) && wide
            wm.updateAppWidget(id, RemoteViews(ctx.packageName, st.quran).also { v ->
                paint(ctx, v, st, opacity(ctx, id))
                // what is loaded now, not the place kept every ten seconds (which lags a new recitation); the state first, so a long line never cuts it off
                val now = CarService.nowPlaying
                val shown = now != null || last != null
                v.setTextViewText(R.id.q_title, now?.first ?: last?.optString("title")?.ifEmpty { null } ?: ctx.getString(R.string.quran_empty))
                val sub = now?.second ?: last?.optString("sub").orEmpty()
                v.setTextViewText(R.id.q_sub, if (!shown) "" else "${ctx.getString(if (playing) R.string.quran_playing else R.string.quran_paused)} · $sub")
                v.setViewVisibility(R.id.q_sub, if (shown) View.VISIBLE else View.GONE)
                v.setOnClickPendingIntent(R.id.q_open, open)
                v.setTextViewTextSize(R.id.q_title, android.util.TypedValue.COMPLEX_UNIT_SP, if (tabs) 26f else 17f)
                v.setViewVisibility(R.id.q_tabs, if (tabs) View.VISIBLE else View.GONE)
                v.setViewVisibility(R.id.q_list, if (list) View.VISIBLE else View.GONE)
                v.setViewVisibility(R.id.q_empty, if (list) View.VISIBLE else View.GONE)
                if (list) {
                    val accent = ctx.getColor(st.accent) // the chosen switch is filled with it: dark text on a light accent, white on a dark one
                    val onAccent = if (android.graphics.Color.luminance(accent) > 0.5f) 0xFF0B1F2A.toInt() else 0xFFFFFFFF.toInt()
                    val t = if (tabs) looks(ctx).getInt("qtab", 0) else 0
                    for ((btn, code, which) in listOf(Triple(R.id.q_tab_f, 35, 0), Triple(R.id.q_tab_r, 37, 1), Triple(R.id.q_tab_p, 36, 2))) {
                        v.setOnClickPendingIntent(btn, PendingIntent.getBroadcast(ctx, code, Intent(ctx, QuranWidget::class.java).setAction(QuranWidget.TAB).putExtra("tab", which),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                        v.setInt(btn, "setBackgroundResource", if (t == which) R.drawable.widget_pill else 0)
                        v.setTextColor(btn, if (t == which) onAccent else ctx.getColor(st.ink))
                    }
                    v.setRemoteAdapter(R.id.q_list, Intent(ctx, QuranListService::class.java).putExtra(QuranListService.STYLE, st.ordinal).putExtra(QuranListService.TAB, t)
                        .setData(Uri.parse("iqamahub://qlist/$id/${st.ordinal}/$t")))
                    v.setEmptyView(R.id.q_list, R.id.q_empty)
                    v.setTextViewText(R.id.q_empty, ctx.getString(if (CarService.widgetRows(ctx, t) == null) R.string.quran_list_missing else if (t == 2) R.string.quran_no_lists else if (t == 1) R.string.quran_no_reciters else R.string.quran_no_fav))
                    // a row plays: each row adds its own id to this template, which must therefore be changeable
                    v.setPendingIntentTemplate(R.id.q_list, PendingIntent.getService(ctx, 34, CarService.widgetButton(ctx, "play"),
                        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)))
                }
                val canPlay = last != null || loaded
                // tall: three large round buttons under the title, as on the outer screen's own player; otherwise the small ones beside it
                val icon = if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play
                val say = ctx.getString(if (playing) R.string.pause else R.string.play)
                for ((btn, big) in listOf(R.id.q_toggle to false, R.id.q_toggle_l to true)) {
                    v.setViewVisibility(btn, if (canPlay && big == tabs) View.VISIBLE else View.GONE)
                    v.setImageViewResource(btn, icon)
                    v.setContentDescription(btn, say)
                    v.setOnClickPendingIntent(btn, press(31, "toggle"))
                }
                v.setViewVisibility(R.id.q_big, if (canPlay && tabs) View.VISIBLE else View.GONE)
                // previous and next also start from the last place when no player is loaded yet (CarService)
                for ((btns, code, name) in listOf(Triple(listOf(R.id.q_prev, R.id.q_prev_l), 32, "prev"), Triple(listOf(R.id.q_next, R.id.q_next_l), 33, "next"))) {
                    for ((i, btn) in btns.withIndex()) {
                        v.setViewVisibility(btn, if (canPlay && wide && (i == 1) == tabs) View.VISIBLE else View.GONE)
                        v.setOnClickPendingIntent(btn, press(code, name))
                    }
                }
            })
        }
        wm.notifyAppWidgetViewDataChanged(ids, R.id.q_list)
    }

    fun setQuranTab(ctx: Context, tab: Int) { looks(ctx).edit().putInt("qtab", tab).apply(); quran(ctx) }

    /** Adhkar counter widget: the page's set for this moment, the dhikr the widget is on, its count, and the buttons (AdhkarWidget handles the taps). */
    fun adhkar(ctx: Context) {
        val wm = AppWidgetManager.getInstance(ctx)
        val ids = wm.getAppWidgetIds(ComponentName(ctx, AdhkarWidget::class.java))
        if (ids.isEmpty()) return
        val plan = Alarms.plan(ctx)
        val now = System.currentTimeMillis()
        val ak = AdhkarPlan.now(plan, now)
        val pos = ak?.let { Counts.position(ctx, it) } ?: 0
        val x = ak?.items?.get(pos)
        val n = maxOf(1, x?.n ?: 1)
        val c = if (ak == null || x == null) 0 else minOf(Counts.of(ctx, ak.day, x.k), n)
        val open = PendingIntent.getActivity(ctx, 4, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.TAB, "adhkar"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun press(code: Int, what: String) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, AdhkarWidget::class.java).setAction(AdhkarWidget.TAP).putExtra(AdhkarWidget.DO, what),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        for (id in ids) {
            val st = style(ctx, id)
            wm.updateAppWidget(id, RemoteViews(ctx.packageName, st.adhkar).also { v ->
                paint(ctx, v, st, opacity(ctx, id))
                v.setOnClickPendingIntent(R.id.widget, open)
                v.setTextViewText(R.id.ak_title, ak?.title ?: ctx.getString(R.string.widget_adhkar))
                v.setTextViewText(R.id.ak_pos, if (ak == null || x == null) "" else
                    "${pos + 1} of ${ak.items.size} · " + (if (x.n > 1) ctx.getString(R.string.adhkar_times, x.n) else ctx.getString(R.string.adhkar_once)))
                v.setViewVisibility(R.id.ak_bar, if (ak == null) View.GONE else View.VISIBLE)
                v.setViewVisibility(R.id.empty, if (ak == null) View.VISIBLE else View.GONE)
                v.setViewVisibility(R.id.list, if (ak == null) View.GONE else View.VISIBLE)
                if (ak == null) return@also
                v.setRemoteAdapter(R.id.list, Intent(ctx, AdhkarService::class.java).putExtra(AdhkarService.STYLE, st.ordinal).setData(Uri.parse("iqamahub://adhkar/$id/${st.ordinal}")))
                // the card opens the Adhkar tab: a list item's click goes through a template, which the system wants changeable
                v.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(ctx, 5, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.TAB, "adhkar"),
                    PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)))
                val done = c >= n
                v.setTextViewText(R.id.ak_count, when {
                    done -> ctx.getString(R.string.adhkar_done)
                    x!!.n <= 1 -> ctx.getString(R.string.adhkar_tap)
                    else -> ctx.getString(R.string.adhkar_count, c, n, n - c)
                })
                v.setFloat(R.id.ak_count, "setAlpha", if (done) 0.55f else 1f)
                v.setOnClickPendingIntent(R.id.ak_count, press(41, "count"))
                v.setOnClickPendingIntent(R.id.ak_prev, press(42, "prev"))
                v.setOnClickPendingIntent(R.id.ak_next, press(43, "next"))
            })
        }
        wm.notifyAppWidgetViewDataChanged(ids, R.id.list)
        AdhkarPlan.edge(plan, now)?.let { refreshAt(ctx, it, 2, AdhkarWidget::class.java) } // the set can change at the next prayer or sunrise
    }

    fun update(ctx: Context) {
        val wm = AppWidgetManager.getInstance(ctx)
        val small = wm.getAppWidgetIds(ComponentName(ctx, NextWidget::class.java))
        val wide = wm.getAppWidgetIds(ComponentName(ctx, DayWidget::class.java))
        val info = wm.getAppWidgetIds(ComponentName(ctx, InfoWidget::class.java))
        val rm = wm.getAppWidgetIds(ComponentName(ctx, RamadanWidget::class.java))
        quran(ctx)
        adhkar(ctx)
        if (small.isEmpty() && wide.isEmpty() && info.isEmpty() && rm.isEmpty()) return
        val now = System.currentTimeMillis()
        val plan = Alarms.plan(ctx)
        val days = WidgetPlan.days(plan)
        val next = WidgetPlan.next(days, now)
        val today = LocalDate.now()
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        for (id in small) wm.updateAppWidget(id, style(ctx, id).let { st -> RemoteViews(ctx.packageName, st.next).also { paint(ctx, it, st, opacity(ctx, id)); head(ctx, it, next, now, open) } })
        for (id in wide) wm.updateAppWidget(id, style(ctx, id).let { st -> RemoteViews(ctx.packageName, st.day).also { v ->
            paint(ctx, v, st, opacity(ctx, id))
            head(ctx, v, next, now, open)
            val rows = next?.day?.rows.orEmpty()
            v.setTextViewText(R.id.date, next?.day?.label.orEmpty())
            for (i in ROWS.indices) {
                val r = rows.getOrNull(i)
                v.setViewVisibility(ROWS[i], if (r == null) View.GONE else View.VISIBLE)
                if (r == null) continue
                v.setTextViewText(NAMES[i], if (r.ar.isEmpty()) r.name else "${r.name}  ${r.ar}")
                v.setTextViewText(ADHANS[i], r.a)
                v.setTextViewText(IQAMAS[i], r.i)
                val on = i == next?.index
                val color = ctx.getColor(if (on) st.accent else st.ink)
                for (t in intArrayOf(NAMES[i], ADHANS[i], IQAMAS[i])) v.setTextColor(t, color)
                v.setInt(ROWS[i], "setBackgroundResource", if (on) st.rowOn else 0)
            }
        } })
        for (id in info) wm.updateAppWidget(id, style(ctx, id).let { st -> RemoteViews(ctx.packageName, st.info).also { v ->
            paint(ctx, v, st, opacity(ctx, id))
            head(ctx, v, next, now, open)
            val wx = Weather.line(ctx)
            v.setTextViewText(R.id.weather, wx.orEmpty())
            v.setViewVisibility(R.id.weather, if (wx == null) View.GONE else View.VISIBLE)
            // the dua and the hadith in full, in a list that scrolls (CardsService); the data URI keeps each widget's look
            // apart, as intents that differ only in their extras count as one
            v.setRemoteAdapter(R.id.list, Intent(ctx, CardsService::class.java).putExtra(CardsService.STYLE, st.ordinal).setData(Uri.parse("iqamahub://cards/$id/${st.ordinal}")))
            v.setEmptyView(R.id.list, R.id.empty)
            // a card opens to read in full: each card adds its own text to this template, which must therefore be changeable
            v.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(ctx, 2, Intent(ctx, CardActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)))
        } })
        if (info.isNotEmpty()) wm.notifyAppWidgetViewDataChanged(info, R.id.list)
        // the page's lines for today (Zakat al-Fitr, Eid, Shawwal as on the page); past its 7 days, the app's own count to Ramadan
        val rmLine = WidgetPlan.rmNow(WidgetPlan.today(days, today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()), now)
            ?: WidgetPlan.ramadan(plan)?.let { r -> WidgetPlan.ramadanLine(r, today)?.let { (text, dua) ->
                if (dua) RmLine(text, r.ar, r.tr, r.en, "") else RmLine(text, "", "", "", "") } }
        for (id in rm) wm.updateAppWidget(id, RemoteViews(ctx.packageName, style(ctx, id).ramadan).also { v ->
            paint(ctx, v, style(ctx, id), opacity(ctx, id))
            v.setOnClickPendingIntent(R.id.widget, open)
            v.setTextViewText(R.id.rm_text, rmLine?.text?.ifEmpty { null } ?: ctx.getString(R.string.widget_open))
            for ((view, text) in listOf(R.id.rm_ar to rmLine?.ar, R.id.rm_tr to rmLine?.tr, R.id.rm_en to rmLine?.en, R.id.rm_src to rmLine?.src)) {
                v.setTextViewText(view, text.orEmpty())
                v.setViewVisibility(view, if (text.isNullOrEmpty()) View.GONE else View.VISIBLE)
            }
        })
        // again at the next adhan or iqama, or at midnight for the new day's cards and Ramadan count, whichever is first
        val midnight = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        refreshAt(ctx, minOf(next?.at ?: midnight, midnight))
    }

    // The top of both widgets: "Asr in" / "Dhuhr iqama in", a countdown the launcher ticks by itself, and the time
    fun head(ctx: Context, v: RemoteViews, next: Next?, now: Long, open: PendingIntent) {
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

    private fun refreshAt(ctx: Context, at: Long, code: Int = 1, to: Class<*> = NextWidget::class.java) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, code, Intent(ctx, to).setAction(REFRESH), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // not a wake-up alarm: while the phone sleeps nobody sees the widget, and it comes when the phone next wakes
        try { am.setExact(AlarmManager.RTC, at + 500, pi) } catch (e: SecurityException) { am.set(AlarmManager.RTC, at + 500, pi) }
    }
}
