package app.iqamahub.alarms

import app.iqamahub.times.PrayerTimes
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** One alert to ring: when (ms since 1970), the message, and the sound file in assets/audio (null: message only). */
data class Alert(val at: Long, val text: String, val sound: String?)

/**
 * Turns what the web page handed over (pushAlarms() in the web app's app.js) into the alerts still to come.
 * The page sends 7 days of alerts it worked out itself, and "carry": each prayer's adhan and before-adhan steps,
 * which this goes on with from carry.from using the Kotlin prayer times, should the app stay closed.
 */
object AlarmPlan {
    /** Sounds bundled in assets/audio; anything else from the page is played as a message only. */
    val SOUNDS = setOf("beep", "bismillah", "makkah", "egypt", "aqsa", "ottoman", "afasy", "fajr-zahrani", "fajr-afasy")

    /** Days the app carries on alone after the page's own 7. */
    const val CARRY_DAYS = 30

    /** The alerts after [after], soonest first. Bad or missing data gives none rather than a crash in a background alarm. */
    fun alerts(json: String?, after: Long, carryDays: Int = CARRY_DAYS): List<Alert> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val o = JSONObject(json)
            val out = ArrayList<Alert>()
            val events = o.optJSONArray("events")
            for (i in 0 until (events?.length() ?: 0)) {
                val e = events!!.getJSONObject(i)
                out += Alert(e.getLong("at"), e.optString("text"), sound(e))
            }
            o.optJSONObject("carry")?.let { out += carry(it, carryDays) }
            out.filter { it.at > after }.sortedBy { it.at }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun sound(o: JSONObject): String? = if (o.isNull("sound")) null else o.optString("sound").takeIf { it in SOUNDS }

    private fun carry(c: JSONObject, days: Int): List<Alert> {
        val steps = c.optJSONArray("steps") ?: return emptyList()
        if (steps.length() == 0) return emptyList()
        val zoneName = c.getString("zone")
        val zone = ZoneId.of(zoneName)
        val from = LocalDate.parse(c.getString("from"))
        val tune = c.optJSONObject("tune")?.let { t -> t.keys().asSequence().associateWith { t.optInt(it) } } ?: emptyMap()
        val out = ArrayList<Alert>()
        for (i in 0 until days) {
            val date = from.plusDays(i.toLong())
            val mins = PrayerTimes.minutes(c.getString("method"), c.optBoolean("hanafi"), date.year, date.monthValue, date.dayOfMonth,
                c.getDouble("lat"), c.getDouble("lng"), zoneName, tune)
            for (j in 0 until steps.length()) {
                val s = steps.getJSONObject(j)
                val m = mins[s.getString("key")] ?: continue // no such time here that day (far north): no alert, as on the page
                // a wall-clock time, as the page's wallMs(): midnight plus minutes, read in the place's zone
                val at = date.atStartOfDay().plusMinutes((m + s.optInt("offset")).toLong()).atZone(zone).toInstant().toEpochMilli()
                out += Alert(at, s.optString("text"), sound(s))
            }
        }
        return out
    }
}
