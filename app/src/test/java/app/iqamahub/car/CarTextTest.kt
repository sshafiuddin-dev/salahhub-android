package app.iqamahub.car

import app.iqamahub.widget.Day
import app.iqamahub.widget.Next
import app.iqamahub.widget.Row
import org.junit.Assert.assertEquals
import org.junit.Test

class CarTextTest {
    private val asr = Row("Asr", 3_600_000, 5_400_000, "2:14 PM", "2:45 PM")
    private val maghrib = Row("Maghrib", 9_000_000, 9_000_000, "4:31 PM", "4:31 PM")

    @Test fun spansAreRoundedUpAndWordedPlainly() {
        assertEquals("1 minute", CarText.span(5_000))
        assertEquals("32 minutes", CarText.span(31 * 60_000 + 1))
        assertEquals("1 hour", CarText.span(60 * 60_000))
        assertEquals("2 hours 5 minutes", CarText.span(125 * 60_000))
    }

    @Test fun nextPrayerWithTheWeather() {
        val n = Next(Day("Tue, Dec 8", listOf(asr)), 0, false, asr.adhan)
        assertEquals("Asr in 32 minutes, at 2:14 PM. 47 degrees, clear. High 50, low 34.",
            CarText.next(n, asr.adhan - 32 * 60_000, "47°F, clear · H 50° L 34°"))
        val iq = Next(Day("Tue, Dec 8", listOf(asr)), 0, true, asr.iqama!!)
        assertEquals("Asr iqama in 1 hour, at 2:45 PM.", CarText.next(iq, asr.iqama!! - 3_600_000, null))
        assertEquals("Open IqamaHub on your phone to update the prayer times. -3 degrees.", CarText.next(null, 0, "-3°C"))
    }

    @Test fun oneRowSaysTheIqamaOnlyWhenItIsItsOwnTime() {
        assertEquals("Asr. Adhan at 2:14 PM. Iqama at 2:45 PM.", CarText.row(asr))
        assertEquals("Maghrib. Adhan at 4:31 PM.", CarText.row(maghrib))
    }
}
