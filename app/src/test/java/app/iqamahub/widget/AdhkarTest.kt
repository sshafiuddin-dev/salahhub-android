package app.iqamahub.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdhkarTest {
    private fun m(h: Int, min: Int = 0) = (h * 60L + min) * 60_000L
    private fun row(name: String, adhan: Long, iqama: Long? = null) = Row(name, adhan, iqama, "", "")
    // a day: Fajr 5:00 (iqama 5:20), sunrise 6:30, Dhuhr 12:30 (12:45), Asr 16:00 (16:15), Maghrib 18:30 (no later iqama), Isha 20:00 (20:15)
    private val rows = listOf(row("Fajr", m(5), m(5, 20)), row("Sunrise", m(6, 30)), row("Dhuhr", m(12, 30), m(12, 45)),
        row("Asr", m(16), m(16, 15)), row("Maghrib", m(18, 30), m(18, 30)), row("Isha", m(20), m(20, 15)))
    private fun at(h: Int, min: Int, fasting: Boolean = false) = Adhkar.pick(rows, m(h, min), fasting).key

    @Test fun theDayInOrder() {
        assertEquals("sleep", at(4, 0))
        assertEquals("morning", at(5, 10)) // between the adhan and the iqama
        assertEquals("prayer", at(5, 30))
        assertEquals("morning", at(6, 0))
        assertEquals("general", at(6, 40))
        assertEquals("prayer", at(13, 0))
        assertEquals("general", at(14, 0))
        assertEquals("evening", at(17, 0))
        assertEquals("prayer", at(18, 40)) // Maghrib's own window
        assertEquals("general", at(19, 0))
        assertEquals("sleep", at(21, 0))
    }

    @Test fun whileFastingIftarTakesTheEveningsPlace() {
        assertEquals("iftar", at(17, 0, true))
        assertEquals("iftar", at(18, 40, true)) // up to a quarter hour after the Maghrib adhan
        assertEquals("prayer", at(18, 46, true)) // then the rest of the prayer's window
        assertEquals("general", at(19, 0, true))
    }

    @Test fun anIncompleteDayIsPlainAdhkarAndEdgesAreInOrderToUse() {
        assertEquals("general", Adhkar.pick(rows.filter { it.name != "Asr" }, m(17), false).key)
        assertTrue(Adhkar.edges(rows, false).all { it > 0 })
        assertTrue(Adhkar.edges(rows, true).size > Adhkar.edges(rows, false).size)
    }
}
