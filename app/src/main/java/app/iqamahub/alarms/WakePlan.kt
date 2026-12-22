package app.iqamahub.alarms

import org.json.JSONObject

/**
 * The Tahajjud wake-up alarm's rules, apart from Android so they can be tested. The page sends each one as an event
 * with kind "wake": at, text, sound, title, date (both calendars), sub, fajr (ms) and snooze (minutes); the look to
 * draw it in is the hand-over's top-level "wake" object.
 */
object WakePlan {
    const val KIND = "wake"
    /** Rings this long with no answer, then snoozes itself. */
    const val RING_MS = 10 * 60_000L

    fun snoozeMs(alarm: JSONObject): Long = alarm.optInt("snooze", 5).coerceIn(1, 30) * 60_000L

    /** When a snooze taken at [now] rings again; null when an unanswered alarm would only come back at or after Fajr. */
    fun nextRing(alarm: JSONObject, now: Long, unanswered: Boolean): Long? {
        val at = now + snoozeMs(alarm)
        val fajr = alarm.optLong("fajr")
        return if (unanswered && fajr > 0 && at >= fajr) null else at
    }

    /** "in 1 hour 5 minutes", or "" once [until] has passed. */
    fun inWords(now: Long, until: Long): String {
        val min = (until - now + 30_000) / 60_000
        if (min <= 0) return ""
        fun n(v: Long, unit: String) = if (v == 1L) "1 $unit" else "$v ${unit}s"
        return "in " + listOfNotNull((min / 60).takeIf { it > 0 }?.let { n(it, "hour") }, (min % 60).takeIf { it > 0 }?.let { n(it, "minute") }).joinToString(" ")
    }

    /** The event with the hand-over's look added, so a snoozed alarm keeps it. */
    fun withLook(event: String, plan: String?): String = try {
        JSONObject(event).apply { JSONObject(plan ?: "{}").optJSONObject("wake")?.let { put("look", it) } }.toString()
    } catch (e: Exception) {
        event
    }
}
