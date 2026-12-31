package app.iqamahub.car

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.speech.tts.TextToSpeech
import androidx.media.MediaBrowserServiceCompat
import android.speech.tts.UtteranceProgressListener
import app.iqamahub.Quiet
import app.iqamahub.MainActivity
import app.iqamahub.R
import app.iqamahub.AutoPlay
import app.iqamahub.Page
import app.iqamahub.alarms.AlarmPlan
import app.iqamahub.alarms.Alarms
import app.iqamahub.widget.Weather
import app.iqamahub.widget.WidgetPlan
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * IqamaHub in Android Auto, as a media app: folders the car lists, and items it plays.
 * - Next prayer and weather, Prayer times: read aloud (the widgets' times and weather, see Alarms and Weather).
 * - Quran: the favourites and playlists the page hands over (saveLibrary), and every reciter by letter, from
 *   mp3quran.net's lists as the web app reads them (CarQuran); streamed by this service itself, since the page is not
 *   running in the car, a surah after another, stepping aside for an alert or directions and carrying on after.
 * - One recitation at a time with the phone's player: it moves here on connecting, and Play on the phone pauses the car.
 * - The playing screen: the Kaaba or Masjid an-Nabawi painting (Makki or Madani surah), Up next, and buttons for Next
 *   reciter, Favourite, Repeat and 30 seconds back. Where you stopped, and how far into each surah, is kept, so the car
 *   offers to carry on, and the rows show what is part listened.
 */
class CarService : MediaBrowserServiceCompat() {
    companion object {
        private const val ROOT = "root"
        private const val TIMES = "times"
        private const val NEXT = "next"
        private const val NEXT_RECITER = "next-reciter"
        private const val FAV = "fav-track"
        private const val FAV_RECITER = "fav-reciter"
        private const val REPEAT = "repeat"
        private const val TRAVEL = "travel-dua" // the riding dua's button: the full travel dua
        private const val DUA = "dua:" // a dua to play: dua:096 riding, dua:097 travel (RideDua)
        private const val AUTO = "com.google.android.projection.gearhead"
        private const val RIDE_GAP = 30 * 60_000L
        private const val CONNECT_PLAY_MS = 15_000L // a Play this soon after connecting is the car's own, not a tap
        private const val SKIP = "skip-carry"

        private var running: CarService? = null
        private const val PHONE = "app.iqamahub.PHONE_PLAYER"
        // The service is exported (Android Auto binds to it), so any app can also start it with a command. Every command this app
        // sends carries this install's secret; onStartCommand ignores one without it.
        private const val TOKEN = "k"
        private fun token(ctx: Context): String {
            val p = ctx.createDeviceProtectedStorageContext().getSharedPreferences("car-key", Context.MODE_PRIVATE)
            return p.getString(TOKEN, null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString(TOKEN, it).apply() }
        }
        private fun ownIntent(ctx: Context, action: String) = Intent(ctx, CarService::class.java).setAction(action).putExtra(TOKEN, token(ctx))
        private const val BUTTON = "app.iqamahub.PLAYER_BUTTON"
        // handed over here, not in the Intent: the service is exported, so another app could write an extra
        private var fromPage: JSONObject? = null

        /** What the player last told the page (report). */
        @Volatile var lastReport = ""
            private set

        /** The phone's Quran tab controlling this player: load, queue, play, pause, seek, rate, repeat, stop. */
        fun fromPhone(ctx: Context, json: String) {
            val o = try { JSONObject(json) } catch (e: Exception) { return }
            if (o.optString("cmd") != "load") { running?.let { s -> s.main.post { s.command(o) } }; return }
            if (CarQuran.phoneQueue(o) == null) return
            fromPage = o
            ctx.startForegroundService(ownIntent(ctx, PHONE))
        }

        /** The recitation loaded now, as its title and its second line, for the widget (null with no player). */
        val nowPlaying: Pair<String, String>? get() = running?.takeIf { it.player != null }?.let { r -> r.queue.getOrNull(r.at)?.let { it.title to it.sub } }

        /** A player is loaded (playing or paused), so previous and next mean something. */
        val loaded get() = running?.player != null

        /**
         * The Quran widget's lists: favourite recitations, or playlists (each as its first recitation, which plays the rest after it). Only what plays on a tap;
         * null while the Quran list has never been loaded on this phone (it is kept from the first time the player or the car used it).
         */
        fun widgetRows(ctx: Context, tab: Int): List<Node>? {
            val c = cachedCatalog(ctx) ?: return null
            val lib = CarQuran.library(prefs(ctx).getString("quran", null))
            return when (tab) {
                0 -> CarQuran.children(c, lib, "fav").filter { it.playable }
                1 -> { // favourite reciters: the surah on now (or last played) in their voice; if they have no recitation of it, their first surah (the widget cannot open the app from a tap)
                    val cur = currentTrackId(ctx)?.split(':')?.mapNotNull { it.toIntOrNull() }
                    val surah = cur?.getOrNull(1)
                    val rw = cur?.getOrNull(0)?.let { c.moshaf[it]?.rewaya }
                    lib.favR.mapNotNull { id -> c.reciters.firstOrNull { it.id == id } }.mapNotNull { r ->
                        val all = r.moshaf.mapNotNull { c.moshaf[it] }
                        val m = all.filter { surah != null && surah in it.surahs }.let { h -> h.firstOrNull { it.rewaya == rw } ?: h.firstOrNull() }
                        val (mo, s) = if (m != null) m to surah!! else all.filter { it.surahs.isNotEmpty() }.let { h -> (h.firstOrNull { it.rewaya == rw } ?: h.firstOrNull()) }?.let { it to it.surahs.min() } ?: return@mapNotNull null
                        Node("m:${mo.id}/t:${mo.id}:$s", r.name, "$s. ${c.surahs[s] ?: ""}", true)
                    }
                }
                else -> CarQuran.children(c, lib, "lists").mapNotNull { n -> CarQuran.children(c, lib, n.id).firstOrNull { it.playable }?.let { Node(it.id, n.title, n.sub, true) } }
            }
        }

        /** The recitation loaded now, or else the last one played ("moshaf:surah"). */
        private fun currentTrackId(ctx: Context): String? =
            running?.takeIf { it.player != null }?.let { r -> r.queue.getOrNull(r.at)?.id }
                ?: lastPlace(ctx)?.let { l -> l.optJSONArray("ids")?.optString(l.optInt("at"))?.takeIf { CarQuran.TRACK.matches(it) } }

        private var cached: Pair<Long, Catalog>? = null
        private fun cachedCatalog(ctx: Context): Catalog? {
            val fs = listOf("suwar", "reciters", "riwayat").map { File(ctx.filesDir, "mp3quran-$it.json") }
            if (fs.any { !it.exists() }) return null
            val stamp = fs.sumOf { it.lastModified() }
            cached?.takeIf { it.first == stamp }?.let { return it.second }
            return try { CarQuran.catalog(fs[0].readText(), fs[1].readText(), fs[2].readText()).also { cached = stamp to it } } catch (e: Exception) { null }
        }
        private val PLAYABLE = Regex("^(fav/t:\\d+:\\d{1,3}|m:\\d+/t:\\d+:\\d{1,3}|list:[^/]{1,80}/(t:\\d+:\\d{1,3}|s:\\d{1,3}))$")

        /** The Quran widget's buttons: prev, next, toggle. */
        fun widgetButton(ctx: Context, button: String) = ownIntent(ctx, WIDGET).putExtra("button", button)
        private const val WIDGET = "app.iqamahub.WIDGET_BUTTON"

        val playing get() = running?.player?.let { runCatching { it.isPlaying }.getOrDefault(false) } == true

        /** The last recitation, the newer of the car's and the phone player's; null if never played. */
        fun lastPlace(ctx: Context): JSONObject? = CarQuran.newerLast(ownLast(ctx), prefs(ctx).getString("quran", null))

        fun carryOn(ctx: Context) = ownIntent(ctx, CARRY)

        /** A Bluetooth speaker just connected: have this player's session ready (paused) before the speaker's own Play, so that Play comes here and is asked about. */
        fun hold(ctx: Context) = ownIntent(ctx, HOLD)
        private const val HOLD = "app.iqamahub.HOLD"

        private const val CARRY = "app.iqamahub.CARRY_ON"
        private const val RECENT = "recent" // the last recitation, which the car offers to carry on
        private const val RETRY = "app.iqamahub.CAR_RETRY"
        // Android Auto's keys: how a folder's rows are laid out, how far each recitation is listened, and an error's button
        private const val STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val STYLE_GRID = 2
        private const val PLAYED = "android.media.extra.PLAYBACK_STATUS"
        private const val PLAYED_SHARE = "androidx.media.MediaItem.Extras.COMPLETION_PERCENTAGE"
        private const val ERROR_LABEL = "android.media.extras.ERROR_RESOLUTION_ACTION_LABEL"
        private const val ERROR_INTENT = "android.media.extras.ERROR_RESOLUTION_ACTION_INTENT"
        private const val TILE = 96 // px, a reciter's tile in a folder
        private const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED" // the car shows its search button
        private const val GROUP = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT" // rows with the same value sit under one heading
        private const val RETRY_LIST = "retry:" // a folder that could not load, opened again
        private const val DOWNLOAD = "dl:" // Download for the car, at the top of Favorites and of each playlist
        private const val DOWNLOADED = "android.media.extra.DOWNLOAD_STATUS" // the car's small download mark on a row
        private const val STATUS_DOWNLOADED = 2
        private const val ART = 512 // px, the playing screen's artwork
        private const val ROW = "row:"
        private const val NOTE = 4
        private const val CHANNEL = "quran"
        private const val API = "https://mp3quran.net/api/v3/"
        private const val WEEK = 7 * 24 * 3600_000L
        // Who may browse: Android Auto, the phone's own media controls, and this app. Others get nothing (the times say where you are).
        private val CALLERS = setOf("com.google.android.projection.gearhead", "com.android.systemui")

        private fun prefs(ctx: Context) = ctx.createDeviceProtectedStorageContext().getSharedPreferences("car", Context.MODE_PRIVATE)

        /** The page's Quran library (quran.js toApp): favourites, playlists and riwayah, kept for the car. */
        fun saveLibrary(ctx: Context, json: String) = prefs(ctx).let { p ->
            p.edit().putString("quran", CarQuran.withFavs(json, p.getString("favOps", null))).apply() // a car heart the page has not seen yet stays
            app.iqamahub.widget.Widgets.quran(ctx) // the widget's lists follow
        }

        /** Where the car last stopped (keep), for the phone's Carry on card; null if it never played. */
        fun ownLast(ctx: Context): JSONObject? = try { prefs(ctx).getString("last", null)?.let { JSONObject(it) } } catch (e: Exception) { null }

        private const val ADHAN = "app.iqamahub.CAR_ADHAN"

        /** Whether the phone is connected to Android Auto now: the car app library's own check, asked of Android Auto. */
        fun inCar(ctx: Context): Boolean = try {
            ctx.contentResolver.query(Uri.parse("content://androidx.car.app.connection"), arrayOf("CarConnectionState"), null, null, null)
                ?.use { c -> c.moveToFirst() && c.getInt(0) != 0 } ?: false
        } catch (e: Exception) { false }

        /** An adhan while driving (Alarms.fire): say [text], then play [sound] through the car. */
        fun adhan(ctx: Context, text: String, sound: String) {
            try { ctx.startForegroundService(ownIntent(ctx, ADHAN).putExtra("text", text).putExtra("sound", sound)) } catch (e: Exception) {}
        }

        /** Favourites changed with the car's heart since the page last asked, as [[id, on], ...]; the page takes them into its own. */
        fun takeFavChanges(ctx: Context): String {
            val p = prefs(ctx)
            return (p.getString("favOps", null) ?: "[]").also { p.edit().remove("favOps").apply() }
        }
    }

    private lateinit var session: MediaSessionCompat
    // The car's folders follow the phone's favorites and playlists; the library is also saved for the place, so compare them
    private var shelf: String? = null
    private val onStore = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "quran") refreshShelf() }
    private fun refreshShelf() {
        val l = library()
        val now = "${l.favR}${l.favT}${l.lists}"
        if (now == shelf) return
        val first = shelf == null
        shelf = now
        if (first) return
        notifyChildrenChanged("fav"); notifyChildrenChanged("lists")
        l.lists.forEach { notifyChildrenChanged("list:${it.id}") }
        repaint() // the playing screen's heart
    }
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
    private var repeat = 0 // 0 off, 1 this surah, 2 the list (CarQuran.after)
    private var fromPhone = false // the queue came from the phone's Quran tab
    private var phoneRate = 1f
    private var tries = 0 // at a dropped recitation
    private var again: Runnable? = null // the next try
    private var retry: (() -> Unit)? = null // what Try again (or Play) does after an error
    // The adhan in the car: what is said and played, the recording's player, and whether the recitation carries on after
    private var adhanText: String? = null
    private var adhanSound = "makkah"
    private var adhanPlayer: MediaPlayer? = null
    private var duaPlayer: MediaPlayer? = null
    private var duaNum: String? = null // the dua playing: RideDua.RIDING or TRAVEL
    private var duaThen = false // the next prayer is said after it
    private var backTo: (() -> Unit)? = null // after the dua (and the next prayer said): the screen as it was before
    private var resumeAfter = false
    private var adhanWaiting = false // said as soon as the speech engine has started
    private var carry = false // the phone was playing on connecting: its recitation continues here after the dua and prayer
    private var offering = false // the Carry on screen: paused, with Skip
    private var connectedAt = -CONNECT_PLAY_MS
    private var playIgnored = false
    // While a recitation plays, where it is is kept every few seconds: for carrying on, and the rows' part-listened bars
    private val keeper = object : Runnable { override fun run() { keep(); report(); main.postDelayed(this, 10_000) } }
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    // The Bluetooth or wired output went away: pause, so the recitation does not jump to the phone's speaker.
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { if (player?.isPlaying == true) pause() }
    }

    override fun onCreate() {
        super.onCreate()
        AutoPlay.watch(this)
        running = this
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        session = MediaSessionCompat(this, "car").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) = play(mediaId)
                // the car's Play: carry on the recitation if there is one, else read the next prayer
                // after an error it tries again; with nothing loaded it carries on the last recitation, if there is one
                override fun onPlay() {
                    if (Quiet.justSent()) return
                    // Android Auto may press Play itself on connecting: the dua comes first, and with nothing playing the screen waits for a tap
                    if (duaPlayer != null || carry) return
                    if (!playIgnored && SystemClock.elapsedRealtime() - connectedAt < CONNECT_PLAY_MS && inCar(this@CarService)) { playIgnored = true; return }
                    // a Bluetooth stereo (not Android Auto, where a Play is a tap) connecting sends Play by itself: ask first (AutoPlay)
                    if (player?.isPlaying != true && retry == null && !inCar(this@CarService) && AutoPlay.automatic(this@CarService)) return askCarryOn()
                    val r = retry; when { r != null -> r(); player != null -> resume(); last() != null -> resumeLast(); else -> play(NEXT) } }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) = voice(query) // "Hey Google, play Surah Al-Mulk on IqamaHub"
                override fun onPause() { if (Quiet.justSent()) return; cancelRetry(); carry = false; if (duaPlayer != null) return endDua(); if (adhanText != null) return endAdhan(); tts?.stop(); pause() } // Stop during the adhan: the recitation carries on
                override fun onStop() { cancelRetry(); carry = false; if (duaPlayer != null) endDua() else if (adhanText != null) endAdhan() else stopAll() }
                override fun onSkipToNext() = go(reachable(at + 1, 1))
                override fun onSkipToPrevious() { if ((player?.currentPosition ?: 0) > 5_000) player?.seekTo(0) else go(reachable(at - 1, -1)) }
                override fun onSeekTo(pos: Long) { player?.seekTo(pos.toInt()); show() }
                override fun onSkipToQueueItem(id: Long) = go(id.toInt()) // a surah picked in Up next
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        NEXT_RECITER -> nextReciter()
                        FAV -> toggleFav()
                        FAV_RECITER -> reciterOf(queue.getOrNull(at)?.id)?.let { toggleFav("r:$it") }
                        REPEAT -> { repeat = (repeat + 1) % 3; prefs(this@CarService).edit().putInt("repeat", repeat).apply(); show() }
                        TRAVEL -> { val then = carry; carry = false; duaThen = false; endDua(); carry = then; dua(RideDua.TRAVEL, false) }
                        SKIP -> { // the place is kept: only the screen is cleared
                            offering = false
                            session.setMetadata(MediaMetadataCompat.Builder().build())
                            session.setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED))
                        }
                    }
                }
            })
            setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED))
            setQueueTitle("Up next")
            isActive = true
        }
        repeat = prefs(this).getInt("repeat", 0)
        refreshShelf()
        prefs(this).registerOnSharedPreferenceChangeListener(onStore)
        showLast()
        sessionToken = session.sessionToken
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            tts?.setAudioAttributes(media)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (id == "adhan") main.post { playAdhan() } else main.post { val b = backTo; backTo = null; if (b != null) b() else session.setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED)); Quiet.end(this@CarService, "car", resume = !carry) } }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = session.setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED))
            })
            pending?.let { (title, text) -> speak(title, text) }
            pending = null
            if (adhanWaiting) main.post { sayAdhan() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != null && intent.getStringExtra(TOKEN) != token(this)) { // not sent by this app
            if (!foregroundShown) stopSelf(startId) // a startForegroundService from another app must not leave this one waiting to show itself
            return START_NOT_STICKY
        }
        if (intent?.action == HOLD) {
            // the session was made active in onCreate; make it the newest again (the speaker's Play goes to the newest) unless something is playing
            if (player == null && adhanText == null && duaPlayer == null) { session.isActive = false; session.isActive = true; showLast() }
            return START_NOT_STICKY
        }
        if (intent?.action == CARRY) { // the question's Play, with the app open or not
            AutoPlay.answered(this)
            if (player == null) adhanNote("Carrying on your recitation") else foreground() // at once, as for the adhan below
            main.post { if (player != null && last()?.optBoolean("phone") != true) resume() else resumeLast() }
            return START_NOT_STICKY
        }
        if (intent?.action == PHONE) {
            if (player == null) adhanNote("Quran") else foreground() // at once, as for the adhan below
            fromPage?.let { o -> fromPage = null; main.post { command(o) } }
            return START_NOT_STICKY
        }
        if (intent?.action == WIDGET) { // a tap on the Quran widget is the person's own: no "Carry on?" question as for a speaker's Play
            val b = intent.getStringExtra("button")
            // started as a foreground service (the widget's buttons are): show the media notification at once, as the phone's Quran tab does, so the system's players
            // (the shade, the lock screen, a phone's outer screen) show what plays. It is replaced by the recitation's own when that starts.
            if (!foregroundShown) try { if (player == null) adhanNote("Quran") else foreground() } catch (e: Exception) {}
            main.postDelayed({ if (player == null && duaPlayer == null && adhanText == null && foregroundShown) stopAll() }, 20_000) // nothing started: take the placeholder away
            main.post {
                val t = session.controller.transportControls
                when {
                    b == "toggle" && player?.isPlaying == true -> t.pause()
                    b == "toggle" -> { carry = false; if (player != null) resume() else if (last() != null) resumeLast() }
                    b == "play" -> intent.getStringExtra("id")?.takeIf { PLAYABLE.matches(it) }?.let { play(it) } // a row of the widget's list
                    player == null -> if (last() != null && (b == "next" || b == "prev")) { carry = false; resumeLast(if (b == "next") 1 else -1) } // no player yet: start from the next or previous
                    b == "next" -> t.skipToNext()
                    b == "prev" -> t.skipToPrevious()
                }
            }
            return START_NOT_STICKY
        }
        if (intent?.action == BUTTON) {
            when (intent.getStringExtra("button")) {
                "prev" -> session.controller.transportControls.skipToPrevious()
                "next" -> session.controller.transportControls.skipToNext()
                "toggle" -> if (playing) session.controller.transportControls.pause() else session.controller.transportControls.play()
            }
            return START_NOT_STICKY
        }
        if (intent?.action == RETRY) { main.post { retry?.invoke() }; return START_NOT_STICKY } // the error's Try again
        if (intent?.action == ADHAN) {
            val text = intent.getStringExtra("text") ?: "Time for salah."
            adhanNote(text) // at once: a service started from the background must show itself within seconds
            main.post { announce(text, intent.getStringExtra("sound") ?: "makkah") }
            return START_NOT_STICKY
        }
        foreground() // started to keep a recitation playing with the phone locked
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (running === this) running = null
        prefs(this).unregisterOnSharedPreferenceChangeListener(onStore)
        runCatching { unregisterReceiver(noisy) }
        duaPlayer?.release(); duaPlayer = null
        Quiet.end(this, "car")
        stopAll()
        tts?.shutdown()
        session.release()
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        if (clientUid != Process.myUid() && clientPackageName !in CALLERS) return null
        if (clientPackageName == AUTO) main.post { onConnect() }
        // the car asks for "recent" when it connects, to offer carrying on: the last recitation, if there is one
        if (rootHints?.getBoolean(BrowserRoot.EXTRA_RECENT) == true) return if (last() != null) BrowserRoot(RECENT, Bundle().apply { putBoolean(BrowserRoot.EXTRA_RECENT, true) }) else null
        return BrowserRoot(ROOT, Bundle().apply { putBoolean(STYLE_SUPPORTED, true); putBoolean(SEARCH_SUPPORTED, true) })
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        when (parentId) {
            // four folders, which the car shows as tabs along the top
            ROOT -> result.sendResult(mutableListOf(
                item(TIMES, "Prayer", "The next prayer and today's times", playable = false, icon = R.drawable.ic_car_clock),
                item("fav", "Favorites", "Your favorite surahs and reciters", playable = false, icon = R.drawable.ic_car_star),
                item("lists", "Playlists", "Your playlists", playable = false, icon = R.drawable.ic_car_list),
                item("rec", "Reciters", "Every reciter, A to Z", playable = false, icon = R.drawable.ic_car_mic),
            ))
            RECENT -> result.sendResult(last()?.let { l -> mutableListOf(item(RECENT, l.optString("title"), l.optString("sub"), playable = true, art = lastSurah(l))) } ?: mutableListOf())
            TIMES -> result.sendResult((listOf(nextRow(),
                item(DUA + RideDua.RIDING, "Dua for riding", "Hisn al-Muslim, then the next prayer", playable = true, icon = R.drawable.ic_car_speak),
                item(DUA + RideDua.TRAVEL, "Dua for travel", "The full dua, for a long trip", playable = true, icon = R.drawable.ic_car_speak)) + today()?.rows.orEmpty().mapIndexed { i, r ->
                item("$ROW$i", r.name, if (r.i.isNotEmpty() && r.i != r.a) "Adhan ${r.a} · Iqama ${r.i}" else "Adhan ${r.a}", playable = true, icon = R.drawable.ic_car_clock)
            }).toMutableList())
            else -> {
                result.detach() // the reciters' lists may need fetching first
                val folder = parentId.removePrefix(RETRY_LIST) // Try again opens the same folder, loading it afresh
                thread {
                    val c = catalog()
                    result.sendResult(if (c == null) mutableListOf(item(RETRY_LIST + folder, "Try again", "The Quran list couldn't load. Check the phone's connection.", playable = false))
                    else if (folder == "fav") favorites(c)
                    else (listOfNotNull(if (folder.startsWith("list:")) downloadRow(c, folder) else null) + CarQuran.children(c, library(), folder).map { node(it) }).toMutableList())
                }
            }
        }
    }

    /** The car's search (typed when parked, spoken while driving): the surah first, then recitations of it, then reciters. */
    override fun onSearch(query: String, extras: Bundle?, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        result.detach()
        thread {
            val c = catalog()
            result.sendResult(if (c == null) mutableListOf(item(RETRY_LIST + "rec", "Try again", "The Quran list couldn't load. Check the phone's connection.", playable = false))
            else CarQuran.search(c, library(), query).map { node(it) }.toMutableList())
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

    // The car takes a row's icon as a picture: the app's drawing, made into one at the size Android Auto asks for (128 px)
    private val icons = HashMap<Int, Bitmap>()
    private fun bitmap(res: Int): Bitmap = icons.getOrPut(res) {
        Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { b -> getDrawable(res)!!.apply { setBounds(0, 0, 128, 128); draw(Canvas(b)) } }
    }

    private fun today() = WidgetPlan.today(WidgetPlan.days(Alarms.plan(this)), LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    /** A row: [icon] a drawing of the app's, [art] a surah (its painting), [tile] a reciter's name (a coloured tile with its initial). */
    private fun item(id: String, title: String, sub: String, playable: Boolean, icon: Int? = null, art: Int? = null, tile: String? = null, extras: Bundle? = null) =
        MediaBrowserCompat.MediaItem(MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setExtras(extras).apply {
            icon?.let { setIconBitmap(bitmap(it)) }
            art?.let { setIconUri(artUri(it)) } // a picture by address: a long folder of surahs would be too big to send as pictures
            tile?.let { setIconBitmap(tile(it)) }
        }.build(), if (playable) MediaBrowserCompat.MediaItem.FLAG_PLAYABLE else MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)

    /** The Prayer tab's first row: the next prayer on screen, so it reads at a glance; tapping it reads it aloud. Updated when it comes. */
    private fun nextRow(): MediaBrowserCompat.MediaItem {
        val now = System.currentTimeMillis()
        val n = WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), now)
        main.removeCallbacks(refreshTimes)
        if (n == null) return item(NEXT, "Next prayer", "Open IqamaHub on your phone to update the times", playable = true, icon = R.drawable.ic_car_speak)
        main.postDelayed(refreshTimes, n.at - now + 1_000)
        val r = n.row
        val sub = listOfNotNull(if (!n.iqama && r.i.isNotEmpty() && r.i != r.a) "Iqama ${r.i}" else null, Weather.line(this)?.substringBefore(" · ")).joinToString(" · ")
        return item(NEXT, "Next: ${r.name}${if (n.iqama) " iqama" else ""} at ${if (n.iqama) r.i else r.a}", sub.ifEmpty { "Tap to hear it" }, playable = true, icon = R.drawable.ic_car_speak)
    }
    private val refreshTimes = Runnable { notifyChildrenChanged(TIMES) }

    /** Favorites under headings: Continue (where you stopped), Surahs, Reciters. */
    private fun favorites(c: Catalog): MutableList<MediaBrowserCompat.MediaItem> {
        val group = { g: String -> Bundle().apply { putString(GROUP, g) } }
        val cont = last()?.let { l ->
            val pos = l.optLong("pos"); val dur = l.optLong("dur")
            item(RECENT, l.optString("title"), "${l.optString("sub").substringBefore(" · ")} · ${CarQuran.progressText(pos, dur)}", playable = true, art = lastSurah(l), extras = group("Continue"))
        }
        return (listOfNotNull(cont, downloadRow(c, "fav")) + CarQuran.children(c, library(), "fav").map { node(it, if (it.playable) "Surahs" else "Reciters") }).toMutableList()
    }

    /** The recitations of a folder that can be kept: its tracks (a surah playlist's reciters are only picked when it plays). */
    private fun keepable(c: Catalog, folder: String): List<Track> =
        CarQuran.children(c, library(), folder).filter { it.playable && it.id.contains("t:") }.mapNotNull { CarQuran.track(c, it.id.substringAfterLast("t:")) }

    /** "Download for the car · 3 of 5 kept on the phone", or nothing when the folder has nothing to keep. */
    private fun downloadRow(c: Catalog, folder: String): MediaBrowserCompat.MediaItem? {
        val ts = keepable(c, folder).takeIf { it.isNotEmpty() } ?: return null
        val kept = ts.count { CarFiles.local(this, it.id) != null }
        val sub = if (kept == ts.size) "All ${ts.size} kept on the phone · they play with no signal" else "$kept of ${ts.size} kept on the phone · works with no signal"
        return item(DOWNLOAD + folder, "Download for the car", sub, playable = true, icon = R.drawable.ic_car_download, extras = if (folder == "fav") Bundle().apply { putString(GROUP, "Continue") } else null)
    }

    /** A Quran row: a surah with its painting, Makki or Madani, and how far it is listened; a reciter as a tile; reciters by letter as a grid. */
    private fun node(n: Node, group: String? = null): MediaBrowserCompat.MediaItem {
        val leaf = n.id.substringAfterLast('/')
        val s = CarQuran.surahOf(leaf)
        if (n.playable && s != null) {
            val (pos, dur) = progress(leaf.removePrefix("t:")) // a surah playlist's "s:" rows have no reciter yet, so nothing listened
            val st = CarQuran.status(pos, dur)
            val sub = (if (CarQuran.isMakki(s)) "Makki" else "Madani") + " · " + when (st) { 1 -> CarQuran.progressText(pos, dur); 2 -> "listened"; else -> n.sub }
            val kept = leaf.startsWith("t:") && CarFiles.local(this, leaf.removePrefix("t:")) != null
            return item(n.id, n.title, sub, true, art = s, extras = Bundle().apply {
                putInt(PLAYED, st); if (st == 1) putDouble(PLAYED_SHARE, pos.toDouble() / dur); group?.let { putString(GROUP, it) }
                if (kept) putLong(DOWNLOADED, STATUS_DOWNLOADED.toLong())
            })
        }
        if (leaf.startsWith("r:")) return item(n.id, n.title, n.sub, n.playable, tile = n.title, extras = group?.let { Bundle().apply { putString(GROUP, it) } })
        return item(n.id, n.title, n.sub, n.playable, extras = if (n.id.startsWith("rec/")) Bundle().apply { putInt(STYLE_BROWSABLE, STYLE_GRID) } else null)
    }

    private fun artRes(surah: Int) = if (CarQuran.isMakki(surah)) R.drawable.art_kaaba else R.drawable.art_nabawi
    private fun artUri(surah: Int): Uri = Uri.parse("android.resource://$packageName/${artRes(surah)}")
    private val paintings = HashMap<Int, Bitmap>()
    /** The playing screen's artwork: the painting at [ART] px. */
    private fun painting(surah: Int): Bitmap = paintings.getOrPut(artRes(surah)) {
        Bitmap.createScaledBitmap(BitmapFactory.decodeResource(resources, artRes(surah)), ART, ART, true)
    }
    private val tiles = HashMap<String, Bitmap>()
    /** A reciter's tile, as the web player's: his initial in a rounded square of his colour. */
    private fun tile(name: String): Bitmap = tiles.getOrPut(name) {
        Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            c.drawRoundRect(0f, 0f, TILE.toFloat(), TILE.toFloat(), TILE * .14f, TILE * .14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CarQuran.ink(name) })
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4EFE4.toInt(); textSize = TILE * .5f; textAlign = Paint.Align.CENTER; typeface = Typeface.SERIF }
            c.drawText(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", TILE / 2f, TILE / 2f - (p.descent() + p.ascent()) / 2, p)
        }
    }

    /** A spoken request (CarQuran.voice): a surah, maybe by a reciter; carry on; the next prayer; or say what it did not catch. */
    private fun voice(query: String?) {
        if (query.isNullOrBlank()) return if (last() != null) resumeLast() else play(NEXT)
        thread {
            val c = catalog()
            val v = CarQuran.voice(c, query)
            main.post {
                when (v) {
                    is CarQuran.Voice.Surah -> {
                        if (c == null) return@post error("No connection. The Quran list couldn't load. Check the phone's connection.") { voice(query) }
                        val (q, i) = CarQuran.surahQueue(c, library(), v.n, v.reciter)
                        if (q.isEmpty()) speak("Quran", "No recitation of that surah was found.") else begin(q, i)
                    }
                    CarQuran.Voice.Continue -> if (last() != null) resumeLast() else play(NEXT)
                    CarQuran.Voice.Prayer -> play(NEXT)
                    CarQuran.Voice.Unknown -> speak("IqamaHub", "Sorry, I didn't catch a surah in $query. Try: play Surah Al-Mulk.")
                }
            }
        }
    }

    private fun play(id: String) {
        carry = false // something was picked
        val now = System.currentTimeMillis()
        when {
            id == NEXT -> { stopPlayer(); speak("Next prayer", CarText.next(WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), now), now, Weather.line(this))) }
            id == RECENT -> resumeLast()
            id.startsWith(DUA) -> { stopPlayer(); endDua(); dua(id.removePrefix(DUA), id == DUA + RideDua.RIDING) }
            id.startsWith(DOWNLOAD) -> thread {
                val c = catalog() ?: run { main.post { error("No connection. The Quran list couldn't load. Check the phone's connection.") { play(id) } }; return@thread }
                val n = CarFiles.download(this, keepable(c, id.removePrefix(DOWNLOAD)))
                main.post { speak("Download for the car", if (n == 0) "These are already kept on the phone." else "Downloading $n surahs to the phone. They will play with no signal.") }
            }
            id.startsWith("q:") -> thread { // a search's surah: by a favourite reciter, as asking by voice
                val c = catalog() ?: run { main.post { error("No connection. The Quran list couldn't load. Check the phone's connection.") { play(id) } }; return@thread }
                val (q, i) = CarQuran.surahQueue(c, library(), id.removePrefix("q:").toIntOrNull() ?: return@thread, null)
                main.post { if (q.isNotEmpty()) begin(q, i) }
            }
            id.startsWith("m:") -> thread { // a favourite reciter's row in the widget: that surah in their voice, one recitation
                val c = catalog() ?: run { main.post { error("No connection. The Quran list couldn't load. Check the phone's connection.") { play(id) } }; return@thread }
                val t = CarQuran.track(c, id.substringAfterLast("t:")) ?: return@thread
                main.post { begin(listOf(t), 0) }
            }
            id.startsWith(ROW) -> { stopPlayer(); today()?.rows?.getOrNull(id.removePrefix(ROW).toIntOrNull() ?: -1)?.let { speak(it.name, CarText.row(it)) } }
            else -> thread {
                val c = catalog()
                if (c == null) { main.post { error("No connection. The Quran list couldn't load. Check the phone's connection.") { play(id) } }; return@thread }
                val (q, i) = CarQuran.queue(c, library(), id)
                main.post { if (q.isNotEmpty()) begin(q, i) }
            }
        }
    }

    /** Something picked in the car: its queue, shuffled if the phone's player is set to shuffle. */
    private fun begin(q: List<Track>, i: Int) {
        fromPhone = false
        val (list, from) = if (library().shuffle) CarQuran.shuffled(q, i) else q to i
        queue = list
        tries = 0
        go(from)
    }

    // ---- The phone's Quran tab, controlling this player ----
    private fun command(o: JSONObject) {
        when (o.optString("cmd")) {
            "load" -> CarQuran.phoneQueue(o)?.let { (q, i) ->
                carry = false; backTo = null; endDua(); if (adhanText != null) endAdhan()
                fromPhone = true; queue = q; tries = 0
                phoneRate = CarQuran.speed(o.optDouble("rate", 1.0))
                repeat = o.optInt("repeat").coerceIn(0, 2)
                go(i, o.optLong("pos").coerceAtLeast(0))
                if (catalog == null) thread { if (catalog() != null) main.post { show() } } // for Other reciter and the reciter's heart
            }
            "queue" -> CarQuran.phoneQueue(o)?.let { (q, _) -> // the list changed: what is playing carries on
                val i = q.indexOfFirst { it.id == queue.getOrNull(at)?.id }
                if (i >= 0) { queue = q; at = i; listQueue(); show() }
            }
            "play" -> resume()
            "pause" -> { cancelRetry(); carry = false; pause(); report() }
            "stop" -> { stopAll(); prefs(this).edit().remove("last").apply() } // closed on the phone: nothing to carry on
            "seek" -> { player?.seekTo(o.optLong("pos").coerceAtLeast(0).toInt()); show() }
            "rate" -> { phoneRate = CarQuran.speed(o.optDouble("rate", 1.0)); player?.let { applyRate(it) }; show() }
            "repeat" -> { repeat = o.optInt("repeat").coerceIn(0, 2); show() }
        }
    }

    private fun speed() = if (fromPhone) phoneRate else library().rate

    // setting a speed on a paused MediaPlayer would start it
    private fun applyRate(p: MediaPlayer) { runCatching { if (p.isPlaying) p.playbackParams = p.playbackParams.setSpeed(speed()) } }

    private fun report(state: String? = null) {
        val p = player
        val s = state ?: if (p == null) "none" else if (runCatching { p.isPlaying }.getOrDefault(false)) "playing" else "paused"
        val ready = p != null && s != "buffering"
        lastReport = JSONObject().put("state", s).put("id", queue.getOrNull(at)?.id ?: "").put("at", at).put("ids", JSONArray(queue.map { it.id }))
            .put("pos", if (ready) runCatching { p!!.currentPosition }.getOrDefault(0) else 0)
            .put("dur", if (ready) runCatching { p!!.duration }.getOrDefault(0) else 0)
            .put("rate", speed().toDouble()).put("repeat", repeat).put("when", System.currentTimeMillis()).toString()
        Page.player(lastReport)
        val shown = "$s ${queue.getOrNull(at)?.id}"
        if (shown != widgetShown) { widgetShown = shown; app.iqamahub.widget.Widgets.quran(this) } // the Quran widget follows the player
    }
    private var widgetShown = ""

    private fun cancelRetry() { again?.let { main.removeCallbacks(it) }; again = null }

    /** The recitation would not load or broke off: try again from the same place a few times, then say so. */
    private fun dropped(t: Track, from: Long) {
        keep()
        val wait = CarQuran.retryWait(tries++) ?: run {
            error("Couldn't play ${t.title}. Check the phone's connection.") { tries = 0; go(at, from) }
            return report("error")
        }
        stopPlayer()
        val r = object : Runnable {
            override fun run() {
                if (adhanText != null || duaPlayer != null) { main.postDelayed(this, 5_000); return } // not over an alert or a dua
                again = null
                go(at, from)
            }
        }
        again = r
        main.postDelayed(r, wait)
        session.setPlaybackState(state(PlaybackStateCompat.STATE_BUFFERING, from))
        report("buffering")
    }

    private fun listQueue() = session.setQueue(queue.mapIndexed { n, q -> MediaSessionCompat.QueueItem(MediaDescriptionCompat.Builder().setMediaId(q.id).setTitle(q.title).setSubtitle(q.sub)
        .apply { CarQuran.surahOf(q.id)?.let { setIconUri(artUri(it)) } }.build(), n.toLong()) })

    // ---- Reading aloud ----
    private fun speak(title: String, text: String) {
        if (!ttsReady) { pending = title to text; return } // the engine starts up the first time; it is said as soon as it can
        offering = false
        session.setMetadata(MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, title).putString(MediaMetadataCompat.METADATA_KEY_ARTIST, text).build())
        session.setPlaybackState(state(PlaybackStateCompat.STATE_PLAYING))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "said")
    }

    // ---- The recitation ----
    /** Plays track [i] of the queue, from [from] ms; past the end, the recitation is over. */
    private fun go(i: Int, from: Long = 0) {
        if (queue.isEmpty()) return
        if (i !in queue.indices) return stopAll()
        tts?.stop()
        Quiet.end(this, "car", resume = false)
        carry = false; offering = false
        keep() // where the one playing got to, before it is let go
        cancelRetry()
        retry = null
        at = i
        val t = queue[i]
        stopPlayer()
        if (!takeFocus()) return
        player = MediaPlayer().apply {
            setAudioAttributes(media)
            setWakeMode(this@CarService, PowerManager.PARTIAL_WAKE_LOCK)
            setOnPreparedListener {
                if (from > 0) it.seekTo(from.toInt())
                tries = 0
                it.start(); applyRate(it); meta(t, it.duration.toLong()); show() // with its length, the car shows it and moves the bar
                main.removeCallbacks(keeper); main.post(keeper)
            }
            setOnCompletionListener {
                keep()
                val n = CarQuran.after(repeat, at, queue.size)
                if (n < 0) { prefs(this@CarService).edit().remove("last").apply(); stopAll(); report("ended") } else go(if (n == at) n else reachable(n, 1)) // the end of the list: nothing to carry on
            }
            setOnErrorListener { mp, _, _ -> dropped(t, runCatching { mp.currentPosition.toLong() }.getOrDefault(0).takeIf { it > 0 } ?: from); true }
            // kept on the phone: plays with no signal. Otherwise it streams, and is kept for next time
            val kept = CarFiles.local(this@CarService, t.id)
            kept?.setLastModified(System.currentTimeMillis()) // played now: the last to make room for others
            try { setDataSource(kept?.path ?: t.url); prepareAsync() } catch (e: Exception) { main.post { error("Couldn't play ${t.title}.") { go(at) } } }
            if (kept == null) CarFiles.download(this@CarService, listOf(t), quiet = true)
        }
        listQueue()
        meta(t, null)
        session.setPlaybackState(state(PlaybackStateCompat.STATE_BUFFERING))
        report("buffering")
        try { startForegroundService(Intent(this, CarService::class.java)) } catch (e: Exception) {} // Android may refuse from the background; it still plays while the car is connected
    }

    /** With no connection, skipping passes over what is not kept on the phone; [i] itself when nothing is. */
    private fun reachable(i: Int, dir: Int): Int {
        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true) return i
        return CarQuran.nextKept(queue.size, i, dir, repeat == 2) { CarFiles.local(this, queue[it].id) != null } ?: i
    }

    /** What the car shows for a recitation: title, reciter, the app's picture and, once known, the length. */
    private fun meta(t: Track, duration: Long?) {
        session.setMetadata(MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, t.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, t.sub).putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, t.id)
            .apply { CarQuran.surahOf(t.id)?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, painting(it)) } }
            .apply { if (duration != null && duration > 0) putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration) }.build())
    }

    /** This surah by the next reciter, from its beginning (reciters' speeds differ, so the same time would land mid-ayah). */
    private fun nextReciter() {
        val t = queue.getOrNull(at) ?: return
        val n = CarQuran.nextReciter(catalog ?: return, library(), t.id) ?: return
        queue = queue.toMutableList().apply { set(at, n) }
        go(at)
    }

    /** The reciter of track [id]; the list is loaded by the time anything is queued. */
    private fun reciterOf(id: String?) = id?.substringBefore(':')?.toIntOrNull()?.let { catalog?.moshaf?.get(it)?.reciterId }

    /** The car's heart: this surah by this reciter in or out of the favourites, kept for the page too (takeFavChanges). */
    private fun toggleFav(id: String? = if (offering) lastId() else queue.getOrNull(at)?.id) {
        if (id == null) return
        val p = prefs(this)
        val (lib, on) = CarQuran.toggleFav(p.getString("quran", null), id)
        val ops = try { JSONArray(p.getString("favOps", "[]")) } catch (e: Exception) { JSONArray() }
        p.edit().putString("quran", lib).putString("favOps", ops.put(JSONArray().put(id).put(on)).toString()).apply()
        Page.media("favs") // an open Quran tab takes it at once (quran.js)
        repaint()
    }

    /** Something would not load: the car shows [message] with Try again, which (as Play) runs [again]. */
    private fun error(message: String, again: () -> Unit) {
        stopPlayer()
        carry = false; offering = false
        retry = { retry = null; again() }
        val tryAgain = PendingIntent.getService(this, 5, ownIntent(this, RETRY), PendingIntent.FLAG_IMMUTABLE)
        session.setPlaybackState(PlaybackStateCompat.Builder().setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_STOP)
            .setState(PlaybackStateCompat.STATE_ERROR, 0, 0f).setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, message)
            .setExtras(Bundle().apply { putString(ERROR_LABEL, getString(R.string.car_try_again)); putParcelable(ERROR_INTENT, tryAgain) }).build())
    }

    // ---- Where you got to ----
    private fun last(): JSONObject? = CarQuran.newerLast(ownLast(this), prefs(this).getString("quran", null)) // the newer of the car's and the phone player's
    private fun lastSurah(l: JSONObject): Int? = l.optJSONArray("ids")?.optString(l.optInt("at"))?.let { CarQuran.surahOf(it) }

    /** How far into recitation [id] (moshaf:surah) you got, and its length, in ms; (0, 0) if never played. */
    private fun progress(id: String): Pair<Long, Long> = try {
        JSONObject(prefs(this).getString("progress", null) ?: "{}").optJSONArray(id)?.let { it.getLong(0) to it.getLong(1) } ?: (0L to 0L)
    } catch (e: Exception) { 0L to 0L }

    private fun lastId(): String? = last()?.let { l -> l.optJSONArray("ids")?.optString(l.optInt("at")) }

    private fun repaint() { if (offering) showLast() else show() }

    /** Keeps where the recitation is: its progress, and the list and place to carry on from. */
    private fun keep() {
        val p = player ?: return
        val t = queue.getOrNull(at) ?: return
        val (pos, dur) = try { p.currentPosition.toLong() to p.duration.toLong() } catch (e: Exception) { return }
        if (dur <= 0) return // not loaded yet
        val prefs = prefs(this)
        val prog = try { JSONObject(prefs.getString("progress", null) ?: "{}") } catch (e: Exception) { JSONObject() }
        prog.put(t.id, JSONArray().put(pos).put(dur)) // shortcut: kept for every recitation ever played, a few kB per hundred; trim if it ever grows large
        prefs.edit().putString("progress", prog.toString()).putString("last", JSONObject().put("ids", JSONArray(queue.map { it.id })).put("at", at)
            .put("pos", pos).put("dur", dur).put("title", t.title).put("sub", t.sub).put("when", System.currentTimeMillis()).toString()).apply()
    }

    /** On connecting: the last recitation shown paused where it stopped, for one tap to carry on (it does not start by itself). */
    private fun showLast() {
        val l = last() ?: return
        val s = lastSurah(l) ?: return
        val pos = l.optLong("pos")
        session.setMetadata(MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, l.optString("title"))
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "${l.optString("sub")} · Continue from ${CarQuran.clock(pos)}")
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, painting(s)).putLong(MediaMetadataCompat.METADATA_KEY_DURATION, l.optLong("dur")).build())
        offering = true
        session.setPlaybackState(state(PlaybackStateCompat.STATE_PAUSED, pos))
    }

    /** Play: the last list again, from the surah and place it stopped. */
    /** Carries on from the last place; [step] 1 or -1 starts at the next or previous recitation of its queue instead (the widget's buttons with no player yet). */
    private fun resumeLast(step: Int = 0) {
        val l = last() ?: return play(NEXT)
        val ids = l.optJSONArray("ids") ?: return play(NEXT)
        val cur = ids.optString(Math.floorMod(l.optInt("at") + step, maxOf(1, ids.length())))
        thread {
            val c = catalog()
            if (c == null) { main.post { error("No connection. The Quran list couldn't load. Check the phone's connection.") { resumeLast() } }; return@thread }
            val q = (0 until ids.length()).mapNotNull { CarQuran.track(c, ids.optString(it)) }
            main.post { carry = false; if (q.isNotEmpty()) { queue = q; go(q.indexOfFirst { it.id == cur }.coerceAtLeast(0), if (step == 0) l.optLong("pos") else 0) } }
        }
    }

    private fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        keep()
        show()
    }

    /** The Bluetooth question (AutoPlay) for the recitation to carry on, with where it stopped. */
    private fun askCarryOn() {
        val l = last() ?: return
        val pos = l.optLong("pos") / 1000
        val play = PendingIntent.getForegroundService(this, 16, carryOn(this), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        AutoPlay.ask(this, l.optString("title").ifEmpty { "the recitation" }, "${l.optString("sub")} · from ${pos / 60}:${String.format("%02d", pos % 60)}".trimStart(' ', '·'), play)
    }

    // ---- Connecting, and the dua for riding ----
    /**
     * On connecting (Android Auto asks for the root): a recitation playing on the phone moves here, after the dua for riding
     * and the next prayer; with none, the last one waits paused. shortcut: "a new connection" is Android Auto asking after
     * 30 minutes without one; a stop for fuel within that is the same drive (a phone that is playing still moves over).
     * Upgrade if Android Auto ever offers a connect event to media apps.
     */
    private fun onConnect() {
        val own = fromPhone && player?.isPlaying == true // started from the phone's Quran tab
        if (player?.isPlaying == true && !own || adhanText != null || duaPlayer != null || carry) return
        val phone = own && inCar(this)
        val p = prefs(this)
        val now = System.currentTimeMillis()
        val fresh = now - p.getLong("rideAt", 0) >= RIDE_GAP
        if (!phone && player != null && last()?.optBoolean("phone") == true) { stopPlayer(); showLast() } // the phone went on since: not the car's older place
        if (own && !(phone && fresh)) return
        if (!phone && !fresh) return
        if (fresh) { p.edit().putLong("rideAt", now).apply(); connectedAt = SystemClock.elapsedRealtime(); playIgnored = false }
        carry = phone
        if (phone) { fromPhone = false; keep(); stopPlayer() }
        if (fresh && AlarmPlan.carRide(Alarms.plan(this))) dua(RideDua.RIDING, true)
        else if (carry) main.postDelayed({ if (carry) resumeLast() }, 1_000) // once the page's place has arrived
        else if (player == null) showLast()
    }

    /** Plays dua [num] (kept on the phone, or from Hisn al-Muslim's site the first time); [then]: the next prayer is said after. */
    private fun dua(num: String, then: Boolean) {
        Quiet.start(this, "car", mute = false)
        if (!takeFocus()) { carry = false; Quiet.end(this, "car"); return }
        offering = false
        val kept = RideDua.file(this, num)
        if (kept.length() == 0L) RideDua.keep(this) // for next time, with no signal
        duaNum = num; duaThen = then
        if (backTo == null) backTo = {
            if (carry) resumeLast()
            else if (player != null) { queue.getOrNull(at)?.let { meta(it, runCatching { player?.duration?.toLong() }.getOrNull()) }; show() }
            else showLast()
        }
        val riding = num == RideDua.RIDING
        // the car shows a title and one short line: the dua's opening words in Arabic and their meaning
        session.setMetadata(MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, if (riding) RideDua.RIDING_AR else RideDua.TRAVEL_AR)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, if (riding) RideDua.RIDING_EN else RideDua.TRAVEL_EN)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, painting(1)).build())
        session.setPlaybackState(state(PlaybackStateCompat.STATE_PLAYING))
        duaPlayer = try {
            MediaPlayer().apply {
                setAudioAttributes(media)
                if (kept.length() > 0) setDataSource(kept.path) else setDataSource(RideDua.url(num))
                setOnPreparedListener { Quiet.start(this@CarService, "car", mute = false); it.start() }
                setOnCompletionListener { endDua(next = true) }
                setOnErrorListener { _, _, _ -> endDua(next = true); true } // no recording (no signal the first time): the prayer is still said
                prepareAsync()
            }
        } catch (e: Exception) { null }
        if (duaPlayer == null) endDua(next = true)
    }

    /** The dua is over ([next]: on its own, so the next prayer follows if asked) or stopped. */
    private fun endDua(next: Boolean = false) {
        duaPlayer?.release(); duaPlayer = null
        val say = next && duaThen
        duaNum = null; duaThen = false
        if (say) speak("Next prayer", CarText.next(WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), System.currentTimeMillis()), System.currentTimeMillis(), Weather.line(this)))
        else { val b = backTo; backTo = null; if (b != null) b() else session.setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED)); Quiet.end(this, "car", resume = !carry) }
    }

    // ---- The adhan in the car ----
    /** The recitation pauses, the car shows "Time for Asr" with the Kaaba, the time is said, then the adhan plays. */
    private fun announce(text: String, sound: String) {
        resumeAfter = player?.isPlaying == true || resumeAfter && adhanText != null
        player?.takeIf { it.isPlaying }?.pause()
        offering = false
        keep()
        adhanPlayer?.release(); adhanPlayer = null
        adhanText = text; adhanSound = sound
        Quiet.start(this, "car", mute = false)
        session.setMetadata(MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, text.removeSuffix("."))
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, (if (sound == AlarmPlan.NONE) "Time for salah" else "Adhan") + if (resumeAfter) " · then your recitation carries on" else "")
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, painting(1)).build())
        session.setPlaybackState(state(PlaybackStateCompat.STATE_PLAYING))
        if (ttsReady) sayAdhan() else adhanWaiting = true
    }

    private fun sayAdhan() {
        adhanWaiting = false
        val text = adhanText ?: return
        if (!takeFocus()) return endAdhan()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "adhan") ?: playAdhan()
    }

    private fun playAdhan() {
        if (adhanText == null) return // stopped while it was being said
        if (adhanSound == AlarmPlan.NONE) return endAdhan() // "Say the time only"
        adhanPlayer = try {
            MediaPlayer().apply {
                setAudioAttributes(media)
                assets.openFd("audio/$adhanSound.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { endAdhan() }
                setOnErrorListener { _, _, _ -> endAdhan(); true }
                prepare(); start()
            }
        } catch (e: Exception) { null }
        if (adhanPlayer == null) endAdhan()
    }

    /** The adhan is over, or stopped: the recitation carries on if it was playing. */
    private fun endAdhan() {
        tts?.stop()
        adhanPlayer?.release(); adhanPlayer = null
        adhanText = null; adhanWaiting = false
        Quiet.end(this, "car", resume = !resumeAfter)
        val p = player
        val t = queue.getOrNull(at)
        if (resumeAfter && p != null && t != null) { resumeAfter = false; meta(t, try { p.duration.toLong() } catch (e: Exception) { 0L }); resume(); return }
        resumeAfter = false
        session.setPlaybackState(state(if (p != null) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_STOPPED, (try { p?.currentPosition ?: 0 } catch (e: Exception) { 0 }).toLong()))
        if (p == null) { stopForeground(STOP_FOREGROUND_REMOVE); foregroundShown = false }
    }

    private fun adhanNote(text: String) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_quran), NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(text.removeSuffix("."))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken.token as android.media.session.MediaSession.Token)).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NOTE, n)
        foregroundShown = true
    }

    private fun resume() {
        if (player == null || !takeFocus()) return
        pausedByFocus = false
        player?.start()
        player?.let { applyRate(it) }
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
        main.removeCallbacks(keeper)
        player?.release()
        player = null
    }

    private fun stopAll() {
        cancelRetry()
        tts?.stop()
        keep()
        stopPlayer()
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        pausedByFocus = false
        offering = false
        session.setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED))
        stopForeground(STOP_FOREGROUND_REMOVE)
        foregroundShown = false
        report("none")
        stopSelf() // only stops the started part: the car stays connected to the service
    }

    /** The car's and lock screen's view of the recitation, and the notification that keeps it playing. */
    private fun show() {
        val p = player ?: return
        val playing = try { p.isPlaying } catch (e: Exception) { false }
        session.setPlaybackState(state(if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED, (try { p.currentPosition } catch (e: Exception) { 0 }).toLong()))
        if (foregroundShown) foreground()
        report()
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
            .addAction(button(android.R.drawable.ic_media_previous, R.string.previous, "prev", 21))
            .addAction(if (playing) button(android.R.drawable.ic_media_pause, R.string.pause, "toggle", 22) else button(android.R.drawable.ic_media_play, R.string.play, "toggle", 22))
            .addAction(button(android.R.drawable.ic_media_next, R.string.next, "next", 23))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken.token as android.media.session.MediaSession.Token).setShowActionsInCompactView(0, 1, 2))
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NOTE, n)
        foregroundShown = true
    }

    private fun button(icon: Int, label: Int, name: String, code: Int) = Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label),
        PendingIntent.getService(this, code, ownIntent(this, BUTTON).putExtra("button", name), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()

    private fun state(s: Int, position: Long = PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN) = PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
            PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM)
        .setState(s, position, if (s == PlaybackStateCompat.STATE_PLAYING) (if (player != null && adhanText == null && duaPlayer == null) speed() else 1f) else 0f)
        .apply { if (offering) {
            addCustomAction(PlaybackStateCompat.CustomAction.Builder(SKIP, "Skip", R.drawable.ic_car_skip).build())
            val fav = lastId() in library().favT
            addCustomAction(PlaybackStateCompat.CustomAction.Builder(FAV, getString(if (fav) R.string.car_unfav else R.string.car_fav), if (fav) R.drawable.ic_car_heart_on else R.drawable.ic_car_heart).build())
        } }
        // a recitation gets its buttons beside skip (the car puts what does not fit under "…"); reading aloud does not
        .apply { if (duaNum == RideDua.RIDING) addCustomAction(PlaybackStateCompat.CustomAction.Builder(TRAVEL, "Full travel dua", R.drawable.ic_car_speak).build()) }
        .apply { if (player != null && adhanText == null) {
            setActiveQueueItemId(at.toLong())
            val fav = queue.getOrNull(at)?.id in library().favT
            fun button(id: String, label: Int, icon: Int) = addCustomAction(PlaybackStateCompat.CustomAction.Builder(id, getString(label), icon).build())
            button(NEXT_RECITER, R.string.car_next_reciter, R.drawable.ic_car_swap)
            val favR = reciterOf(queue.getOrNull(at)?.id) in library().favR
            button(FAV_RECITER, if (favR) R.string.car_unfav_reciter else R.string.car_fav_reciter, if (favR) R.drawable.ic_car_reciter_on else R.drawable.ic_car_reciter)
            button(FAV, if (fav) R.string.car_unfav else R.string.car_fav, if (fav) R.drawable.ic_car_heart_on else R.drawable.ic_car_heart)
            button(REPEAT, intArrayOf(R.string.car_repeat_off, R.string.car_repeat_one, R.string.car_repeat_all)[repeat],
                intArrayOf(R.drawable.ic_car_repeat_off, R.drawable.ic_car_repeat_one, R.drawable.ic_car_repeat)[repeat])
        } }
        .build()
}
