package app.iqamahub.alarms

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import app.iqamahub.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

/**
 * The full-screen alarm: both dates, the time, and Snooze and Stop, drawn in the page's theme from the "look" it sent
 * (colours as #RRGGBB or #AARRGGBB). Shows over the lock screen and turns the screen on.
 */
class WakeActivity : Activity() {
    private var look = JSONObject()
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WakeService.onQuiet = { finish() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val json = WakeService.ringing ?: return finish()
        show(try { JSONObject(json) } catch (e: Exception) { JSONObject() })
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) WakeService.onQuiet = null
        super.onDestroy()
    }

    private fun color(a: JSONArray?, i: Int, fallback: String): Int =
        try { Color.parseColor(a?.optString(i).takeUnless { it.isNullOrEmpty() } ?: fallback) } catch (e: Exception) { Color.parseColor(fallback) }

    private fun font(bold: Boolean, display: Boolean): Typeface = try {
        when {
            look.optString("font") == "hand" -> Typeface.createFromAsset(assets, if (bold) "fonts/kalam-bold.ttf" else "fonts/kalam.ttf")
            display -> Typeface.Builder(assets, "fonts/newsreader.ttf").setFontVariationSettings(if (bold) "'wght' 600" else "'wght' 500").build()
            else -> Typeface.createFromAsset(assets, if (bold) "fonts/plex-semibold.ttf" else "fonts/plex.ttf")
        } ?: Typeface.DEFAULT
    } catch (e: Exception) {
        Typeface.DEFAULT
    }

    /** A card or button skin [fill, border, text]; returns the text colour. */
    private fun skin(v: View, name: String, fill: String, border: String, ink: String): Int {
        val a = look.optJSONArray(name)
        v.background = GradientDrawable().apply {
            setColor(color(a, 0, fill))
            cornerRadius = look.optInt("radius", 24) * dp
            setStroke(px(1), color(a, 1, border))
        }
        return color(a, 2, ink)
    }

    private fun text(value: String, sp: Float, ink: Int, face: Typeface) = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(ink)
        typeface = face
        gravity = Gravity.CENTER
    }

    private fun show(alarm: JSONObject) {
        look = alarm.optJSONObject("look") ?: JSONObject()
        val bg = look.optJSONArray("bg")
        val top = color(bg, 0, "#F3EDE1")
        val bottom = color(bg, 1, "#F3EDE1")
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(20), px(20), px(20))
        }
        val wide = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        fun gap(h: Int) = column.addView(Space(this), LinearLayout.LayoutParams(1, px(h)))

        val dates = text(alarm.optString("date"), 17f, Color.BLACK, font(false, false))
        dates.setTextColor(skin(dates, "card", "#FBF8F1", "#CFC4AE", "#1C1914"))
        dates.setPadding(px(14), px(14), px(14), px(14))
        column.addView(dates, wide)
        gap(12)

        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(28), px(16), px(28)) }
        val ink = skin(hero, "hero", "#00000000", "#00000000", "#1C1914")
        hero.addView(text(DateFormat.getTimeFormat(this).format(Date()), 80f, ink, font(false, true)).apply { maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(32, 88, 2, TypedValue.COMPLEX_UNIT_SP) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(110)))
        hero.addView(text(alarm.optString("title", "Tahajjud"), 34f, ink, font(true, true)), wide)
        val until = WakePlan.inWords(System.currentTimeMillis(), alarm.optLong("fajr"))
        val sub = listOf(alarm.optString("sub"), until).filter { it.isNotEmpty() }.joinToString(", ")
        hero.addView(text(sub, 17f, ink, font(false, false)), wide)
        column.addView(hero, wide)

        column.addView(Space(this), LinearLayout.LayoutParams(1, 0, 1f))
        gap(12)

        fun button(label: String, name: String, height: Int, sp: Float, fill: String, fg: String, action: String) = Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            typeface = font(true, false)
            stateListAnimator = null
            minHeight = px(height)
            setTextColor(skin(this, name, fill, "#CFC4AE", fg))
            // a ring the TV remote's focus shows on
            foreground = getDrawable(android.util.TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            setOnClickListener { startService(Intent(this@WakeActivity, WakeService::class.java).setAction(action)) }
            column.addView(this, wide)
        }
        val minutes = (WakePlan.snoozeMs(alarm) / 60_000).toInt()
        val snooze = button(getString(R.string.snooze_minutes, minutes), "snooze", 96, 22f, "#1C1914", "#F3EDE1", WakeService.SNOOZE)
        gap(12)
        button(getString(R.string.stop), "button", 64, 20f, "#00000000", "#1C1914", WakeService.STOP)

        // a tablet or TV keeps the column narrow enough to read; a short (landscape) screen scrolls
        val width = minOf(resources.displayMetrics.widthPixels, px(520))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))
            addView(FrameLayout(context).apply { addView(column, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL)) })
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
        snooze.requestFocus()
    }
}
