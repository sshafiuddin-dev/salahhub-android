package app.iqamahub.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.iqamahub.widget.Widgets

/** The alert and silence alarms going off, and the moments the system forgets alarms or the clock moves: set the next ones again. */
class AlarmReceiver : BroadcastReceiver() {
    companion object { const val FIRE = "app.iqamahub.FIRE" }

    override fun onReceive(ctx: Context, intent: Intent) {
        // FIRE only rings alerts already due, so another app sending it cannot make one ring early
        // TICK only quiets the phone inside a window the page set, so it is as safe to receive from anyone
        when (intent.action) {
            FIRE -> Alarms.fire(ctx)
            Silence.TICK -> Silence.tick(ctx)
            Countdown.TICK -> Countdown.schedule(ctx) // only redraws the countdown from the saved times
            else -> { WakeReceiver.restore(ctx); Alarms.schedule(ctx); Silence.tick(ctx); Widgets.update(ctx); Countdown.schedule(ctx) }
        }
    }
}
