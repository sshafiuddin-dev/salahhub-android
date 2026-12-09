package app.iqamahub.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.iqamahub.R
import app.iqamahub.alarms.Alarms
import java.time.LocalDate
import java.time.ZoneId

/** Fills the scrolling list on InfoWidget: today's dua and hadith, each in full, in the widget's look (STYLE in the intent). */
class CardsService : RemoteViewsService() {
    companion object { const val STYLE = "style" }

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Cards(applicationContext, Style.entries.getOrNull(intent.getIntExtra(STYLE, 0)) ?: Style.PAPER)

    private class Cards(private val ctx: Context, private val style: Style) : RemoteViewsFactory {
        private var cards = emptyList<Card>()

        override fun onDataSetChanged() {
            val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            cards = WidgetPlan.today(WidgetPlan.days(Alarms.plan(ctx)), midnight)?.cards.orEmpty()
        }

        override fun getCount() = cards.size

        override fun getViewAt(i: Int): RemoteViews = RemoteViews(ctx.packageName, style.card).apply {
            val c = cards.getOrNull(i) ?: return@apply
            setTextViewText(R.id.kind, c.kind)
            setTextViewText(R.id.ar, c.ar)
            setTextViewText(R.id.en, c.en)
            setTextViewText(R.id.src, c.src)
            // tapping a card opens it to read in full (CardActivity), through the widget's template
            setOnClickFillInIntent(R.id.card, Intent().putExtra(CardActivity.KIND, c.kind).putExtra(CardActivity.AR, c.ar).putExtra(CardActivity.EN, c.en).putExtra(CardActivity.SRC, c.src))
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(i: Int) = i.toLong()
        override fun hasStableIds() = false
        override fun onCreate() {}
        override fun onDestroy() {}
    }
}
