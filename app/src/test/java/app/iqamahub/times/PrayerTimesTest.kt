package app.iqamahub.times

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

class PrayerTimesTest {
    /** Every row of golden-times.csv was computed by the web app's own PrayTimes.js and clock(); the port must match each one. */
    @Test fun matchesTheWebAppEverywhere() {
        val lines = javaClass.getResourceAsStream("/golden-times.csv")!!.bufferedReader().readLines().filter { it.isNotBlank() }
        assertTrue("golden file has rows", lines.size > 1000)
        var noTime = 0
        for (line in lines.drop(1)) {
            val c = line.split(",")
            val method = c[0]
            val hanafi = c[1].toBoolean()
            val lat = c[2].toDouble()
            val lng = c[3].toDouble()
            val zone = c[4]
            val y = c[5].toInt(); val m = c[6].toInt(); val d = c[7].toInt()
            val label = "$method hanafi=$hanafi $zone $y-$m-$d"
            val offset = c[8].toDouble()
            assertEquals("UTC offset: $label", offset, PrayerTimes.utcOffset(zone, y, m, d), 0.0)
            val got = PrayerTimes.hours(method, hanafi, y, m, d, lat, lng, offset)
            PrayerTimes.KEYS.forEachIndexed { i, k ->
                val want = c[9 + i].toDouble() // "NaN" parses as NaN
                if (want.isNaN()) { noTime++; assertTrue("$k should have no time: $label, got ${got[k]}", got.getValue(k).isNaN()) }
                else assertEquals("$k: $label", want, got.getValue(k), 1e-9)
            }
        }
        assertTrue("the golden file includes places with no time", noTime > 0)
    }

    @Test fun wholeMinutesAreRoundedHoursPlusTune() {
        val h = PrayerTimes.hours("ISNA", false, 2026, 12, 7, 40.38, -74.56, -5.0)
        val m = PrayerTimes.minutes("ISNA", false, 2026, 12, 7, 40.38, -74.56, "America/New_York")
        PrayerTimes.KEYS.forEach { assertEquals(it, floor(h.getValue(it) * 60 + 0.5).toInt(), m[it]) }
        val tuned = PrayerTimes.minutes("ISNA", false, 2026, 12, 7, 40.38, -74.56, "America/New_York", mapOf("fajr" to -3, "isha" to 5))
        assertEquals(m["fajr"]!! - 3, tuned["fajr"])
        assertEquals(m["isha"]!! + 5, tuned["isha"])
        assertEquals(m["dhuhr"], tuned["dhuhr"])
    }

    @Test fun noTimeWhereTheSunNeverReachesTheAngle() {
        // Tromso at midsummer: the web app's golden rows have no times there; minutes() reports null for them
        val m = PrayerTimes.minutes("MWL", false, 2026, 6, 21, 69.649, 18.956, "Europe/Oslo")
        assertTrue(m.values.any { it == null })
    }
}
