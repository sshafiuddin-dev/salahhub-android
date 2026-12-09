package app.iqamahub.alarms

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import org.json.JSONObject

/**
 * Quiets the phone for salah (Settings, Adhan and alerts, Silence the phone) and puts it back afterwards.
 * One exact alarm is kept for the next start or end of a window (SilencePlan). At the start the phone's ringer and
 * Do Not Disturb are noted, then changed; at the end they are put back, but only if the user has not changed them
 * in between, so a choice made during salah is kept. The app's own adhan and alerts still sound: they play as alarms.
 */
object Silence {
    const val TICK = "app.iqamahub.SILENCE"
    private const val PREFS = "silence"

    // device-protected, as Alarms: a restart during salah still puts the phone back once the window ends
    private fun prefs(ctx: Context): SharedPreferences =
        ctx.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Silent and Do Not Disturb need the user's leave (Android's "Do Not Disturb access"); Vibrate does not. */
    fun allowed(ctx: Context): Boolean = ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    /** The page's hand-over (the same one Alarms keeps): take its "silence" part and act on it now. */
    fun save(ctx: Context, json: String) {
        val s = try { JSONObject(json).optJSONObject("silence")?.toString() } catch (e: Exception) { null }
        prefs(ctx).edit().putString("plan", s).apply()
        tick(ctx)
    }

    /** Quiet the phone or put it back, whichever is due now, then set the alarm for the next change. */
    fun tick(ctx: Context) {
        val p = prefs(ctx)
        val plan = SilencePlan.parse(p.getString("plan", null))
        val now = System.currentTimeMillis()
        val active = p.getBoolean("active", false)
        val due = SilencePlan.inside(plan, now) != null
        if (due && !active && plan != null) quiet(ctx, p, plan.mode)
        else if (!due && active) restore(ctx, p)
        schedule(ctx, SilencePlan.nextEdge(plan, now))
    }

    private fun quiet(ctx: Context, p: SharedPreferences, mode: String) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val prevRinger = am.ringerMode
        val prevFilter = nm.currentInterruptionFilter
        try {
            when (mode) {
                "vibrate" -> if (prevRinger == AudioManager.RINGER_MODE_NORMAL) am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                "silent" -> am.ringerMode = AudioManager.RINGER_MODE_SILENT
                "dnd" -> if (prevFilter == NotificationManager.INTERRUPTION_FILTER_ALL) nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }
        } catch (e: SecurityException) {
            return // no Do Not Disturb access: Settings says so on the page; nothing changed, nothing to put back
        }
        p.edit().putBoolean("active", true).putString("mode", mode)
            .putInt("prevRinger", prevRinger).putInt("prevFilter", prevFilter)
            .putInt("setRinger", am.ringerMode).putInt("setFilter", nm.currentInterruptionFilter).apply()
    }

    private fun restore(ctx: Context, p: SharedPreferences) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // only what this app set: if the user changed the sound during salah, leave their choice alone
        val untouched = am.ringerMode == p.getInt("setRinger", -1) && nm.currentInterruptionFilter == p.getInt("setFilter", -1)
        if (untouched) try {
            if (p.getString("mode", "") == "dnd") nm.setInterruptionFilter(p.getInt("prevFilter", NotificationManager.INTERRUPTION_FILTER_ALL))
            else am.ringerMode = p.getInt("prevRinger", AudioManager.RINGER_MODE_NORMAL)
        } catch (e: SecurityException) {
            // access taken away during salah: the user puts the sound back themselves
        }
        p.edit().putBoolean("active", false).apply()
    }

    private fun schedule(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 2, Intent(ctx, AlarmReceiver::class.java).setAction(TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (at == null) return am.cancel(pi)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) // exact alarms taken away (Android 12): a little late
        }
    }
}
