package app.iqamahub.widget

import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** A prayer as the page shows it: moments in ms since 1970, and the times as the page writes them ("5:47 AM"). */
/** ar: the Arabic name the page sends since web PR 278, empty from an older page */
data class Row(val name: String, val adhan: Long, val iqama: Long?, val a: String, val i: String, val ar: String = "")
data class Day(val label: String, val rows: List<Row>, val cards: List<Card> = emptyList(), val rm: RmLine? = null, val rmEve: RmLine? = null)

/** The page's Ramadan lines for a day (app.js rmFor): the big line, and under it a dua or reminder with its source. */
data class RmLine(val text: String, val ar: String, val tr: String, val en: String, val src: String)

/** A card in the stack: "Dua for today" or "Hadith of the day", as the page picked it for that day. */
data class Card(val kind: String, val ar: String, val en: String, val src: String)

/** The date Ramadan starts (or started), and the dua to reach it. */
data class Ramadan(val start: LocalDate, val ar: String, val tr: String, val en: String)

/** What comes next: the day it is on, which row, whether it is that row's iqama (its adhan has been called), and when. */
data class Next(val day: Day, val index: Int, val iqama: Boolean, val at: Long) {
    val row get() = day.rows[index]
}

/** Reads the days the page handed over (pushAlarms() in the web app's app.js) and finds what comes next. */
object WidgetPlan {
    fun days(json: String?): List<Day> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val list = JSONObject(json).optJSONArray("days") ?: return emptyList()
            (0 until list.length()).map { i ->
                val d = list.getJSONObject(i)
                val rows = d.getJSONArray("rows")
                val cards = d.optJSONArray("cards")
                val rm = d.optJSONObject("rm")
                val line = { o: JSONObject? -> o?.let { RmLine(it.optString("text"), it.optString("ar"), it.optString("tr"), it.optString("en"), it.optString("src")) } }
                Day(d.optString("label"), (0 until rows.length()).map { j ->
                    val r = rows.getJSONObject(j)
                    Row(r.optString("name"), r.getLong("adhan"), if (r.isNull("iqama")) null else r.getLong("iqama"), r.optString("a"), r.optString("i"), r.optString("ar"))
                }, (0 until (cards?.length() ?: 0)).map { j ->
                    val c = cards!!.getJSONObject(j)
                    Card(c.optString("kind"), c.optString("ar"), c.optString("en"), c.optString("src"))
                }, line(rm), line(rm?.optJSONObject("eve")))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** The next adhan or iqama after [now]; an iqama at the adhan itself (Maghrib, often) is not a moment of its own. */
    fun next(days: List<Day>, now: Long): Next? {
        for (d in days) for ((i, r) in d.rows.withIndex()) {
            if (r.adhan > now) return Next(d, i, false, r.adhan)
            if (r.iqama != null && r.iqama > r.adhan && r.iqama > now) return Next(d, i, true, r.iqama)
        }
        return null // past the page's 7 days: the widget asks for the app to be opened
    }

    /** The day [now] falls on: the first whose last prayer is not before [startOfToday] (ms), or null past the page's days. */
    fun today(days: List<Day>, startOfToday: Long): Day? = days.firstOrNull { d -> d.rows.lastOrNull()?.let { it.adhan >= startOfToday } == true }

    /** The page's Ramadan lines for [day] at [now]: from its Maghrib, the evening ones if it has them ("Eid al-Fitr tomorrow"). */
    fun rmNow(day: Day?, now: Long): RmLine? {
        val d = day ?: return null
        val maghrib = d.rows.firstOrNull { it.name == "Maghrib" }?.adhan
        return if (d.rmEve != null && maghrib != null && now >= maghrib) d.rmEve else d.rm
    }

    fun ramadan(json: String?): Ramadan? = try {
        val o = JSONObject(json ?: "").getJSONObject("ramadan")
        val dua = o.getJSONObject("dua")
        Ramadan(LocalDate.parse(o.getString("start")), dua.optString("ar"), dua.optString("tr"), dua.optString("en"))
    } catch (e: Exception) {
        null // Ramadan features off on the page, or an older page
    }

    /** The Ramadan line for [today], as the page words it (logic.js ramadanText), and whether the dua to reach it goes under it. */
    fun ramadanLine(r: Ramadan, today: LocalDate): Pair<String, Boolean>? {
        val days = ChronoUnit.DAYS.between(today, r.start)
        return when {
            days > 1 -> "Ramadan in $days days" to true
            days == 1L -> "Ramadan begins tomorrow" to true
            days > -30 -> "Ramadan, day ${1 - days}" to false
            else -> null // after Ramadan: the next start comes with the next visit to the app
        }
    }

    /** The weather as the page writes it: "47°F, clear · H 48° L 34°". */
    fun weatherLine(temp: Double, unit: String, words: String, hi: Double?, lo: Double?): String =
        "${temp.roundToInt()}°$unit" + (if (words.isNotEmpty()) ", $words" else "") +
            (if (hi != null && lo != null) " · H ${hi.roundToInt()}° L ${lo.roundToInt()}°" else "")
}
