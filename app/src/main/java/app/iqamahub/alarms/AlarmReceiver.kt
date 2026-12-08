package app.iqamahub.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.iqamahub.widget.Widgets

/** The alert alarm going off, and the moments the system forgets alarms or the clock moves: set the next one again. */
class AlarmReceiver : BroadcastReceiver() {
    companion object { const val FIRE = "app.iqamahub.FIRE" }

    override fun onReceive(ctx: Context, intent: Intent) {
        // FIRE only rings alerts already due, so another app sending it cannot make one ring early
        if (intent.action == FIRE) Alarms.fire(ctx) else { Alarms.schedule(ctx); Widgets.update(ctx) }
    }
}
