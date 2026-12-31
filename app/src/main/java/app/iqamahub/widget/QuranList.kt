package app.iqamahub.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.iqamahub.R
import app.iqamahub.car.CarService
import app.iqamahub.car.Node

/** Fills the Quran widget's list when it is tall: favourite recitations or playlists (TAB 0, 1 or 2: recitations, reciters, playlists), in the widget's look. A tap on a row plays it (CarService, "play"). Rows use the card layout of the look. */
class QuranListService : RemoteViewsService() {
    companion object { const val STYLE = "style"; const val TAB = "tab" }

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Rows(applicationContext, Style.entries.getOrNull(intent.getIntExtra(STYLE, 0)) ?: Style.PAPER, intent.getIntExtra(TAB, 0))

    private class Rows(private val ctx: Context, private val style: Style, private val tab: Int) : RemoteViewsFactory {
        private var rows = emptyList<Node>()

        override fun onDataSetChanged() { rows = CarService.widgetRows(ctx, tab).orEmpty() }
        override fun getCount() = rows.size

        override fun getViewAt(i: Int): RemoteViews = RemoteViews(ctx.packageName, style.card).apply {
            val r = rows.getOrNull(i) ?: return@apply
            setViewVisibility(R.id.kind, if (r.playable) View.VISIBLE else View.GONE) // the play mark: a tap anywhere on the row plays
            setTextViewText(R.id.kind, ctx.getString(R.string.quran_row_play))
            setViewVisibility(R.id.ar, View.GONE)
            setTextViewText(R.id.en, r.title)
            setTextViewText(R.id.src, r.sub)
            setViewVisibility(R.id.src, if (r.sub.isEmpty()) View.GONE else View.VISIBLE)
            setOnClickFillInIntent(R.id.card, Intent().putExtra("id", r.id))
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(i: Int) = i.toLong()
        override fun hasStableIds() = false
        override fun onCreate() {}
        override fun onDestroy() {}
    }
}
