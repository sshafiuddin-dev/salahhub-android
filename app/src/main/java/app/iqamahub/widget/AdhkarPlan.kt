package app.iqamahub.widget

import org.json.JSONObject
import java.time.LocalDate

/** One dhikr as the page sends it (adhkarFor and akItem in the web app's app.js): k is "chapter:entry", the key its count is kept under; n is how many times it is said, 0 for once; t is its own heading, when it has one. */
data class AkItem(val k: String, val ar: String, val en: String, val n: Int, val src: String, val t: String)

/** The set that fits a moment, with [day]: the count day it belongs to (Fajr to Fajr, as the page's countDay), "" when the page did not say. */
data class AkNow(val key: String, val title: String, val items: List<AkItem>, val day: String)

/** Reads the Adhkar part of the page's hand-over: which set fits now is worked out by the page (pickSet), so nothing of its rules lives here. */
object AdhkarPlan {
    private fun set(o: JSONObject?, key: String, day: String): AkNow? {
        val a = o?.optJSONArray("items") ?: return null
        val items = (0 until a.length()).map { i ->
            val x = a.getJSONObject(i)
            AkItem(x.optString("k"), x.optString("ar"), x.optString("en"), x.optInt("n"), x.optString("src"), x.optString("t"))
        }.filter { it.k.isNotEmpty() && (it.ar.isNotEmpty() || it.en.isNotEmpty()) }
        return if (items.isEmpty()) null else AkNow(key, o.optString("title"), items, day)
    }

    /** The set for [now] (ms), or null from an older page, before the Hisn al-Muslim text has loaded, or past the page's days. */
    fun now(json: String?, now: Long): AkNow? = try {
        val root = JSONObject(json ?: "")
        val days = root.getJSONArray("days")
        var hit: Pair<Int, String>? = null
        var best = Long.MIN_VALUE
        var cd = ""
        for (d in 0 until days.length()) {
            val day = days.getJSONObject(d)
            val ak = day.optJSONObject("ak") ?: continue
            val fajr = day.optJSONArray("rows")?.optJSONObject(0)?.optLong("adhan", Long.MAX_VALUE) ?: Long.MAX_VALUE
            if (fajr <= now) cd = ak.optString("cd")
            if (cd.isEmpty() && d == 0) cd = try { LocalDate.parse(ak.optString("cd")).minusDays(1).toString() } catch (e: Exception) { "" } // before today's Fajr: still yesterday's
            val segs = ak.optJSONArray("segs") ?: continue
            for (s in 0 until segs.length()) {
                val seg = segs.getJSONArray(s)
                val at = seg.getLong(0)
                if (at <= now && at >= best) { best = at; hit = d to seg.getString(1) }
            }
        }
        val (d, key) = hit ?: throw IllegalStateException("no segment")
        val x = days.getJSONObject(d).optJSONObject("ak")?.optJSONObject("x")?.optJSONObject(key)
        set(x ?: root.optJSONObject("adhkar")?.optJSONObject(key), key, cd)
    } catch (e: Exception) {
        null
    }

    /** The next moment after [now] the set can change, to draw again. */
    fun edge(json: String?, now: Long): Long? = try {
        val days = JSONObject(json ?: "").getJSONArray("days")
        var next: Long? = null
        for (d in 0 until days.length()) {
            val segs = days.getJSONObject(d).optJSONObject("ak")?.optJSONArray("segs") ?: continue
            for (s in 0 until segs.length()) {
                val at = segs.getJSONArray(s).getLong(0)
                if (at > now && (next == null || at < next)) next = at
            }
        }
        next
    } catch (e: Exception) {
        null
    }
}
