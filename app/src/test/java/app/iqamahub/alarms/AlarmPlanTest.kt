package app.iqamahub.alarms

import app.iqamahub.times.PrayerTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AlarmPlanTest {
    private val ny = ZoneId.of("America/New_York")
    private fun ms(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime.of(y, m, d, h, min).atZone(ny).toInstant().toEpochMilli()

    // The shape pushAlarms() in the web app sends, cut down: two page events and the steps to carry on with
    private fun plan(from: String = "2026-12-13", sound: String = "fajr-zahrani") = """
        {"v":1,"events":[
          {"at":${ms(2026, 12, 7, 5, 46)},"text":"Time for Fajr.","sound":"$sound"},
          {"at":${ms(2026, 12, 7, 11, 50)},"text":"Time for Dhuhr.","sound":null}],
         "carry":{"from":"$from","method":"ISNA","hanafi":false,"lat":40.38,"lng":-74.53,"zone":"America/New_York",
          "tune":{"fajr":2},"steps":[
            {"key":"fajr","offset":0,"text":"Time for Fajr.","sound":"$sound"},
            {"key":"fajr","offset":-10,"text":"Fajr adhan in 10 minutes.","sound":"beep"}]}}""".trimIndent()

    @Test fun pageEventsComeFirstAndPastOnesAreDropped() {
        val a = AlarmPlan.alerts(plan(), ms(2026, 12, 7, 6, 0))
        assertEquals(Alert(ms(2026, 12, 7, 11, 50), "Time for Dhuhr.", null), a.first())
        assertTrue(a.zipWithNext().all { (x, y) -> x.at <= y.at })
    }

    @Test fun carriesOnWithTheKotlinTimesFromTheDayAfter() {
        val a = AlarmPlan.alerts(plan(), ms(2026, 12, 12, 23, 0))
        assertEquals(2 * AlarmPlan.CARRY_DAYS, a.size)
        val fajr = PrayerTimes.minutes("ISNA", false, 2026, 12, 13, 40.38, -74.53, "America/New_York", mapOf("fajr" to 2)).getValue("fajr")!!
        val adhan = LocalDateTime.of(2026, 12, 13, 0, 0).plusMinutes(fajr.toLong()).atZone(ny).toInstant().toEpochMilli()
        assertEquals(Alert(adhan - 600_000, "Fajr adhan in 10 minutes.", "beep", key = "fajr"), a[0]) // carried steps name their prayer
        assertEquals(Alert(adhan, "Time for Fajr.", "fajr-zahrani", key = "fajr"), a[1])
    }

    @Test fun aClockChangeKeepsTheWallClockTime() {
        // US clocks go forward overnight into 2027-03-14: Fajr reads 5:01 then 5:59 on the wall, 2 minutes earlier in real time.
        // The moments are what the web app's own PrayTimes.js and wallMs() give (ISNA, Fajr tuned +2, South Brunswick).
        val fajr = AlarmPlan.alerts(plan(from = "2027-03-13"), ms(2027, 3, 1, 0, 0), carryDays = 2).filter { it.text == "Time for Fajr." }
        assertEquals(listOf(1804932060000L, 1805018340000L), fajr.map { it.at })
    }

    @Test fun anUnknownSoundIsAMessageOnly() {
        assertNull(AlarmPlan.alerts(plan(sound = "../../secret"), 0).first().sound)
    }

    @Test fun badOrMissingDataGivesNoAlerts() {
        assertEquals(emptyList<Alert>(), AlarmPlan.alerts(null, 0))
        assertEquals(emptyList<Alert>(), AlarmPlan.alerts("{not json", 0))
        assertEquals(emptyList<Alert>(), AlarmPlan.alerts("""{"events":[],"carry":{"from":"2026-12-13","zone":"Nowhere/Here","steps":[{"key":"fajr"}]}}""", 0))
        assertEquals(emptyList<Alert>(), AlarmPlan.alerts("""{"v":1,"events":[],"carry":{"steps":[]}}""", 0))
    }

    @Test fun theCarsAdhanAndAlertKinds() {
        assertEquals("aqsa", AlarmPlan.carSound("""{"car":{"adhan":"aqsa","fajr":"fajr-afasy"}}""", "asr"))
        assertEquals("fajr-afasy", AlarmPlan.carSound("""{"car":{"adhan":"aqsa","fajr":"fajr-afasy"}}""", "fajr"))
        assertEquals("makkah", AlarmPlan.carSound("""{"car":{"adhan":"beep"}}""", "isha")) // a beep is not an adhan: the usual recording
        assertEquals("fajr-zahrani", AlarmPlan.carSound(null, "fajr"))
        val a = AlarmPlan.alerts("""{"events":[{"at":5000,"text":"Time for Asr.","sound":null,"kind":"adhan","key":"asr"}]}""", 0).single()
        assertEquals("adhan" to "asr", a.kind to a.key)
    }

    @Test fun theRidingDuaIsOnUnlessTurnedOff() {
        assertEquals(true, AlarmPlan.carRide(null))
        assertEquals(true, AlarmPlan.carRide("""{"car":{"adhan":"makkah"}}"""))
        assertEquals(false, AlarmPlan.carRide("""{"car":{"ride":false}}"""))
        assertEquals(true, AlarmPlan.carRide("not json"))
    }

    @Test fun alertsCarryTheArabicNameAndTheCarCanOnlySay() {
        assertEquals("Time for Asr · العصر", AlarmPlan.noteLine(Alert(0, "Time for Asr.", null, "adhan", "asr")))
        assertEquals("Jumu'ah khutbah in 15 minutes · الجمعة", AlarmPlan.noteLine(Alert(0, "Jumu'ah khutbah in 15 minutes.", null, "pre", "dhuhr")))
        assertEquals("Suhoor ends in 30 minutes.", AlarmPlan.noteLine(Alert(0, "Suhoor ends in 30 minutes.", null, "suhoor", "")))
        assertEquals(AlarmPlan.NONE, AlarmPlan.carSound("""{"car":{"adhan":"makkah","mode":"say"}}""", "asr"))
        assertEquals("makkah", AlarmPlan.carSound("""{"car":{"adhan":"makkah","mode":"full"}}""", "asr"))
    }

    @Test fun nothingInTheCarOnlyWhenChosen() {
        assertEquals(true, AlarmPlan.carOff("""{"car":{"mode":"off"}}"""))
        assertEquals(false, AlarmPlan.carOff("""{"car":{"mode":"say"}}"""))
        assertEquals(false, AlarmPlan.carOff(null))
        assertEquals(false, AlarmPlan.carOff("not json"))
    }

    @Test fun theStatusBarCountdownIsOnUnlessTurnedOff() {
        assertEquals(true, Countdown.on(null))
        assertEquals(true, Countdown.on("""{"v":1}"""))
        assertEquals(false, Countdown.on("""{"countdown":false}"""))
    }
}
