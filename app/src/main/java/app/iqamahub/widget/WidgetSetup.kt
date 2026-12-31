package app.iqamahub.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.alarms.Alarms

/**
 * The short setup screen when a widget is added (and, on Android 12+, when it is long-pressed and reconfigured):
 * three looks, Classic, Rounded and Liquid Glass (light or dark as the phone is now), each shown as it will look with the real
 * next prayer. A tap on a look adds the widget. The Background row stays closed unless opened: the card's opacity, or
 * See-through with white or dark text (the two older text-only looks). Leaving without a choice keeps a new widget off the home screen.
 */
class WidgetSetup : Activity() {
    companion object { const val SHARED = "shared" } // from the app's Settings: the look the widgets without a setup screen share, not one widget's

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val shared = intent?.getBooleanExtra(SHARED, false) == true
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID && !shared) return finish()
        setTitle(R.string.widget_choose)
        val dp = resources.displayMetrics.density
        val pad = (16 * dp).toInt()
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val now = System.currentTimeMillis()
        val next = runCatching { WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), now) }.getOrNull()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        var pct = Widgets.opacity(this, id)
        // null: the card as designed; WHITE or DARK: no card, text for a wallpaper. A widget set up before keeps its choice here
        var seeThrough: Style? = Widgets.style(this, id).takeIf { it == Style.WHITE || it == Style.DARK }
        val previews = mutableListOf<Pair<Style, View>>()
        fun look(style: Style) = RemoteViews(packageName, (seeThrough ?: style).next).also { Widgets.paint(this, it, seeThrough ?: style, pct); Widgets.head(this, it, next, now, open) }
        fun choose(style: Style) {
            if (shared) Widgets.setShared(this, seeThrough ?: style, pct) else {
                Widgets.setStyle(this, id, seeThrough ?: style)
                Widgets.setOpacity(this, id, pct)
                Widgets.update(this)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            }
            finish()
        }
        // a preview is to look at: a tap on it chooses the look here, not open the app
        fun quiet(v: View) { v.setOnClickListener(null); v.isClickable = false; v.isFocusable = false; if (v is ViewGroup) for (i in 0 until v.childCount) quiet(v.getChildAt(i)) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, pad) }
        val label = TextView(this)
        val slider = SeekBar(this).apply { max = 10; progress = if (pct < 0) 10 else pct / 10 }
        val reset = Button(this).apply { setText(R.string.widget_bg_reset) }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } // slider and its reset, only for the card as designed
        fun show() {
            label.text = if (pct < 0) getString(R.string.widget_bg_designed) else getString(R.string.widget_bg_pct, pct)
            slider.contentDescription = label.text
        }
        fun repaint() {
            show()
            card.visibility = if (seeThrough == null) View.VISIBLE else View.GONE
            for ((style, view) in previews) { runCatching { look(style).reapply(this, view) }; quiet(view) }
        }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, byUser: Boolean) { if (byUser) { pct = value * 10; repaint() } }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        reset.setOnClickListener { pct = -1; slider.progress = 10; repaint() }
        card.addView(label)
        card.addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (48 * dp).toInt()))
        card.addView(reset)

        // the three looks: a tap anywhere on one adds the widget. Liquid Glass is shown light or dark as the phone is now
        val glass = if (night) Style.LIQUID_DARK else Style.LIQUID
        for ((style, name, wall) in listOf(Triple(Style.PAPER, R.string.style_classic, 0xFF8A9BAD.toInt()),
                Triple(Style.ROUNDED, R.string.style_rounded, 0xFF8A9BAD.toInt()),
                Triple(glass, R.string.style_glass, if (night) 0xFF14213A.toInt() else 0xFF4F8F86.toInt()))) {
            val preview = runCatching { look(style).apply(this, list) }.getOrNull() ?: continue
            quiet(preview)
            previews.add(style to preview)
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                contentDescription = getString(name)
                isClickable = true
                isFocusable = true
                setOnClickListener { choose(style) }
                addView(FrameLayout(this@WidgetSetup).apply {
                    setBackgroundColor(wall)
                    setPadding(pad, pad, pad, pad)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS // the card names it
                    addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (72 * dp).toInt()))
                })
                addView(TextView(this@WidgetSetup).apply { setText(name); textSize = 16f; setPadding(0, pad / 2, 0, pad / 2); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
        }

        // Background: closed until asked for
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val group = RadioGroup(this)
        fun radio(text: Int, value: Style?) = RadioButton(this).apply {
            setText(text)
            minHeight = (48 * dp).toInt()
            isChecked = seeThrough == value
            setOnClickListener { seeThrough = value; repaint() }
        }
        group.addView(radio(R.string.widget_card_designed, null))
        group.addView(radio(R.string.widget_see_white, Style.WHITE))
        group.addView(radio(R.string.widget_see_dark, Style.DARK))
        panel.addView(group)
        panel.addView(card)
        val row = TextView(this).apply {
            text = getString(R.string.widget_background) + " ›"
            textSize = 16f
            minHeight = (48 * dp).toInt()
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val opening = panel.visibility != View.VISIBLE
                panel.visibility = if (opening) View.VISIBLE else View.GONE
                text = getString(R.string.widget_background) + if (opening) " ⌄" else " ›"
            }
        }
        list.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
        list.addView(panel)
        repaint()
        setContentView(ScrollView(this).apply { addView(list) })
    }
}
