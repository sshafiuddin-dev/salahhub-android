package app.iqamahub.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.alarms.Alarms

/**
 * The short setup screen when a widget is added (and, on Android 12+, when it is long-pressed and reconfigured):
 * Paper, Rounded, Liquid Glass (light or dark), or transparent with white or dark text, each shown as it will look, with the real next prayer.
 * Leaving without a choice keeps a new widget off the home screen.
 */
class WidgetSetup : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        setTitle(R.string.widget_style)
        val dp = resources.displayMetrics.density
        val pad = (16 * dp).toInt()
        val now = System.currentTimeMillis()
        val next = runCatching { WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), now) }.getOrNull()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun choose(style: Style) {
            Widgets.setStyle(this, id, style)
            Widgets.update(this)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
        // a preview is to look at: a tap on it chooses the look here, not open the app
        fun quiet(v: View) { v.setOnClickListener(null); v.isClickable = false; v.isFocusable = false; if (v is ViewGroup) for (i in 0 until v.childCount) quiet(v.getChildAt(i)) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, pad) }
        // each transparent look is shown on the kind of wallpaper it suits
        for ((style, label, wall) in listOf(Triple(Style.PAPER, R.string.style_paper, 0xFF8A9BAD.toInt()),
                Triple(Style.ROUNDED, R.string.style_rounded, 0xFF8A9BAD.toInt()),
                Triple(Style.LIQUID, R.string.style_liquid, 0xFF4F8F86.toInt()), Triple(Style.LIQUID_DARK, R.string.style_liquid_dark, 0xFF14213A.toInt()),
                Triple(Style.WHITE, R.string.style_white, 0xFF34495E.toInt()), Triple(Style.DARK, R.string.style_dark, 0xFFDCE3EA.toInt()))) {
            val preview = runCatching { RemoteViews(packageName, style.next).also { Widgets.head(this, it, next, now, open) }.apply(this, list) }.getOrNull()
            if (preview != null) {
                quiet(preview)
                list.addView(FrameLayout(this).apply {
                    setBackgroundColor(wall)
                    setPadding(pad, pad, pad, pad)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS // the button under it names it
                    setOnClickListener { choose(style) }
                    addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (72 * dp).toInt()))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
            }
            list.addView(Button(this).apply {
                setText(label)
                setOnClickListener { choose(style) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        setContentView(ScrollView(this).apply { addView(list) })
    }
}
