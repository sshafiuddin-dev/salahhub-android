package app.iqamahub.carry

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakersTest {
    @Test fun speakersAndStereosNotHeadphonesOrWatches() {
        assertEquals(listOf(true, true, true, false, false, false), listOf(0x414, 0x420, 0x408, 0x418, 0x404, 0x704).map { Speakers.asks(it) })
    }
}
