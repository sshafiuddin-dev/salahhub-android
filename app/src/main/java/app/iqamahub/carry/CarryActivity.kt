package app.iqamahub.carry

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import app.iqamahub.AutoPlay
import app.iqamahub.R
import app.iqamahub.car.CarService
import app.iqamahub.quran.QuranService

/** "Carry on … ?" over whatever is on screen, the lock screen too: Play or Skip. Unanswered, it leaves the notification. */
class CarryActivity : Activity() {
    companion object { const val OPEN_MS = 30_000L }

    private val handler = Handler(Looper.getMainLooper())
    private var surah = ""
    private var detail = ""
    private val unanswered = Runnable {
        AutoPlay.quiet(0)
        if (!QuranService.playing && !CarService.playing) AutoPlay.ask(this, surah, detail, BtConnect.play(this))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        surah = intent.getStringExtra("title") ?: return finish()
        detail = intent.getStringExtra("detail") ?: ""
        AutoPlay.answered(this) // a notification the speaker's own Play left: the popup asks instead
        AutoPlay.quiet(OPEN_MS)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply { setColor(getColor(R.color.paper)); cornerRadius = dp(16).toFloat() }
            addView(line("IqamaHub · speaker connected", 12f, R.color.muted, 0))
            addView(line("Carry on $surah?", 20f, R.color.ink, 8))
            addView(line(detail, 14f, R.color.muted, 2))
            addView(button("Play", R.drawable.ic_play, true) { AutoPlay.answered(this@CarryActivity); BtConnect.playNow(this@CarryActivity) })
            addView(button("Skip", R.drawable.ic_car_skip, false) { AutoPlay.answered(this@CarryActivity) })
        }
        setContentView(card)
        window.setLayout(dp(300), WRAP_CONTENT)
        handler.postDelayed(unanswered, OPEN_MS)
    }

    override fun onDestroy() {
        handler.removeCallbacks(unanswered)
        super.onDestroy()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun line(text: String, size: Float, color: Int, top: Int) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(getColor(color)); gravity = Gravity.CENTER
        setPadding(0, dp(top), 0, 0)
    }

    /** The app's pill buttons (DESIGN.md, Buttons): 44 dp, filled for the main action, with an icon. */
    private fun button(label: String, icon: Int, main: Boolean, act: () -> Unit): View = LinearLayout(this).apply {
        val color = getColor(if (main) R.color.paper else R.color.ink)
        gravity = Gravity.CENTER
        minimumHeight = dp(44)
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); if (main) setColor(getColor(R.color.ink)) else setStroke(dp(1), getColor(R.color.ink)) }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (main) 16 else 8) }
        addView(TextView(this@CarryActivity).apply {
            text = label; textSize = 16f; setTextColor(color)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(color)
            compoundDrawablePadding = dp(6)
            gravity = Gravity.CENTER_VERTICAL
        })
        isFocusable = true; isClickable = true
        contentDescription = label
        setOnClickListener { act(); finish() }
    }
}
