package app.iqamahub

import android.webkit.WebView

/** The page showing in MainActivity, for the app's background parts to send it a command (the Quran controls, an alert). */
object Page {
    @Volatile var web: WebView? = null

    /** Calls window.iqamaMedia(name, arg) in the page (quran.js); false when no page is open to take it. */
    fun media(name: String, arg: Double? = null): Boolean {
        val w = web ?: return false
        w.post { w.evaluateJavascript("window.iqamaMedia && iqamaMedia('$name'${if (arg != null) ", $arg" else ""})", null) }
        return true
    }

    /** What the app's Quran player is doing, to window.iqamaPlayer(state). [json] is made by CarService.report. */
    fun player(json: String) {
        val w = web ?: return
        w.post { w.evaluateJavascript("window.iqamaPlayer && iqamaPlayer($json)", null) }
    }
}
