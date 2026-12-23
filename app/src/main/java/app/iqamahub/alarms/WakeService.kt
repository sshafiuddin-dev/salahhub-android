package app.iqamahub.alarms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.text.format.DateFormat
import app.iqamahub.Quiet
import app.iqamahub.Page
import app.iqamahub.R
import org.json.JSONObject
import java.util.Date

/** Rings the wake-up alarm over and over until Stop or Snooze; snoozes itself after WakePlan.RING_MS with no answer. */
class WakeService : Service() {
    companion object {
        private const val ALARM = "alarm"
        const val STOP = "app.iqamahub.WAKE_STOP"
        const val SNOOZE = "app.iqamahub.WAKE_SNOOZE"
        private const val CHANNEL = "wake"
        private const val RINGING = 2
        const val AFTER = 3 // the snoozed, or unanswered, notification
        /** The alarm now ringing, for its screen; null when quiet. */
        var ringing: String? = null
            private set
        /** The ringing screen, told to close when the ringing ends some other way. */
        var onQuiet: (() -> Unit)? = null

        fun ring(ctx: Context, alarm: String) {
            ctx.startForegroundService(Intent(ctx, WakeService::class.java).putExtra(ALARM, alarm))
        }

        private fun channel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_wake), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }

        /** The notification left while snoozed ([at] set, with Turn off) or after giving up ([at] null). */
        fun after(ctx: Context, alarm: JSONObject, at: Long?) {
            channel(ctx)
            val title = alarm.optString("title", "Tahajjud")
            val head = if (at != null) ctx.getString(R.string.wake_snoozed, title, DateFormat.getTimeFormat(ctx).format(Date(at)))
                else ctx.getString(R.string.wake_missed, title)
            val line = listOf(alarm.optString("date"), alarm.optString("sub")).filter { it.isNotEmpty() }.joinToString(" · ")
            val b = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(head).setContentText(line)
                .setStyle(Notification.BigTextStyle().bigText(line)).setCategory(Notification.CATEGORY_ALARM).setOnlyAlertOnce(true)
            if (at != null) b.setOngoing(true).addAction(Notification.Action.Builder(null, ctx.getString(R.string.turn_off), WakeReceiver.off(ctx)).build())
            try { ctx.getSystemService(NotificationManager::class.java).notify(AFTER, b.build()) } catch (e: SecurityException) {}
        }
    }

    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var lock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val new = intent?.getStringExtra(ALARM)
        val alarm = try { JSONObject(new ?: ringing ?: "{}") } catch (e: Exception) { JSONObject() }
        // every start must go to the foreground at once, even one that will only stop
        val n = notification(alarm)
        if (Build.VERSION.SDK_INT >= 29) startForeground(RINGING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(RINGING, n)
        when {
            intent?.action == STOP -> finish()
            intent?.action == SNOOZE -> { if (ringing != null) snooze(alarm, false) else finish() }
            new != null -> start(new, alarm)
            else -> finish()
        }
        return START_NOT_STICKY
    }

    private fun start(json: String, alarm: JSONObject) {
        release()
        ringing = json
        WakeReceiver.cancel(this) // a snooze still waiting is replaced by this ringing
        Page.media("interrupt")
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iqamahub:wake")
            .apply { acquire(WakePlan.RING_MS + 60_000) }
        handler.postDelayed({ snooze(alarm, true) }, WakePlan.RING_MS)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        Quiet.start(this, "wake", mute = true)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build()
            .also { getSystemService(AudioManager::class.java).requestAudioFocus(it) }
        val sound = alarm.optString("sound").takeIf { it in AlarmPlan.SOUNDS && it != "bismillah" } ?: "beep"
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setWakeMode(this@WakeService, PowerManager.PARTIAL_WAKE_LOCK)
                assets.openFd("audio/$sound.${if (sound == "beep") "wav" else "mp3"}").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            // no sound: the screen and notification still show, and it still snoozes itself
        }
    }

    private fun snooze(alarm: JSONObject, unanswered: Boolean) {
        val at = WakePlan.nextRing(alarm, System.currentTimeMillis(), unanswered)
        if (at != null) WakeReceiver.set(this, alarm.toString(), at)
        after(this, alarm, at)
        finish()
    }

    private fun notification(alarm: JSONObject): Notification {
        channel(this)
        fun action(a: String, code: Int) = PendingIntent.getService(this, code, Intent(this, WakeService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        val screen = PendingIntent.getActivity(this, 2, Intent(this, WakeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val minutes = (WakePlan.snoozeMs(alarm) / 60_000).toInt()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(alarm.optString("title", "Tahajjud"))
            .setContentText(listOf(alarm.optString("date"), alarm.optString("sub")).filter { it.isNotEmpty() }.joinToString(" · "))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(Notification.Action.Builder(null, getString(R.string.snooze_minutes, minutes), action(SNOOZE, 3)).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), action(STOP, 4)).build())
            .build()
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }

    private fun finish() {
        if (ringing != null) Page.media("resume")
        ringing = null
        release()
        Quiet.end(this, "wake")
        onQuiet?.invoke()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        ringing = null
        release()
        Quiet.end(this, "wake")
        super.onDestroy()
    }
}
