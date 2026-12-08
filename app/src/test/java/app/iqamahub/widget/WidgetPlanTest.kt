package app.iqamahub.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPlanTest {
    // Two days as pushAlarms() sends them, cut down; Maghrib's iqama is at its adhan, Isha has none
    private val json = """{"days":[
        {"label":"Tue, Dec 8","rows":[
          {"name":"Dhuhr","adhan":1000,"iqama":2000,"a":"11:50 AM","i":"12:30 PM"},
          {"name":"Maghrib","adhan":3000,"iqama":3000,"a":"4:32 PM","i":"4:32 PM"},
          {"name":"Isha","adhan":4000,"iqama":null,"a":"5:53 PM","i":""}]},
        {"label":"Wed, Dec 9","rows":[
          {"name":"Fajr","adhan":9000,"iqama":9500,"a":"5:48 AM","i":"6:15 AM"}]}]}"""
    private val days = WidgetPlan.days(json)

    @Test fun readsTheDaysAsThePageWritesThem() {
        assertEquals(listOf("Tue, Dec 8", "Wed, Dec 9"), days.map { it.label })
        assertEquals(Row("Isha", 4000, null, "5:53 PM", ""), days[0].rows[2])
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

    @Test fun pastTheLastDayOrWithoutDataThereIsNoNext() {
        assertNull(WidgetPlan.next(days, 10_000))
        assertTrue(WidgetPlan.days(null).isEmpty())
        assertTrue(WidgetPlan.days("{bad").isEmpty())
        assertTrue(WidgetPlan.days("""{"v":1,"events":[]}""").isEmpty()) // an older page sends no days
    }
}
