package app.iqamahub.widget

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.iqamahub.R

/**
 * The whole dua or hadith tapped on the widget, to read: what it is, the Arabic, the English and the source, in the app's
 * paper colours. Back returns to the home screen. Opened only by the widget (CardsService), so not exported.
 */
class CardActivity : Activity() {
    companion object {
        const val KIND = "kind"
        const val AR = "ar"
        const val EN = "en"
        const val SRC = "src"
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val dp = resources.displayMetrics.density
        fun text(value: String?, size: Float, color: Int, top: Int, style: (TextView) -> Unit = {}) = TextView(this).apply {
            text = value.orEmpty()
            textSize = size
            setTextColor(getColor(color))
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true) // to copy a line
            setPadding(0, (top * dp).toInt(), 0, 0)
            visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
            style(this)
        }
        val i = intent
        setTitle(i.getStringExtra(KIND) ?: getString(R.string.app_name))
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true // below the status bar and above the gesture bar (the app draws edge to edge)
            setBackgroundColor(getColor(R.color.paper))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (24 * dp).toInt()
                setPadding(pad, pad, pad, pad)
                addView(text(i.getStringExtra(KIND), 15f, R.color.accent, 0))
                addView(text(i.getStringExtra(AR), 26f, R.color.ink, 16) { it.textDirection = View.TEXT_DIRECTION_RTL; it.textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                addView(text(i.getStringExtra(EN), 18f, R.color.ink, 20))
                addView(text(i.getStringExtra(SRC), 14f, R.color.muted, 16) { it.setTypeface(it.typeface, Typeface.ITALIC) })
            })
        })
    }
}
