package app.iqamahub.times

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * A line-for-line port of the web app's lib/PrayTimes.js (PrayTimes.org, Hamid Zarrabi-Zadeh, LGPL v3) for the six times the app
 * uses: Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha. The same arithmetic in the same order, so results match to rounding error.
 * PrayerTimesTest checks every row of golden-times.csv, which tools/make-golden.mjs makes from the web app's own code.
 *
 * Only what dayTimes() in the web app's app.js uses is ported: setMethod, the Asr rule, getTimes(..., 'Float'); no elevation, no DST flag.
 */
object PrayerTimes {
    val KEYS = listOf("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha")

    private val DEFAULTS = mapOf("imsak" to "10 min", "dhuhr" to "0 min", "asr" to "Standard", "highLats" to "AngleBased")

    /** Times as hours after local midnight; NaN where the sun does not reach the angle (the web app shows no time there). */
    fun hours(method: String, hanafi: Boolean, year: Int, month: Int, day: Int, lat: Double, lng: Double, utcOffset: Double): Map<String, Double> {
        val known = Methods.ALL[method]
        val setting = HashMap(DEFAULTS)
        setting.putAll((known ?: Methods.ALL.getValue("MWL")).params) // an unknown method falls back to MWL, with no built-in offsets
        setting["asr"] = if (hanafi) "Hanafi" else "Standard"
        val offset = (known?.offsets ?: emptyMap()).mapValues { evalNum(it.value) }

        val jDate = julian(year, month, day) - lng / (15 * 24)

        fun sunPosition(jd: Double): Pair<Double, Double> { // declination, equation of time
            val d = jd - 2451545.0
            val g = fixAngle(357.529 + 0.98560028 * d)
            val q = fixAngle(280.459 + 0.98564736 * d)
            val l = fixAngle(q + 1.915 * sin(g) + 0.020 * sin(2 * g))
            val e = 23.439 - 0.00000036 * d
            val ra = arctan2(cos(e) * sin(l), cos(l)) / 15
            val eqt = q / 15 - fixHour(ra)
            val decl = arcsin(sin(e) * sin(l))
            return decl to eqt
        }
        fun midDay(time: Double) = fixHour(12 - sunPosition(jDate + time).second)
        fun sunAngleTime(angle: Double, time: Double, ccw: Boolean = false): Double {
            val decl = sunPosition(jDate + time).first
            val noon = midDay(time)
            val t = 1.0 / 15 * arccos((-sin(angle) - sin(decl) * sin(lat)) / (cos(decl) * cos(lat)))
            return noon + (if (ccw) -t else t)
        }
        fun asrTime(factor: Double, time: Double): Double {
            val decl = sunPosition(jDate + time).first
            val angle = -arccot(factor + tan(abs(lat - decl)))
            return sunAngleTime(angle, time)
        }
        val riseSet = 0.833 + 0.0347 * sqrt(0.0) // sea level: no elevation is passed

        // compute prayer times at the julian date, starting from the library's default times (as day portions)
        val f = 24.0
        var fajr = sunAngleTime(evalNum(setting["fajr"]), 5 / f, true)
        var sunrise = sunAngleTime(riseSet, 6 / f, true)
        var dhuhr = midDay(12 / f)
        val asrFactor = when (setting["asr"]) { "Standard" -> 1.0; "Hanafi" -> 2.0; else -> evalNum(setting["asr"]) }
        var asr = asrTime(asrFactor, 13 / f)
        var sunset = sunAngleTime(riseSet, 18 / f)
        var maghrib = sunAngleTime(evalNum(setting["maghrib"]), 18 / f)
        var isha = sunAngleTime(evalNum(setting["isha"]), 18 / f)

        // adjust times: to the time zone, then for high latitudes
        val shift = utcOffset - lng / 15
        fajr += shift; sunrise += shift; dhuhr += shift; asr += shift; sunset += shift; maghrib += shift; isha += shift

        if (setting["highLats"] != "None") {
            val night = timeDiff(sunset, sunrise)
            fun portion(angle: Double): Double {
                val share = when (setting["highLats"]) { "AngleBased" -> 1.0 / 60 * angle; "OneSeventh" -> 1.0 / 7; else -> 1.0 / 2 }
                return share * night
            }
            fun adjustHL(time: Double, base: Double, angle: Double, ccw: Boolean): Double {
                val p = portion(angle)
                val diff = if (ccw) timeDiff(time, base) else timeDiff(base, time)
                return if (time.isNaN() || diff > p) base + (if (ccw) -p else p) else time
            }
            fajr = adjustHL(fajr, sunrise, evalNum(setting["fajr"]), true)
            isha = adjustHL(isha, sunset, evalNum(setting["isha"]), false)
            maghrib = adjustHL(maghrib, sunset, evalNum(setting["maghrib"]), false)
        }
        if (isMin(setting["maghrib"])) maghrib = sunset + evalNum(setting["maghrib"]) / 60
        if (isMin(setting["isha"])) isha = maghrib + evalNum(setting["isha"]) / 60
        dhuhr += evalNum(setting["dhuhr"]) / 60

        // the method's own built-in minute offsets
        fun off(k: String) = (offset[k] ?: 0.0) / 60
        return mapOf(
            "fajr" to fajr + off("fajr"), "sunrise" to sunrise + off("sunrise"), "dhuhr" to dhuhr + off("dhuhr"),
            "asr" to asr + off("asr"), "maghrib" to maghrib + off("maghrib"), "isha" to isha + off("isha"),
        )
    }

    /**
     * The day's times as whole minutes after midnight, the way the web app's dayTimes() makes them: round, then add the
     * person's own tune (minutes, per prayer). null where there is no time.
     */
    fun minutes(method: String, hanafi: Boolean, year: Int, month: Int, day: Int, lat: Double, lng: Double, zone: String, tune: Map<String, Int> = emptyMap()): Map<String, Int?> {
        val h = hours(method, hanafi, year, month, day, lat, lng, utcOffset(zone, year, month, day))
        return h.mapValues { (k, v) -> if (v.isNaN()) null else roundHalfUp(v * 60) + (tune[k] ?: 0) }
    }

    /** The zone's UTC offset in hours, taken at 17:00 UTC of that date and rounded to a quarter hour, as the web app's clock() does. */
    fun utcOffset(zone: String, year: Int, month: Int, day: Int): Double {
        val at = LocalDate.of(year, month, day).atTime(17, 0).toInstant(ZoneOffset.UTC)
        return roundHalfUp(ZoneId.of(zone).rules.getOffset(at).totalSeconds / 900.0) / 4.0
    }

    // ---- the library's helpers, as written there ----

    /** JavaScript's Math.round: halves go up. */
    private fun roundHalfUp(x: Double): Int = floor(x + 0.5).toInt()

    /** 1 * str.split(/[^0-9.+-]/)[0]: the number at the start of the text ("90 min" is 90, "18" is 18). */
    private fun evalNum(s: String?): Double {
        val head = (s ?: "").takeWhile { it in '0'..'9' || it == '.' || it == '+' || it == '-' }
        return if (head.isEmpty()) 0.0 else head.toDoubleOrNull() ?: Double.NaN
    }
    private fun isMin(s: String?) = s?.contains("min") == true

    private fun julian(year: Int, month: Int, day: Int): Double {
        var y = year; var m = month
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    private fun timeDiff(t1: Double, t2: Double) = fixHour(t2 - t1)
    private fun fix(a: Double, b: Double): Double { val r = a - b * floor(a / b); return if (r < 0) r + b else r }
    private fun fixAngle(a: Double) = fix(a, 360.0)
    private fun fixHour(a: Double) = fix(a, 24.0)
    private fun dtr(d: Double) = d * PI / 180.0
    private fun rtd(r: Double) = r * 180.0 / PI
    private fun sin(d: Double) = kotlin.math.sin(dtr(d))
    private fun cos(d: Double) = kotlin.math.cos(dtr(d))
    private fun tan(d: Double) = kotlin.math.tan(dtr(d))
    private fun arcsin(d: Double) = rtd(asin(d))
    private fun arccos(d: Double) = rtd(acos(d))
    private fun arccot(x: Double) = rtd(atan(1 / x))
    private fun arctan2(y: Double, x: Double) = rtd(atan2(y, x))
}
