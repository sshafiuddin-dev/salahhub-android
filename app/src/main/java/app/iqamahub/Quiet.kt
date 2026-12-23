package app.iqamahub

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import app.iqamahub.car.CarService
import app.iqamahub.quran.QuranService

/**
 * Other apps' sound while an alert or dua plays. Audio focus asks them to stop, but not all do, so what still plays is
 * also paused with a headset's pause key (and started again after). [start]'s mute silences the media volume too, for
 * what ignores the key: only for alerts on the alarm volume, and not on a TV, where there is one volume for both.
 * Each alert names itself, so one that replaces another does not let the sound back early.
 */
object Quiet {
    private val owners = HashSet<String>()
    private var paused = false
    @Volatile private var sentAt = -10_000L
    private val main = Handler(Looper.getMainLooper())
    private var play: Runnable? = null // a moment's wait, so one dua or alert following another does not let it in

    /** Our own media sessions can receive the key when nothing else takes it: they ignore it for a moment. */
    fun justSent() = SystemClock.elapsedRealtime() - sentAt < 1_500

    fun start(ctx: Context, owner: String, mute: Boolean) {
        owners += owner
        play?.let { main.removeCallbacks(it) }
        play = null
        val am = ctx.getSystemService(AudioManager::class.java)
        // our own recitation is paused and carried on by its own player
        if (am.isMusicActive && !QuranService.playing && !CarService.playing) { key(am, KeyEvent.KEYCODE_MEDIA_PAUSE); paused = true }
        if (mute && !ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) && !am.isStreamMute(AudioManager.STREAM_MUSIC)) {
            prefs(ctx).edit().putBoolean("muted", true).apply() // kept, so a killed app unmutes after the next alert
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0) }
        }
    }

    /** [resume] false: something of ours was picked to play, so the other app stays paused. */
    fun end(ctx: Context, owner: String, resume: Boolean = true) {
        if (!owners.remove(owner) || owners.isNotEmpty()) return
        val am = ctx.getSystemService(AudioManager::class.java)
        if (prefs(ctx).getBoolean("muted", false)) {
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
            prefs(ctx).edit().remove("muted").apply()
        }
        if (!resume) paused = false
        if (paused) Runnable { paused = false; key(am, KeyEvent.KEYCODE_MEDIA_PLAY) }.let { play = it; main.postDelayed(it, 1_000) }
    }

    private fun prefs(ctx: Context) = ctx.createDeviceProtectedStorageContext().getSharedPreferences("quiet", Context.MODE_PRIVATE)

    private fun key(am: AudioManager, code: Int) {
        sentAt = SystemClock.elapsedRealtime()
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
