package app.iqamahub.alarms

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.widget.Weather
import app.iqamahub.widget.Widgets
import java.io.File

/**
 * Keeps one system alarm set for the next alert. When it goes off, every alert due rings (message and sound),
 * and the alarm moves on to the one after. What to ring comes from the page (see AlarmPlan), saved here so it
 * works with the app closed, after a restart and after an update.
 */
object Alarms {
    const val CHANNEL = "alerts"
    private const val PREFS = "alarms"
    private const val PLAN = "plan"
    private const val LAST = "last"
    /** An alert more than this late (the phone was off) is dropped, as on the page. */
    private const val LATE_MS = 90_000L

    // Kept in storage the system can read before the phone is first unlocked after a restart, so Fajr rings even then.
    // Older builds kept it in normal storage: moved over once, the first time it can be read.
    private fun prefs(ctx: Context): SharedPreferences {
        val dp = ctx.createDeviceProtectedStorageContext()
        if (File(ctx.dataDir, "shared_prefs/$PREFS.xml").exists()) dp.moveSharedPreferencesFrom(ctx, PREFS)
        return dp.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The page's hand-over: keep it and set the alarm for its first alert. */
    fun save(ctx: Context, json: String) {
        prefs(ctx).edit().putString(PLAN, json).apply()
        // the wake-up alarm turned off (or alerts altogether): a snooze still waiting goes too
        if (AlarmPlan.alerts(json, System.currentTimeMillis()).none { it.wake != null }) WakeReceiver.cancel(ctx)
        schedule(ctx)
        Silence.save(ctx, json) // the same hand-over says when to quiet the phone for salah
        Weather.fromPage(ctx, json) // the page's weather reading, fresher than the hourly fetch
        Widgets.update(ctx) // the same hand-over carries the widgets' prayer times, cards and Ramadan date
        Countdown.schedule(ctx) // and the times for the status-bar countdown
    }

    /** The page's last hand-over (alerts and prayer times), or null before the first. */
    fun plan(ctx: Context): String? = prefs(ctx).getString(PLAN, null)

    /** Whether the page has asked for any alert at all, to know when to ask for the notification permission. */
    fun any(ctx: Context): Boolean = next(ctx) != null

    private fun next(ctx: Context): Alert? {
        val p = prefs(ctx)
        val after = maxOf(System.currentTimeMillis(), p.getLong(LAST, 0))
        return AlarmPlan.alerts(p.getString(PLAN, null), after).firstOrNull()
    }

    /** Sets (or clears) the system alarm for the next alert. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val fire = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val a = next(ctx) ?: return am.cancel(fire)
        // An alarm-clock alarm rings on time even when the phone is idle, and may start the sound service from the background.
        // It shows the alarm icon in the status bar; the icon opens the app.
        val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(a.at, show), fire)
        } catch (e: SecurityException) {
            // Android 12 lets the user take exact alarms away (13+ grants USE_EXACT_ALARM): ring a few minutes late rather than never
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a.at, fire)
        }
    }

    /** The alarm went off: ring what is due now, then set the next one. */
    fun fire(ctx: Context) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val after = maxOf(now - LATE_MS, p.getLong(LAST, 0))
        val due = AlarmPlan.alerts(p.getString(PLAN, null), after).filter { it.at <= now + 1_000 }
        p.edit().putLong(LAST, now + 1_000).apply()
        // the wake-up alarm rings on its own; anything else due at the same moment is only a message
        due.firstOrNull { it.wake != null }?.let { w ->
            WakeService.ring(ctx, WakePlan.withLook(w.wake!!, p.getString(PLAN, null)))
            val others = due.filter { it.wake == null }
            if (others.isNotEmpty()) notify(ctx, others.joinToString("\n") { AlarmPlan.noteLine(it) })
            return schedule(ctx)
        }
        // Fajr has come: a wake-up alarm still ringing or snoozed makes way for its adhan
        if (due.any { it.kind == "adhan" && it.key == "fajr" }) {
            if (WakeService.ringing != null) ctx.startService(Intent(ctx, WakeService::class.java).setAction(WakeService.STOP))
            WakeReceiver.cancel(ctx)
        }
        // in the car (Android Auto), an adhan is said aloud and played through the car, the recitation pausing for it
        val adhan = due.firstOrNull { it.kind == "adhan" && it.key in AlarmPlan.PRAYERS }
        if (adhan != null && app.iqamahub.car.CarService.inCar(ctx)) {
            val plan = p.getString(PLAN, null)
            // "Nothing in the car": no voice and no sound from the phone either, which the car would pick up
            if (!AlarmPlan.carOff(plan)) app.iqamahub.car.CarService.adhan(ctx, adhan.text, AlarmPlan.carSound(plan, adhan.key))
            notify(ctx, due.joinToString("\n") { AlarmPlan.noteLine(it) })
        } else if (due.isNotEmpty()) {
            val text = due.joinToString("\n") { AlarmPlan.noteLine(it) }
            // a recording takes over; a short sound only plays when nothing else is (AdhanService decides)
            val sound = due.firstOrNull { it.sound != null && it.sound !in AdhanService.SHORT }?.sound ?: due.firstNotNullOfOrNull { it.sound }
            // one notification per alert: with a sound, the player's own (with Stop), which stays as the message afterwards
            if (sound != null) AdhanService.play(ctx, sound, text) else notify(ctx, text)
        }
        schedule(ctx)
    }

    fun channel(ctx: Context) {
        val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null) // the app plays the chosen sound itself; a message-only alert stays silent, as on the page
        }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** The alert's notification id: the sound player shows it while playing, then leaves the message under the same id. */
    const val NOTE = 1

    /** An alert's notification: its message as the title (the app's name is already in the header); a second alert below it. */
    fun note(ctx: Context, text: String): Notification.Builder {
        channel(ctx)
        val rest = text.substringAfter('\n', "")
        return Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(text.substringBefore('\n'))
            .apply { if (rest.isNotEmpty()) setContentText(rest).setStyle(Notification.BigTextStyle().bigText(rest)) }
            .setCategory(Notification.CATEGORY_ALARM)
    }

    /** The alert's message on its own: tapping it opens the app, and it can be swiped away. */
    fun message(ctx: Context, text: String): Notification {
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return note(ctx, text).setContentIntent(open).setAutoCancel(true).build()
    }

    private fun notify(ctx: Context, text: String) {
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(NOTE, message(ctx, text))
        } catch (e: SecurityException) {
            // no notification permission: the sound still plays
        }
    }
}
