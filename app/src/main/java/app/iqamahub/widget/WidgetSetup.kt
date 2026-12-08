package app.iqamahub.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import app.iqamahub.R

/**
 * The short setup screen when a widget is added (and, on Android 12+, when it is long-pressed and reconfigured):
 * Paper, or transparent with white or dark text. Leaving without a choice keeps a new widget off the home screen.
 */
class WidgetSetup : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        setTitle(R.string.widget_style)
        val pad = (16 * resources.displayMetrics.density).toInt()
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
            for ((style, label) in listOf(Style.PAPER to R.string.style_paper, Style.WHITE to R.string.style_white, Style.DARK to R.string.style_dark)) {
                addView(Button(context).apply {
                    setText(label)
                    setOnClickListener {
                        Widgets.setStyle(this@WidgetSetup, id, style)
                        Widgets.update(this@WidgetSetup)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        })
    }
}
