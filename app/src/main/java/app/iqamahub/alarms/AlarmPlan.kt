package app.iqamahub.alarms

import app.iqamahub.times.PrayerTimes
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** One alert to ring: when (ms since 1970), the message, and the sound file in assets/audio (null: message only). */
data class Alert(val at: Long, val text: String, val sound: String?, val kind: String = "", val key: String = "", val wake: String? = null)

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
                out += Alert(e.getLong("at"), e.optString("text"), sound(e), e.optString("kind"), e.optString("key"),
                    if (e.optString("kind") == WakePlan.KIND) e.toString() else null)
            }
            o.optJSONObject("carry")?.let { out += carry(it, carryDays) }
            out.filter { it.at > after }.sortedBy { it.at }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** The adhan recording the car plays for [key]'s adhan: the page's choice (Fajr has its own), else the usual one. */
    fun carSound(json: String?, key: String): String {
        val c = try { JSONObject(json ?: "{}").optJSONObject("car") } catch (e: Exception) { null }
        if (c?.optString("mode") == "say") return NONE // the page's "Say the time only"
        val pick = c?.optString(if (key == "fajr") "fajr" else "adhan")
        return pick?.takeIf { it in SOUNDS && it != "beep" && it != "bismillah" } ?: if (key == "fajr") "fajr-zahrani" else "makkah"
    }

    /** The page's "Nothing in the car": the adhan is only a notification while Android Auto is connected. */
    fun carOff(json: String?): Boolean = try { JSONObject(json ?: "{}").optJSONObject("car")?.optString("mode") == "off" } catch (e: Exception) { false }

    /** Whether the car plays the dua for riding on connecting: the page's switch, on unless turned off. */
    fun carRide(json: String?): Boolean = try { JSONObject(json ?: "{}").optJSONObject("car")?.optBoolean("ride", true) ?: true } catch (e: Exception) { true }

    /** carSound when the car only says the time: no recording follows. */
    const val NONE = "none"

    /** The prayers' Arabic names, for the alert's title beside the English ("Time for Asr · العصر"). */
    private val ARABIC = mapOf("fajr" to "الفجر", "dhuhr" to "الظهر", "asr" to "العصر", "maghrib" to "المغرب", "isha" to "العشاء")

    /** An alert's line in its notification: the message, with the prayer's Arabic name after it. */
    fun noteLine(a: Alert): String = (if ("Jumu" in a.text) "الجمعة" else ARABIC[a.key])?.let { "${a.text.trimEnd().removeSuffix(".")} · $it" } ?: a.text // Friday's Dhuhr is Jumu'ah

    /** The five daily prayers, whose adhan the car says aloud. */
    val PRAYERS = setOf("fajr", "dhuhr", "asr", "maghrib", "isha")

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
                out += Alert(at, s.optString("text"), sound(s), s.optString("kind"), s.getString("key"))
            }
        }
        return out
    }
}
