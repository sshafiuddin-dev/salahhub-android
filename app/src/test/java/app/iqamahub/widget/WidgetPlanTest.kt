package app.iqamahub.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WidgetPlanTest {
    // Two days as pushAlarms() sends them, cut down; Maghrib's iqama is at its adhan, Isha has none
    private val json = """{"days":[
        {"label":"Tue, Dec 8","rows":[
          {"name":"Dhuhr","adhan":1000,"iqama":2000,"a":"11:50 AM","i":"12:30 PM"},
          {"name":"Maghrib","adhan":3000,"iqama":3000,"a":"4:32 PM","i":"4:32 PM"},
          {"name":"Isha","adhan":4000,"iqama":null,"a":"5:53 PM","i":""}],
         "cards":[{"kind":"Dua for today","ar":"رَبَّنَا","en":"Our Lord","src":"Hisn al-Muslim"},
                  {"kind":"Hadith of the day","ar":"إنَّمَا","en":"Deeds","src":"An-Nawawi’s Forty, no. 1 · Bukhari and Muslim"}]},
        {"label":"Wed, Dec 9","rows":[
          {"name":"Fajr","ar":"الفجر","adhan":9000,"iqama":9500,"a":"5:48 AM","i":"6:15 AM"}]}]}"""
    private val days = WidgetPlan.days(json)

    @Test fun readsTheDaysAsThePageWritesThem() {
        assertEquals(listOf("Tue, Dec 8", "Wed, Dec 9"), days.map { it.label })
        assertEquals(Row("Isha", 4000, null, "5:53 PM", ""), days[0].rows[2])
        assertEquals("الفجر", days[1].rows[0].ar) // sent since the web app handed over Arabic names
    }

    @Test fun beforeAnAdhanItIsNext() {
        val n = WidgetPlan.next(days, 500)!!
        assertEquals("Dhuhr" to false, n.row.name to n.iqama)
        assertEquals(1000L, n.at)
    }

    @Test fun afterTheAdhanItsIqamaIsNext() {
        val n = WidgetPlan.next(days, 1500)!!
        assertEquals("Dhuhr" to true, n.row.name to n.iqama)
        assertEquals(2000L, n.at)
    }

    @Test fun anIqamaAtTheAdhanIsSkipped() {
        val n = WidgetPlan.next(days, 3000)!!
        assertEquals("Isha" to false, n.row.name to n.iqama)
    }

    @Test fun afterTheLastPrayerTomorrowIsShown() {
        val n = WidgetPlan.next(days, 4500)!!
        assertEquals("Wed, Dec 9" to "Fajr", n.day.label to n.row.name)
    }

    @Test fun todaysCardsAreThoseOfTheDayStillGoing() {
        assertEquals(listOf("Dua for today", "Hadith of the day"), WidgetPlan.today(days, 3500)!!.cards.map { it.kind })
        assertEquals("Wed, Dec 9", WidgetPlan.today(days, 4500)!!.label) // after the last prayer of Dec 8 has gone by midnight
        assertTrue(WidgetPlan.today(days, 4500)!!.cards.isEmpty()) // an older page sends no cards
        assertNull(WidgetPlan.today(days, 10_000))
    }

    @Test fun ramadanIsWordedAsOnThePage() {
        val r = WidgetPlan.ramadan("""{"ramadan":{"start":"2027-02-08","dua":{"ar":"اللَّهُمَّ بَلِّغْنَا رَمَضَانَ","tr":"Allāhumma ballighnā Ramaḍān","en":"O Allah, let us reach Ramadan"}}}""")!!
        assertEquals("Ramadan in 62 days" to true, WidgetPlan.ramadanLine(r, LocalDate.of(2026, 12, 8)))
        assertEquals("Ramadan begins tomorrow" to true, WidgetPlan.ramadanLine(r, LocalDate.of(2027, 2, 7)))
        assertEquals("Ramadan, day 1" to false, WidgetPlan.ramadanLine(r, LocalDate.of(2027, 2, 8)))
        assertEquals("Ramadan, day 30" to false, WidgetPlan.ramadanLine(r, LocalDate.of(2027, 3, 9)))
        assertNull(WidgetPlan.ramadanLine(r, LocalDate.of(2027, 3, 10)))
        assertNull(WidgetPlan.ramadan("""{"ramadan":null}"""))
        assertNull(WidgetPlan.ramadan(null))
    }

    @Test fun theLastDayOfRamadanTurnsToEidAtMaghrib() {
        val d = WidgetPlan.days("""{"days":[{"label":"Mon, Mar 8","rows":[{"name":"Maghrib","adhan":5000,"iqama":5000,"a":"","i":""}],
            "rm":{"text":"Ramadan, day 29","en":"Pay Zakāt al-Fiṭr before the Eid salah","src":"Bukhari 1503",
                  "eve":{"text":"Eid al-Fitr tomorrow","en":"Pay Zakāt al-Fiṭr before the Eid salah","src":"Bukhari 1503"}}}]}""")
        assertEquals("Ramadan, day 29", WidgetPlan.rmNow(d[0], 4999)!!.text)
        assertEquals("Eid al-Fitr tomorrow", WidgetPlan.rmNow(d[0], 5000)!!.text)
        assertEquals("Bukhari 1503", WidgetPlan.rmNow(d[0], 5000)!!.src)
        assertNull(WidgetPlan.rmNow(WidgetPlan.days("""{"days":[{"label":"x","rows":[]}]}""")[0], 0)) // an older page: the app's own count
    }

    @Test fun weatherIsWordedAsOnThePage() {
        assertEquals("47°F, clear · H 48° L 34°", WidgetPlan.weatherLine(47.4, "F", "clear", 48.0, 33.6))
        assertEquals("9°C", WidgetPlan.weatherLine(8.6, "C", "", null, null))
    }

    @Test fun pastTheLastDayOrWithoutDataThereIsNoNext() {
        assertNull(WidgetPlan.next(days, 10_000))
        assertTrue(WidgetPlan.days(null).isEmpty())
        assertTrue(WidgetPlan.days("{bad").isEmpty())
        assertTrue(WidgetPlan.days("""{"v":1,"events":[]}""").isEmpty()) // an older page sends no days
    }
}
