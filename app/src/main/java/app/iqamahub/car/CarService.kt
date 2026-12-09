package app.iqamahub.car

import android.media.AudioAttributes
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Process
import android.service.media.MediaBrowserService
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.iqamahub.alarms.Alarms
import app.iqamahub.widget.Weather
import app.iqamahub.widget.WidgetPlan
import java.time.LocalDate
import java.time.ZoneId

/**
 * IqamaHub in Android Auto, as a media app: folders the car lists, and items it plays. Playing an item reads it aloud
 * through the car (the next prayer with the weather, or one prayer's times). The times and weather are the widgets'
 * (from the page's hand-over, see Alarms and Weather).
 */
class CarService : MediaBrowserService() {
    private companion object {
        const val ROOT = "root"
        const val TIMES = "times"
        const val NEXT = "next"
        const val ROW = "row:"
        // Who may browse: Android Auto, the phone's own media controls, and this app. Others get nothing (the times say where you are).
        val CALLERS = setOf("com.google.android.projection.gearhead", "com.android.systemui")
    }

    private lateinit var session: MediaSession
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: Pair<String, String>? = null // said once the speech engine is ready: (title, text)

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "car").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) = play(mediaId)
                override fun onPlay() = play(NEXT) // the car's Play with nothing chosen: the next prayer
                override fun onPlayFromSearch(query: String?, extras: Bundle?) = play(NEXT) // "play IqamaHub" by voice: the same
                override fun onPause() = stopSpeaking()
                override fun onStop() = stopSpeaking()
            })
            setPlaybackState(state(PlaybackState.STATE_STOPPED))
            isActive = true
        }
        sessionToken = session.sessionToken
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = session.setPlaybackState(state(PlaybackState.STATE_STOPPED))
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = session.setPlaybackState(state(PlaybackState.STATE_STOPPED))
            })
            pending?.let { (title, text) -> speak(title, text) }
            pending = null
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        session.release()
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? =
        if (clientUid == Process.myUid() || clientPackageName in CALLERS) BrowserRoot(ROOT, null) else null

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        result.sendResult(when (parentId) {
            ROOT -> mutableListOf(
                item(NEXT, "Next prayer and weather", "Read aloud", playable = true),
                item(TIMES, "Prayer times", "Today's adhan and iqama", playable = false),
            )
            TIMES -> (today()?.rows.orEmpty()).mapIndexed { i, r ->
                item("$ROW$i", r.name, if (r.i.isNotEmpty() && r.i != r.a) "${r.a} · iqama ${r.i}" else r.a, playable = true)
            }.toMutableList()
            else -> mutableListOf()
        })
    }

    private fun today() = WidgetPlan.today(WidgetPlan.days(Alarms.plan(this)), LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    private fun item(id: String, title: String, sub: String, playable: Boolean) = MediaBrowser.MediaItem(
        MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).build(),
        if (playable) MediaBrowser.MediaItem.FLAG_PLAYABLE else MediaBrowser.MediaItem.FLAG_BROWSABLE)

    private fun play(id: String) {
        val now = System.currentTimeMillis()
        when {
            id == NEXT -> speak("Next prayer", CarText.next(WidgetPlan.next(WidgetPlan.days(Alarms.plan(this)), now), now, Weather.line(this)))
            id.startsWith(ROW) -> today()?.rows?.getOrNull(id.removePrefix(ROW).toIntOrNull() ?: -1)?.let { speak(it.name, CarText.row(it)) }
        }
    }

    private fun speak(title: String, text: String) {
        if (!ttsReady) { pending = title to text; return } // the engine starts up the first time; it is said as soon as it can
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, text).build())
        session.setPlaybackState(state(PlaybackState.STATE_PLAYING))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "said")
    }

    private fun stopSpeaking() {
        tts?.stop()
        session.setPlaybackState(state(PlaybackState.STATE_STOPPED))
    }

    private fun state(s: Int) = PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
        .setState(s, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build()
}
