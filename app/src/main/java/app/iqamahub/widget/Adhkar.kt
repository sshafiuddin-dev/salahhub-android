package app.iqamahub.widget

/** What the Adhkar widget shows: a set's name and when it applies, worded as the web app's Adhkar tab words them (adhkar.js SETS). Never the text of an adhkar. */
data class AdhkarSet(val key: String, val title: String, val whenText: String)

/**
 * The set that fits [now], the windows of the web app's pickSet (adhkar.js) that have a name and a time: after the prayer, Iftar (while fasting),
 * morning, evening and before sleep. The rest of the web's sets (between adhan and iqama, Friday, the last ten nights, hadith of the day) are
 * left to the tab, which picks among all of them when the widget is tapped; the widget says plain "Adhkar" then.
 */
object Adhkar {
    private const val MIN = 60_000L
    val GENERAL = AdhkarSet("general", "Adhkar", "Tap to open")
    private val PRAYER = AdhkarSet("prayer", "After the prayer", "Adhkar after salah")
    private val MORNING = AdhkarSet("morning", "Morning adhkar", "From Fajr until sunrise")
    private val EVENING = AdhkarSet("evening", "Evening adhkar", "From Asr until Maghrib")
    private val SLEEP = AdhkarSet("sleep", "Before sleep", "After Isha")
    private val IFTAR = AdhkarSet("iftar", "Breaking the fast", "From Asr until Iftar, and at Iftar")

    private class Day(val prayers: List<Row>, val fajr: Row, val sunrise: Row, val asr: Row, val maghrib: Row, val isha: Row)

    private fun day(rows: List<Row>): Day? {
        fun by(n: String) = rows.firstOrNull { it.name == n }
        return Day(rows.filter { it.name != "Sunrise" }, by("Fajr") ?: return null, by("Sunrise") ?: return null, by("Asr") ?: return null, by("Maghrib") ?: return null, by("Isha") ?: return null)
    }
    private fun done(r: Row) = r.iqama ?: r.adhan

    /** [rows]: one day's rows as the page sends them; [fasting]: Ramadan, when the hour before Iftar and the quarter hour after it take the evening's place. */
    fun pick(rows: List<Row>, now: Long, fasting: Boolean): AdhkarSet {
        val d = day(rows) ?: return GENERAL
        val m = d.maghrib.adhan
        if (fasting && now >= m - 60 * MIN && now < m + 15 * MIN) return IFTAR
        if (d.prayers.any { now >= done(it) && now < done(it) + 20 * MIN }) return PRAYER
        if (now >= d.fajr.adhan && now < d.sunrise.adhan) return MORNING
        if (now >= d.asr.adhan && now < m) return if (fasting) IFTAR else EVENING
        if (now >= done(d.isha) + 20 * MIN || now < d.fajr.adhan) return SLEEP
        return GENERAL
    }

    /** The moments the answer of [pick] can change on a day, so the widget is drawn again at the next one. */
    fun edges(rows: List<Row>, fasting: Boolean): List<Long> {
        val d = day(rows) ?: return emptyList()
        val m = d.maghrib.adhan
        return buildList {
            d.prayers.forEach { add(done(it)); add(done(it) + 20 * MIN) }
            addAll(listOf(d.fajr.adhan, d.sunrise.adhan, d.asr.adhan, m, done(d.isha) + 20 * MIN))
            if (fasting) addAll(listOf(m - 60 * MIN, m + 15 * MIN))
        }
    }
}
