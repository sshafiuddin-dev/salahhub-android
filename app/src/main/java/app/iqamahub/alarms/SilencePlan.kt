package app.iqamahub.alarms

import org.json.JSONObject

/** A stretch of time to keep the phone quiet, in ms since 1970. */
data class Quiet(val start: Long, val end: Long)

/**
 * The page's "silence" hand-over (pushAlarms() in the web app): how to quiet the phone, and when.
 * {"mode": "silent" | "vibrate" | "dnd", "windows": [[start, end], ...]}. The page works the windows out from its
 * iqama and khutbah times for the next 7 days; overlapping ones are joined here.
 */
object SilencePlan {
    val MODES = setOf("silent", "vibrate", "dnd")

    data class Plan(val mode: String, val windows: List<Quiet>)

    /** Bad or missing data gives no plan rather than a crash in a background alarm. */
    fun parse(json: String?): Plan? {
        if (json.isNullOrEmpty()) return null
        return try {
            val o = JSONObject(json)
            val mode = o.optString("mode").takeIf { it in MODES } ?: return null
            val ws = o.optJSONArray("windows") ?: return null
            val list = (0 until ws.length()).map { ws.getJSONArray(it) }.map { Quiet(it.getLong(0), it.getLong(1)) }
                .filter { it.end > it.start && it.end - it.start <= MAX_MS }.sortedBy { it.start }
            Plan(mode, merge(list))
        } catch (e: Exception) {
            null
        }
    }

    /** Longest single window taken: guards against a bad time keeping the phone quiet for hours. */
    const val MAX_MS = 3 * 60 * 60_000L

    private fun merge(sorted: List<Quiet>): List<Quiet> {
        val out = ArrayList<Quiet>()
        for (q in sorted) {
            val last = out.lastOrNull()
            if (last != null && q.start <= last.end) out[out.size - 1] = Quiet(last.start, maxOf(last.end, q.end)) else out += q
        }
        return out
    }

    /** The window [now] falls in, if any. */
    fun inside(p: Plan?, now: Long): Quiet? = p?.windows?.firstOrNull { now >= it.start && now < it.end }

    /** The next moment something changes (a window starts or ends) after [now], or null when nothing is left. */
    fun nextEdge(p: Plan?, now: Long): Long? =
        p?.windows?.flatMap { listOf(it.start, it.end) }?.filter { it > now }?.minOrNull()
}
