package app.iqamahub.alarms

import android.app.Notification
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
import app.iqamahub.R

/** Plays one alert sound from assets/audio, with a notification to stop it. Pauses other audio while it plays. */
class AdhanService : Service() {
    companion object {
        private const val SOUND = "sound"
        private const val TEXT = "text"
        private const val STOP = "app.iqamahub.STOP"
        /** Short sounds wait their turn: they never cut a recording off. */
        val SHORT = setOf("beep", "bismillah")

        fun play(ctx: Context, sound: String, text: String) {
            ctx.startForegroundService(Intent(ctx, AdhanService::class.java).putExtra(SOUND, sound).putExtra(TEXT, text))
        }
    }

    private var player: MediaPlayer? = null
    /** The message on the notification: the playing alert's, plus any that came while it played. */
    private var text = ""
    private var focus: AudioFocusRequest? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sound = intent?.getStringExtra(SOUND)
        val new = intent?.getStringExtra(TEXT).orEmpty()
        val keep = player != null && sound in SHORT // a recording is playing: the short sound waits, its message joins
        if (new.isNotEmpty()) text = if (keep && text.isNotEmpty()) "$text\n$new" else new
        // every start must go to the foreground at once, even one that will only stop
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(Alarms.NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(Alarms.NOTE, n)
        when {
            intent?.action == STOP || sound == null || sound !in AlarmPlan.SOUNDS -> finish()
            keep -> Unit
            else -> start(sound)
        }
        return START_NOT_STICKY
    }

    private fun start(sound: String) {
        release()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val am = getSystemService(AudioManager::class.java)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build().also { am.requestAudioFocus(it) }
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setWakeMode(this@AdhanService, PowerManager.PARTIAL_WAKE_LOCK)
                assets.openFd("audio/$sound.${if (sound == "beep") "wav" else "mp3"}").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { finish() }
                setOnErrorListener { _, _, _ -> finish(); true }
                prepare()
                // the recording says more: only 5.5 to 6.6 s, where "Bismillah" is said on its own, as on the page
                if (sound == "bismillah") { seekTo(5_500); handler.postDelayed({ finish() }, 1_100) }
                start()
            }
        } catch (e: Exception) {
            finish()
        }
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, AdhanService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Alarms.note(this, text.ifEmpty { getString(R.string.app_name) })
            .setOngoing(true)
            .setContentIntent(stop) // tapping it stops the sound too
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun finish() {
        release()
        if (text.isEmpty()) stopForeground(STOP_FOREGROUND_REMOVE)
        else {
            // the sound is over: the same notification turns into the alert's message, without Stop, then is let go of,
            // so it stays and can be swiped away (posting a second one after letting go did not show on the Edge 30)
            try { getSystemService(NotificationManager::class.java).notify(Alarms.NOTE, Alarms.message(this, text)) } catch (e: SecurityException) {}
            stopForeground(STOP_FOREGROUND_DETACH)
        }
        text = ""
        stopSelf()
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }
}
