package app.iqamahub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock

/**
 * A Bluetooth speaker or car stereo often sends "play" by itself as it connects. That Play doesn't start the recitation:
 * a notification asks "Carry on … ?" with Play and Skip, and Skip leaves the place where it was for the Carry on card.
 * A Play is taken as automatic when it comes within [WINDOW_MS] of a Bluetooth output appearing (or of the app starting,
 * when the connection itself started it) while no IqamaHub screen is open.
 */
object AutoPlay {
    private const val CHANNEL = "carry-pop" // a new id: Android keeps an existing channel's importance
    private const val ID = 8
    private const val WINDOW_MS = 20_000L
    private const val SKIP = "app.iqamahub.CARRY_SKIP"
    private val BT = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26, 27) // 26, 27: Bluetooth LE headset and speaker (Android 12+)

    @Volatile private var btAt = 0L
    @Volatile private var watching = false
    /** An IqamaHub screen is in front (MainActivity's onResume / onPause): a Play then comes from the person. */
    @Volatile var screenOpen = false

    /** Starts noting when a Bluetooth output appears; once per process, from whichever part of the app starts first. */
    fun watch(ctx: Context) {
        if (watching) return
        watching = true
        ctx.applicationContext.getSystemService(AudioManager::class.java).registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { if (added.any { it.isSink && it.type in BT }) btAt = SystemClock.elapsedRealtime() }
        }, Handler(Looper.getMainLooper()))
    }

    /** Whether this Play is the connecting device's own, not the person's. */
    fun automatic(ctx: Context): Boolean {
        if (screenOpen) return false
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in BT }) return false
        val since = SystemClock.elapsedRealtime() - maxOf(btAt, Process.getStartElapsedRealtime())
        return since in 0 until WINDOW_MS
    }

    /** "Carry on [title]?" with Play (play) and Skip; nothing is played or forgotten until one is tapped. */
    fun ask(ctx: Context, title: String, detail: String, play: PendingIntent) {
        if (SystemClock.elapsedRealtime() < quietUntil) return // the popup is asking, or was just answered
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("carry") // the quiet one of earlier builds
        // high, and a short buzz: what makes the question drop down over the screen instead of waiting in the shade
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_carry), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(true); vibrationPattern = longArrayOf(0, 120)
        })
        val skip = PendingIntent.getBroadcast(ctx, 81, Intent(ctx, Skip::class.java).setAction(SKIP), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Carry on $title?")
            .setContentText(detail)
            .setAutoCancel(true)
            .setTimeoutAfter(15 * 60_000L)
            .setContentIntent(play)
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, android.R.drawable.ic_media_play), "Play", play).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, android.R.drawable.ic_media_next), "Skip", skip).build())
            .build())
    }

    @Volatile private var quietUntil = 0L
    /** No notification for [ms]. */
    fun quiet(ms: Long) { quietUntil = SystemClock.elapsedRealtime() + ms }

    /** Play or Skip was chosen: the question goes away, and the speaker's own late Play doesn't bring it back. */
    fun answered(ctx: Context) { quiet(WINDOW_MS); ctx.getSystemService(NotificationManager::class.java).cancel(ID) }

    /** Skip: the question goes away and the place stays as it was. */
    class Skip : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) = answered(ctx)
    }
}
