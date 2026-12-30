package app.iqamahub.carry

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import app.iqamahub.AutoPlay
import app.iqamahub.car.CarQuran
import app.iqamahub.car.CarService
import org.json.JSONObject

/**
 * A Bluetooth speaker or car stereo connecting, with the app open or not: "Carry on … ?" as a popup (CarryActivity) where
 * the phone allows it (Display over other apps), else as the notification. Needs Nearby devices (Android 12+).
 */
class BtConnect : BroadcastReceiver() {
    @SuppressLint("MissingPermission") // checked first
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED || !allowed(ctx)) return
        @Suppress("DEPRECATION")
        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
        val kind = try { device.bluetoothClass?.deviceClass } catch (e: SecurityException) { null } ?: return
        if (!Speakers.asks(kind)) return
        // at once, not after the wait below: the speaker's own Play comes first, and must find this app's player ready to ask
        try { ctx.startService(CarService.hold(ctx)) } catch (e: Exception) { /* not allowed from the background here: the popup still comes after the wait */ }
        val pending = goAsync()
        // a few seconds: for the sound to move to the speaker, and for Android Auto to say it is connected
        Handler(Looper.getMainLooper()).postDelayed({ try { ask(ctx.applicationContext) } finally { pending.finish() } }, 4_000)
    }

    private fun ask(ctx: Context) {
        if (CarService.inCar(ctx) || CarService.playing) return // the car has its own screen; nothing to ask while it plays
        val last = CarService.lastPlace(ctx) ?: return
        val title = last.optString("title").ifEmpty { "the recitation" }
        val detail = "${last.optString("sub")} · from ${CarQuran.clock(last.optLong("pos"))}".trimStart(' ', '·')
        if (!Settings.canDrawOverlays(ctx)) return AutoPlay.ask(ctx, title, detail, play(ctx))
        AutoPlay.quiet(CarryActivity.OPEN_MS)
        try {
            ctx.startActivity(Intent(ctx, CarryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("title", title).putExtra("detail", detail))
        } catch (e: Exception) { AutoPlay.quiet(0); AutoPlay.ask(ctx, title, detail, play(ctx)) }
    }

    companion object {
        fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        /** The notification's Play: the app's own player carries on, page open or not. */
        fun play(ctx: Context): PendingIntent = PendingIntent.getForegroundService(ctx, 16, CarService.carryOn(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** Play from the popup: the app's player carries on. */
        fun playNow(ctx: Context) { try { ctx.startForegroundService(CarService.carryOn(ctx)) } catch (e: Exception) {} }
    }
}
