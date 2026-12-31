package app.iqamahub.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.iqamahub.R
import app.iqamahub.alarms.Alarms

/** Adhkar counter widget: the set that fits the time of day, one dhikr at a time with its text, a tap counter, and previous and next. */
class AdhkarWidget : AppWidgetProvider() {
    companion object { const val TAP = "app.iqamahub.ADHKAR_TAP"; const val DO = "do" }

    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.adhkar(ctx)
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, options: android.os.Bundle) = Widgets.adhkar(ctx)
    override fun onDeleted(ctx: Context, ids: IntArray) = Widgets.forget(ctx, ids)

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Widgets.REFRESH -> Widgets.adhkar(ctx)
            TAP -> {
                val ak = AdhkarPlan.now(Alarms.plan(ctx), System.currentTimeMillis())
                if (ak != null) when (intent.getStringExtra(DO)) {
                    "count" -> ak.items[Counts.position(ctx, ak)].let { Counts.tap(ctx, ak.day, it.k, maxOf(1, it.n)) }
                    "prev" -> Counts.move(ctx, ak, -1)
                    "next" -> Counts.move(ctx, ak, 1)
                }
                Widgets.adhkar(ctx)
            }
            else -> super.onReceive(ctx, intent)
        }
    }
}

/** Fills the widget's scrolling list with the dhikr it is on, in full: a long one scrolls. Uses the card layout of the widget's look. */
class AdhkarService : RemoteViewsService() {
    companion object { const val STYLE = "style" }

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Item(applicationContext, Style.entries.getOrNull(intent.getIntExtra(STYLE, 0)) ?: Style.PAPER)

    private class Item(private val ctx: Context, private val style: Style) : RemoteViewsFactory {
        private var item: AkItem? = null

        override fun onDataSetChanged() {
            val ak = AdhkarPlan.now(Alarms.plan(ctx), System.currentTimeMillis())
            item = ak?.items?.get(Counts.position(ctx, ak))
        }

        override fun getCount() = if (item == null) 0 else 1

        override fun getViewAt(i: Int): RemoteViews = RemoteViews(ctx.packageName, style.card).apply {
            val x = item ?: return@apply
            for ((view, text) in listOf(R.id.kind to x.t, R.id.ar to x.ar, R.id.en to x.en, R.id.src to x.src)) {
                setTextViewText(view, text)
                setViewVisibility(view, if (text.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE)
            }
            setOnClickFillInIntent(R.id.card, Intent()) // the whole card opens the Adhkar tab, through the widget's template
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(i: Int) = i.toLong()
        override fun hasStableIds() = false
        override fun onCreate() {}
        override fun onDestroy() {}
    }
}
