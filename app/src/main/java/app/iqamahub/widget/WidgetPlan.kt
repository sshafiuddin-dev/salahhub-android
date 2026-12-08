package app.iqamahub.widget

import org.json.JSONObject

/** A prayer as the page shows it: moments in ms since 1970, and the times as the page writes them ("5:47 AM"). */
data class Row(val name: String, val adhan: Long, val iqama: Long?, val a: String, val i: String)
data class Day(val label: String, val rows: List<Row>)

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
                Day(d.optString("label"), (0 until rows.length()).map { j ->
                    val r = rows.getJSONObject(j)
                    Row(r.optString("name"), r.getLong("adhan"), if (r.isNull("iqama")) null else r.getLong("iqama"), r.optString("a"), r.optString("i"))
                })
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
}
