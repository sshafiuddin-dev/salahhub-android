package app.iqamahub.alarms

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.widget.WidgetPlan
import org.json.JSONObject

/**
 * The last hour before each adhan and iqama, in the status bar and on the lock screen: an ongoing, silent notification with
 * a live countdown, and a green ring that empties with the minutes left (the browser tab's icon does the same). Set from the
 * page's switch (Settings, Adhan and alerts, "Countdown in the status bar"); the ring is redrawn every 5 minutes.
 */
object Countdown {
    const val TICK = "app.iqamahub.COUNTDOWN"
    private const val CHANNEL = "countdown"
    private const val ID = 9
    private const val HOUR = 60 * 60_000L
    private const val STEP = 5 * 60_000L
    private const val GREEN = 0xFF1B6B52.toInt()

    /** The page's switch: on unless turned off. */
    fun on(plan: String?): Boolean = try { JSONObject(plan ?: "{}").optBoolean("countdown", true) } catch (e: Exception) { true }

    /** Shows or clears the countdown for now, and sets the next time to look again. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val tick = PendingIntent.getBroadcast(ctx, 9, Intent(ctx, AlarmReceiver::class.java).setAction(TICK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val plan = Alarms.plan(ctx)
        val now = System.currentTimeMillis()
        val next = if (on(plan)) WidgetPlan.next(WidgetPlan.days(plan), now) else null
        if (next == null) { am.cancel(tick); nm.cancel(ID); return }
        val start = next.at - HOUR
        val wake = if (now < start) { nm.cancel(ID); start } else { show(ctx, nm, next, now); minOf(now + STEP, next.at + 1_000) }
        // a few minutes late is fine for a countdown that ticks by itself; exact only when the phone allows it anyway
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wake, tick)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wake, tick)
    }

    private fun show(ctx: Context, nm: NotificationManager, n: app.iqamahub.widget.Next, now: Long) {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_countdown), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val mins = ((n.at - now + 59_999) / 60_000).toInt().coerceIn(1, 60)
        val what = if (n.iqama) "${n.row.name} iqama" else "${n.row.name} adhan"
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setLargeIcon(ring(ctx, mins))
            .setContentTitle(what)
            .setContentText("at ${if (n.iqama) n.row.i else n.row.a}")
            .setUsesChronometer(true).setChronometerCountDown(true).setWhen(n.at).setShowWhen(true)
            .setProgress(60, mins, false)
            .setColor(GREEN)
            .setOngoing(true).setOnlyAlertOnce(true) // the channel is low importance: no sound or pop-up
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setTimeoutAfter(n.at - now + 1_000)
            .setContentIntent(open)
            .build())
    }

    /** The green ring with the minutes left in it, as the browser tab's icon draws it. */
    private fun ring(ctx: Context, mins: Int): Bitmap {
        val px = (64 * ctx.resources.displayMetrics.density).toInt()
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val w = px * 0.11f
        val r = RectF(w, w, px - w, px - w)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND }
        c.drawArc(r, 0f, 360f, false, p.apply { color = 0x40888888 })
        c.drawArc(r, -90f, 360f * mins / 60, false, p.apply { color = GREEN })
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN; textAlign = Paint.Align.CENTER; textSize = px * (if (mins > 9) 0.36f else 0.42f); typeface = Typeface.DEFAULT_BOLD }
        c.drawText("$mins", px / 2f, px / 2f - (t.descent() + t.ascent()) / 2, t)
        return b
    }
}
