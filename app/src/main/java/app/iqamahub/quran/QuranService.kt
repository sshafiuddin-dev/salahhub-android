package app.iqamahub.quran

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import app.iqamahub.Quiet
import app.iqamahub.MainActivity
import app.iqamahub.AutoPlay
import app.iqamahub.Page
import app.iqamahub.R
import app.iqamahub.car.CarService
import org.json.JSONObject

/**
 * The phone's side of the page's Quran player: the media notification, the lock-screen and headset controls, and a
 * foreground service so the app keeps playing with the screen off. The page still plays the audio and decides what comes
 * next (quran.js); it reports what is playing through window.IqamaApp.media(), and the buttons here go back to it as
 * window.iqamaMedia(). Ends when the page says nothing is loaded, on Stop or a swipe, or after 10 minutes paused.
 */
class QuranService : Service() {
    companion object {
        private const val ID = 3
        private const val CHANNEL = "quran"
        private const val CMD = "cmd"
        private const val IDLE_MS = 10 * 60_000L

        private var instance: QuranService? = null
        private var pending: JSONObject? = null

        /** Whether a recitation is playing now: the WebView must then not be paused when the app goes to the background. */
        val playing get() = instance?.isPlaying == true

        /** Whether the page has a recitation loaded, playing or paused. */
        val loaded get() = instance != null

        /** What the page reported: {state: playing|paused|none, title, artist, position, duration, rate} (seconds). */
        fun update(ctx: Context, json: String) {
            val o = try { JSONObject(json) } catch (e: Exception) { return }
            val s = instance
            if (s != null) s.show(o)
            else if (o.optString("state") == "playing") { pending = o; ctx.startForegroundService(Intent(ctx, QuranService::class.java)) }
        }

        fun stop() { instance?.stopSelf() }
    }

    private lateinit var session: MediaSession
    private val handler = Handler(Looper.getMainLooper())
    private val idle = Runnable { stopSelf() }
    private var isPlaying = false
    private var foreground = false
    private var lastTitle = ""
    private var lastArtist = ""

    /** The question's Play: the same as the notification's Play button (onStartCommand, past the check). */
    private fun playIntent() = PendingIntent.getService(this, 15, Intent(this, QuranService::class.java).putExtra(CMD, "play"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        AutoPlay.watch(this)
        session = MediaSession(this, "quran").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (Quiet.justSent()) return
                    // a speaker or stereo connecting sends Play by itself: ask first (AutoPlay); the page keeps its place either way
                    if (!isPlaying && AutoPlay.automatic(this@QuranService)) return AutoPlay.ask(this@QuranService, lastTitle, lastArtist, playIntent())
                    send("play")
                }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) = send("play") // a voice "play ...": carry on the recitation
                override fun onPause() { if (!Quiet.justSent()) send("pause") }
                override fun onSkipToNext() = send("next")
                override fun onSkipToPrevious() = send("prev")
                override fun onSeekTo(pos: Long) = send("seek", pos / 1000.0)
                override fun onStop() { send("pause"); stopSelf() }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (val cmd = intent?.getStringExtra(CMD)) {
            null -> show(pending ?: JSONObject().put("state", "playing").put("title", getString(R.string.app_name)))
            "stop" -> { send("pause"); stopSelf() }
            else -> { if (cmd == "play") AutoPlay.answered(this); send(cmd) }
        }
        pending = null
        return START_NOT_STICKY
    }

    /** A button: to the page, or, with no page open to play anything, the player ends. */
    private fun send(cmd: String, arg: Double? = null) {
        if (!Page.media(cmd, arg)) stopSelf()
    }

    private fun show(o: JSONObject) {
        val state = o.optString("state")
        if (state != "playing" && state != "paused") return stopSelf()
        if (state == "playing" && !isPlaying) CarService.phonePlays() // one recitation at a time: the phone's Play stops the car's
        isPlaying = state == "playing"
        val title = o.optString("title").ifEmpty { getString(R.string.app_name) }
        val artist = o.optString("artist")
        lastTitle = title; lastArtist = artist
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, (o.optDouble("duration", 0.0).takeIf { it.isFinite() } ?: 0.0).times(1000).toLong())
            .build()) // shortcut: no surah painting on the lock screen yet, add it when the app can fetch the page's image
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO)
            .setState(if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                (o.optDouble("position", 0.0).takeIf { it.isFinite() } ?: 0.0).times(1000).toLong(),
                if (isPlaying) o.optDouble("rate", 1.0).toFloat() else 0f)
            .build())
        val n = notification(title, artist)
        if (!foreground) {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, n)
            foreground = true
        } else getSystemService(NotificationManager::class.java).notify(ID, n)
        handler.removeCallbacks(idle)
        if (!isPlaying) handler.postDelayed(idle, IDLE_MS)
    }

    private fun button(icon: Int, label: Int, cmd: String, code: Int): Notification.Action {
        val pi = PendingIntent.getService(this, code, Intent(this, QuranService::class.java).putExtra(CMD, cmd),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), pi).build()
    }

    private fun notification(title: String, artist: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_quran), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 14, Intent(this, QuranService::class.java).putExtra(CMD, "stop"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(open)
            .setDeleteIntent(stop) // swiped away while paused: the player ends
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)
            .addAction(button(android.R.drawable.ic_media_previous, R.string.previous, "prev", 11))
            .addAction(if (isPlaying) button(android.R.drawable.ic_media_pause, R.string.pause, "pause", 12)
                else button(android.R.drawable.ic_media_play, R.string.play, "play", 12))
            .addAction(button(android.R.drawable.ic_media_next, R.string.next, "next", 13))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(idle)
        session.release()
        if (instance === this) instance = null
        isPlaying = false
        super.onDestroy()
    }
}
