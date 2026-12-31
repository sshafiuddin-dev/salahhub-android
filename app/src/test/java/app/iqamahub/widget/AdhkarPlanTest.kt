package app.iqamahub.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdhkarPlanTest {
    // Two days as the page sends them (pushAlarms), cut down: Fajr at 1000 and 11000, the set changing at 1000 and 2000 on day one
    private val json = """{"adhkar":{"morning":{"title":"Morning adhkar","when":"","items":[
          {"k":"27:3","ar":"سُبْحَانَ","en":"How perfect","n":100,"src":"Hisn al-Muslim, ch. 27"}]},
        "sleep":{"title":"Before sleep","when":"","items":[{"k":"28:0","ar":"بِاسْمِكَ","en":"In Your name","n":0,"src":"Bukhari"}]}},
      "days":[
        {"rows":[{"name":"Fajr","adhan":1000,"iqama":null}],"ak":{"cd":"2026-12-31","segs":[[0,"sleep"],[1000,"morning"],[2000,"daily"]],
          "x":{"daily":{"title":"Dua for today","items":[{"k":"24:2","ar":"رَبَّنَا","en":"Our Lord","n":0,"src":"x"},{"k":"nawawi:29","ar":"إنَّمَا","en":"Deeds","n":0,"src":"y","t":"Hadith of the day"}]}}}},
        {"rows":[{"name":"Fajr","adhan":11000,"iqama":null}],"ak":{"cd":"2027-01-01","segs":[[10000,"sleep"],[11000,"morning"]],"x":{}}}]}"""

    @Test fun beforeFajrTheSleepSetBelongsToYesterday() {
        val a = AdhkarPlan.now(json, 500)!!
        assertEquals("sleep" to "2026-12-30", a.key to a.day)
    }

    @Test fun afterFajrTheMorningSetAndTodaysCountDay() {
        val a = AdhkarPlan.now(json, 1500)!!
        assertEquals(listOf("sleep", "morning").last() to "2026-12-31", a.key to a.day)
        assertEquals("27:3", a.items[0].k)
        assertEquals(100, a.items[0].n)
    }

    @Test fun theDatesOwnSetComesFromTheDay() {
        val a = AdhkarPlan.now(json, 2500)!!
        assertEquals(listOf("24:2", "nawawi:29"), a.items.map { it.k })
        assertEquals("Hadith of the day", a.items[1].t)
    }

    @Test fun aNewCountDayStartsAtTheNextFajr() {
        assertEquals("2026-12-31", AdhkarPlan.now(json, 10500)!!.day) // sleep, still the evening of the 31st
        assertEquals("2027-01-01", AdhkarPlan.now(json, 11500)!!.day)
    }

    @Test fun theNextChange() {
        assertEquals(1000L, AdhkarPlan.edge(json, 500))
        assertEquals(2000L, AdhkarPlan.edge(json, 1000))
        assertNull(AdhkarPlan.edge(json, 11000))
    }

    @Test fun anOlderPageGivesNothing() {
        assertNull(AdhkarPlan.now("""{"days":[{"rows":[]}]}""", 1))
        assertNull(AdhkarPlan.now(null, 1))
    }
}
