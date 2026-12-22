package app.iqamahub.alarms

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import app.iqamahub.MainActivity
import org.json.JSONObject

/** The snoozed wake-up alarm: its own system alarm, and Turn off. Not exported, so only this app can stop or ring it. */
class WakeReceiver : BroadcastReceiver() {
    companion object {
        private const val RING = "app.iqamahub.WAKE_RING"
        private const val OFF = "app.iqamahub.WAKE_OFF"
        private const val ALARM = "alarm"
        private const val AT = "at"

        // readable before the first unlock after a restart, like the alarm plan
        private fun prefs(ctx: Context): SharedPreferences = ctx.createDeviceProtectedStorageContext().getSharedPreferences("wake", Context.MODE_PRIVATE)

        private fun intent(ctx: Context, action: String) = PendingIntent.getBroadcast(ctx, if (action == RING) 5 else 6,
            Intent(ctx, WakeReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun off(ctx: Context): PendingIntent = intent(ctx, OFF)

        fun set(ctx: Context, alarm: String, at: Long) {
            prefs(ctx).edit().putString(ALARM, alarm).putLong(AT, at).apply()
            arm(ctx, at)
        }

        private fun arm(ctx: Context, at: Long) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), intent(ctx, RING))
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(ctx, RING))
            }
        }

        /** After a restart or a clock change the system has forgotten the snooze: set it again (at once if it is overdue). */
        fun restore(ctx: Context) {
            val p = prefs(ctx)
            if (p.getString(ALARM, null) != null) arm(ctx, p.getLong(AT, 0))
        }

        /** Forget a waiting snooze and take its notification away. */
        fun cancel(ctx: Context) {
            prefs(ctx).edit().clear().apply()
            ctx.getSystemService(AlarmManager::class.java).cancel(intent(ctx, RING))
            ctx.getSystemService(NotificationManager::class.java).cancel(WakeService.AFTER)
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val alarm = prefs(ctx).getString(ALARM, null)
        cancel(ctx)
        if (intent.action != RING || alarm == null) return
        // a restart can leave it long overdue: after Fajr there is nothing left to wake for
        val fajr = try { JSONObject(alarm).optLong("fajr") } catch (e: Exception) { 0L }
        if (fajr == 0L || System.currentTimeMillis() < fajr + WakePlan.RING_MS) WakeService.ring(ctx, alarm)
    }
}
