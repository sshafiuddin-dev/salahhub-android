package app.iqamahub.car

import app.iqamahub.widget.Next
import app.iqamahub.widget.Row

/** What the car reads out: sentences built from the times and weather the widgets already have. */
object CarText {
    /** "1 hour 12 minutes", "32 minutes", "1 minute"; rounded up, as the page's countdown is. */
    fun span(ms: Long): String {
        val min = ((ms + 59_999) / 60_000).coerceAtLeast(1)
        val h = min / 60
        val m = min % 60
        val hours = if (h == 0L) "" else "$h hour${if (h == 1L) "" else "s"}"
        val mins = if (m == 0L) "" else "$m minute${if (m == 1L) "" else "s"}"
        return listOf(hours, mins).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** The widgets' weather line, for speaking: "47°F, clear · H 50° L 34°" reads "47 degrees, clear. High 50, low 34." */
    fun weather(line: String): String = line
        .replace(Regex("(-?\\d+)°[FC]"), "$1 degrees")
        .replace(" · H ", ". High ").replace("° L ", ", low ").replace("°", "") + "."

    /** "Asr in 32 minutes, at 2:14 PM." or "Dhuhr iqama in 12 minutes, at 12:30 PM.", then the weather if known. */
    fun next(n: Next?, now: Long, weather: String?): String {
        val first = if (n == null) "Open IqamaHub on your phone to update the prayer times."
        else "${n.row.name}${if (n.iqama) " iqama" else ""} in ${span(n.at - now)}, at ${if (n.iqama) n.row.i else n.row.a}."
        return if (weather == null) first else "$first ${weather(weather)}"
    }

    /** One prayer from the list: "Asr. Adhan at 2:14 PM. Iqama at 2:45 PM." */
    fun row(r: Row): String = "${r.name}. Adhan at ${r.a}." + if (r.i.isNotEmpty() && r.i != r.a) " Iqama at ${r.i}." else ""
}
