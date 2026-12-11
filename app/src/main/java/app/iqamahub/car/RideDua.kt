package app.iqamahub.car

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * The dua for riding (Hisn al-Muslim's "Invocation for riding", recording 096) and the full travel dua (097), kept on the
 * phone after the first fetch so they play in the car with no signal.
 */
object RideDua {
    const val RIDING = "096"
    const val TRAVEL = "097"
    // what the car shows while each plays: the opening words (Hisn al-Muslim 96 and 97) and their meaning
    const val RIDING_AR = "سُبْحَانَ الَّذِي سَخَّرَ لَنَا هَذَا…"
    const val RIDING_EN = "Glory be to Him who has subjected this to us"
    const val TRAVEL_AR = "اللهُ أَكْبَرُ، اللهُ أَكْبَرُ، اللهُ أَكْبَرُ…"
    const val TRAVEL_EN = "Allah is the Greatest · the dua for travel"

    fun url(num: String) = "https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_$num.mp3"

    fun file(ctx: Context, num: String) = File(ctx.filesDir, "dua/$num.mp3")

    /** Fetches whichever of the two is not kept yet, in the background; a failed fetch leaves nothing half-written. */
    fun keep(ctx: Context) = thread {
        for (num in listOf(RIDING, TRAVEL)) {
            val f = file(ctx, num)
            if (f.length() > 0) continue
            try {
                f.parentFile?.mkdirs()
                val tmp = File(f.path + ".part")
                val http = (URL(url(num)).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 60_000 }
                try {
                    if (http.responseCode != 200) continue
                    http.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                } finally { http.disconnect() }
                if (tmp.length() > 10_000) tmp.renameTo(f) else tmp.delete() // an error page is not a recording
            } catch (e: Exception) {}
        }
    }
}
