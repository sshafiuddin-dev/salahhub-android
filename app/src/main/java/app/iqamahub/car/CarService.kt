package app.iqamahub.car

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.service.media.MediaBrowserService
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.alarms.Alarms
import app.iqamahub.widget.Weather
import app.iqamahub.widget.WidgetPlan
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread

/**
 * IqamaHub in Android Auto, as a media app: folders the car lists, and items it plays.
 * - Next prayer and weather, Prayer times: read aloud (the widgets' times and weather, see Alarms and Weather).
 * - Quran: the favourites and playlists the page hands over (saveLibrary), and every reciter by letter, from
 *   mp3quran.net's lists as the web app reads them (CarQuran); streamed by this service itself, since the page is not
 *   running in the car, a surah after another, stepping aside for an alert or directions and carrying on after.
 */
class CarService : MediaBrowserService() {
    companion object {
        private const val ROOT = "root"
        private const val TIMES = "times"
        private const val NEXT = "next"
        private const val NEXT_RECITER = "next-reciter"
        private const val ART = 512 // px, the playing screen's artwork
        private const val ROW = "row:"
        private const val NOTE = 4
        private const val CHANNEL = "quran" // the same channel as the phone's Quran player (QuranService)
        private const val API = "https://mp3quran.net/api/v3/"
        private const val WEEK = 7 * 24 * 3600_000L
        // Who may browse: Android Auto, the phone's own media controls, and this app. Others get nothing (the times say where you are).
        private val CALLERS = setOf("com.google.android.projection.gearhead", "com.android.systemui")

        private fun prefs(ctx: Context) = ctx.createDeviceProtectedStorageContext().getSharedPreferences("car", Context.MODE_PRIVATE)

        /** The page's Quran library (quran.js toApp): favourites, playlists and riwayah, kept for the car. */
        fun saveLibrary(ctx: Context, json: String) = prefs(ctx).edit().putString("quran", json).apply()
    }

    private lateinit var session: MediaSession
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: Pair<String, String>? = null // said once the speech engine is ready: (title, text)

    @Volatile private var catalog: Catalog? = null
    private var player: MediaPlayer? = null
    private var queue: List<Track> = emptyList()
    private var at = 0
    private var focus: AudioFocusRequest? = null
    private var pausedByFocus = false
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "car").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) = play(mediaId)
                // the car's Play: carry on the recitation if there is one, else read the next prayer
                override fun onPlay() { if (player != null) resume() else play(NEXT) }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) = play(NEXT) // "play IqamaHub" by voice
                override fun onPause() { tts?.stop(); pause() }
                override fun onStop() = stopAll()
                override fun onSkipToNext() = go(at + 1)
                override fun onSkipToPrevious() { if ((player?.currentPosition ?: 0) > 5_000) player?.seekTo(0) else go(at - 1) }
                override fun onSeekTo(pos: Long) { player?.seekTo(pos.toInt()); show() }
                override fun onCustomAction(action: String, extras: Bundle?) { if (action == NEXT_RECITER) nextReciter() }
            })
            setPlaybackState(state(PlaybackState.STATE_STOPPED))
            isActive = true
        }
        sessionToken = session.sessionToken
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            tts?.setAudioAttributes(media)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = session.setPlaybackState(state(PlaybackState.STATE_STOPPED))
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = session.setPlaybackState(state(PlaybackState.STATE_STOPPED))
            })
            pending?.let { (title, text) -> speak(title, text) }
            pending = null
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        foreground() // started to keep a recitation playing with the phone locked
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAll()
        tts?.shutdown()
        session.release()
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? =
        if (clientUid == Process.myUid() || clientPackageName in CALLERS) BrowserRoot(ROOT, null) else null

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        when (parentId) {
            ROOT -> result.sendResult(mutableListOf(
                item(NEXT, "Next prayer and weather", "Read aloud", playable = true, icon = R.drawable.ic_car_speak),
                item(TIMES, "Prayer times", "Today's adhan and iqama", playable = false, icon = R.drawable.ic_car_clock),
                item("fav", "Quran: favourites", "Your favourite recitations and reciters", playable = false, icon = R.drawable.ic_car_star),
                item("lists", "Quran: playlists", "Your playlists", playable = false, icon = R.drawable.ic_car_list),
                item("rec", "Quran: reciters", "Every reciter, A to Z", playable = false, icon = R.drawable.ic_car_mic),
            ))
            TIMES -> result.sendResult((today()?.rows.orEmpty()).mapIndexed { i, r ->
                item("$ROW$i", r.name, if (r.i.isNotEmpty() && r.i != r.a) "${r.a} · iqama ${r.i}" else r.a, playable = true)
            }.toMutableList())
            else -> {
                result.detach() // the reciters' lists may need fetching first
                thread {
                    val c = catalog()
                    result.sendResult(if (c == null) mutableListOf(item("none", "The Quran list could not load", "Check the phone's connection", playable = false))
                    else CarQuran.children(c, library(), parentId).map { item(it.id, it.title, it.sub, it.playable) }.toMutableList())
                }
            }
        }
    }

    private fun library() = CarQuran.library(prefs(this).getString("quran", null))

    /** mp3quran's three lists, as the web app fetches them; kept on the phone for a week, and used older when offline. */
    @Synchronized private fun catalog(): Catalog? {
        catalog?.let { return it }
        fun get(name: String, path: String): String? {
            val f = File(filesDir, "mp3quran-$name.json")
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < WEEK) return f.readText()
            return try {
                val http = (URL(API + path).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }
                val text = try { http.inputStream.bufferedReader().use { it.readText() } } finally { http.disconnect() }
                f.writeText(text)
                text
            } catch (e: Exception) {
                if (f.exists()) f.readText() else null
            }
        }
        val s = get("suwar", "suwar?language=eng") ?: return null
        val r = get("reciters", "reciters?language=eng") ?: return null
        val w = get("riwayat", "riwayat?language=eng") ?: return null
        return try { CarQuran.catalog(s, r, w).also { catalog = it } } catch (e: Exception) { null }
    }

    // The car takes a row's icon or a recitation's artwork as a picture: the app's drawing, made into one at the size
    // Android Auto asks for (128 px for a row; larger for the playing screen's artwork)
    private val icons = HashMap<Int, Bitmap>()
    private fun bitmap(res: Int, size: Int = 128): Bitmap = icons.getOrPut(res) {
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b -> getDrawable(res)!!.apply { setBounds(0, 0, size, size); draw(Canvas(b)) } }
    }

    private fun today() = WidgetPlan.today(WidgetPlan.days(Alarms.plan(this)), LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    private fun item(id: String, title: String, sub: String, playable: Boolean, icon: Int? = null) = MediaBrowser.MediaItem(
        MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).apply { icon?.let { setIconBitmap(bitmap(it)) } }.build(),
        if (playable) MediaBrowser.MediaItem.FLAG_PLAYABLE else MediaBrowser.MediaItem.FLAG_BROWSABLE)

    private fun play(id: String) {
        val now = System.currentTimeMillis()
        when {
            id == NEXT -> { stopPlayer(); speak("Next prayer", CarText.next(WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), now), now, Weather.line(this))) }
            id.startsWith(ROW) -> { stopPlayer(); today()?.rows?.getOrNull(id.removePrefix(ROW).toIntOrNull() ?: -1)?.let { speak(it.name, CarText.row(it)) } }
            else -> thread {
                val c = catalog()
                if (c == null) { main.post { speak("Quran", "The Quran list could not load. Check the phone's connection.") }; return@thread }
                val (q, i) = CarQuran.queue(c, library(), id)
                main.post { if (q.isNotEmpty()) { queue = q; go(i) } }
            }
        }
    }

    // ---- Reading aloud ----
    private fun speak(title: String, text: String) {
        if (!ttsReady) { pending = title to text; return } // the engine starts up the first time; it is said as soon as it can
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, text).build())
        session.setPlaybackState(state(PlaybackState.STATE_PLAYING))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "said")
    }

    // ---- The recitation ----
    /** Plays track [i] of the queue; past the end, the recitation is over. */
    private fun go(i: Int) {
        if (queue.isEmpty()) return
        if (i !in queue.indices) return stopAll()
        tts?.stop()
        at = i
        val t = queue[i]
        stopPlayer()
        if (!takeFocus()) return
        player = MediaPlayer().apply {
            setAudioAttributes(media)
            setWakeMode(this@CarService, PowerManager.PARTIAL_WAKE_LOCK)
            setOnPreparedListener { it.start(); meta(t, it.duration.toLong()); show() } // with its length, the car shows it and moves the bar
            setOnCompletionListener { go(at + 1) }
            setOnErrorListener { _, _, _ -> go(at + 1); true } // a recitation that will not play: the next one
            try { setDataSource(t.url); prepareAsync() } catch (e: Exception) { main.post { go(at + 1) } }
        }
        meta(t, null)
        session.setPlaybackState(state(PlaybackState.STATE_BUFFERING))
        try { startForegroundService(Intent(this, CarService::class.java)) } catch (e: Exception) {} // Android may refuse from the background; it still plays while the car is connected
    }

    /** What the car shows for a recitation: title, reciter, the app's picture and, once known, the length. */
    private fun meta(t: Track, duration: Long?) {
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, t.sub).putString(MediaMetadata.METADATA_KEY_MEDIA_ID, t.id)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bitmap(R.mipmap.ic_launcher, ART))
            .apply { if (duration != null && duration > 0) putLong(MediaMetadata.METADATA_KEY_DURATION, duration) }.build())
    }

    /** This surah by the next reciter, from its beginning (reciters' speeds differ, so the same time would land mid-ayah). */
    private fun nextReciter() {
        val t = queue.getOrNull(at) ?: return
        val n = CarQuran.nextReciter(catalog ?: return, library(), t.id) ?: return
        queue = queue.toMutableList().apply { set(at, n) }
        go(at)
    }

    private fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        show()
    }

    private fun resume() {
        if (player == null || !takeFocus()) return
        pausedByFocus = false
        player?.start()
        show()
    }

    private fun takeFocus(): Boolean {
        val am = getSystemService(AudioManager::class.java)
        val req = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(media)
            .setOnAudioFocusChangeListener { change -> main.post { onFocus(change) } }.build().also { focus = it }
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    // An alert or directions (transient): pause, then carry on. Another app taking over for good: stay paused.
    private fun onFocus(change: Int) {
        val p = player ?: return
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (p.isPlaying) { p.pause(); pausedByFocus = true; show() }
            AudioManager.AUDIOFOCUS_GAIN -> if (pausedByFocus) { pausedByFocus = false; p.start(); show() }
            AudioManager.AUDIOFOCUS_LOSS -> { pausedByFocus = false; pause() }
        }
    }

    private fun stopPlayer() {
        player?.release()
        player = null
    }

    private fun stopAll() {
        tts?.stop()
        stopPlayer()
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        pausedByFocus = false
        session.setPlaybackState(state(PlaybackState.STATE_STOPPED))
        stopForeground(STOP_FOREGROUND_REMOVE)
        foregroundShown = false
        stopSelf() // only stops the started part: the car stays connected to the service
    }

    /** The car's and lock screen's view of the recitation, and the notification that keeps it playing. */
    private fun show() {
        val p = player ?: return
        val playing = try { p.isPlaying } catch (e: Exception) { false }
        session.setPlaybackState(state(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, (try { p.currentPosition } catch (e: Exception) { 0 }).toLong()))
        if (foregroundShown) foreground()
    }

    private var foregroundShown = false

    private fun foreground() {
        val t = queue.getOrNull(at) ?: return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_quran), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(t.title)
            .setContentText(t.sub)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NOTE, n)
        foregroundShown = true
    }

    private fun state(s: Int, position: Long = PlaybackState.PLAYBACK_POSITION_UNKNOWN) = PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_PLAY_FROM_SEARCH)
        .setState(s, position, if (s == PlaybackState.STATE_PLAYING) 1f else 0f)
        // a recitation gets a Next reciter button beside skip; reading aloud does not
        .apply { if (player != null) addCustomAction(PlaybackState.CustomAction.Builder(NEXT_RECITER, getString(R.string.car_next_reciter), R.drawable.ic_car_mic).build()) }
        .build()
}
