package app.iqamahub.alarms

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WakePlanTest {
    private val min = 60_000L
    private fun alarm(snooze: Int, fajr: Long) = JSONObject().put("snooze", snooze).put("fajr", fajr)

    @Test fun snoozeRingsAgainAfterTheChosenMinutes() {
        assertEquals(1_000 + 5 * min, WakePlan.nextRing(alarm(5, 100 * min), 1_000, false))
    }

    @Test fun anUnansweredAlarmStopsSnoozingAtFajr() {
        assertNull(WakePlan.nextRing(alarm(5, 20 * min), 16 * min, true))
        assertEquals(19 * min, WakePlan.nextRing(alarm(5, 20 * min), 14 * min, true))
        // a snooze the user asked for still happens
        assertEquals(21 * min, WakePlan.nextRing(alarm(5, 20 * min), 16 * min, false))
    }

    @Test fun timeLeftReadsInWords() {
        assertEquals("in 1 hour", WakePlan.inWords(0, 60 * min))
        assertEquals("in 2 hours 1 minute", WakePlan.inWords(0, 121 * min))
        assertEquals("in 45 minutes", WakePlan.inWords(0, 45 * min))
        assertEquals("", WakePlan.inWords(10 * min, 0))
    }

    @Test fun onlyWakeEventsCarryTheirDetailsAndTheLook() {
        val plan = """{"wake":{"radius":12},"events":[{"at":10,"text":"a","kind":"wake","fajr":99},{"at":20,"text":"b","kind":"adhan"}]}"""
        val (wake, adhan) = AlarmPlan.alerts(plan, 0)
        assertNotNull(wake.wake)
        assertNull(adhan.wake)
        assertEquals(12, JSONObject(WakePlan.withLook(wake.wake!!, plan)).getJSONObject("look").getInt("radius"))
    }
}
