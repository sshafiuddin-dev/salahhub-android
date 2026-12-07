package app.iqamahub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CssColorTest {
    @Test fun hex() {
        assertEquals(0xFFF3EDE1.toInt(), CssColor.parse("#F3EDE1"))
        assertEquals(0xFFAABBCC.toInt(), CssColor.parse("#abc"))
    }

    @Test fun rgbFunctions() {
        assertEquals(0xFF000000.toInt(), CssColor.parse("rgb(0, 0, 0)"))
        assertEquals(0xFF0B2A33.toInt(), CssColor.parse("rgba(11, 42, 51, 1)"))
        assertEquals(0xFF0B2A33.toInt(), CssColor.parse("rgb(11 42 51 / 100%)"))
    }

    @Test fun transparentAndJunkGiveNull() {
        assertNull(CssColor.parse("rgba(0, 0, 0, 0)"))
        assertNull(CssColor.parse(""))
        assertNull(CssColor.parse(null))
        assertNull(CssColor.parse("color(srgb 1 0 0)"))
        assertNull(CssColor.parse("#12"))
    }

    @Test fun lightness() {
        assertTrue(CssColor.isLight(0xFFF3EDE1.toInt()))
        assertFalse(CssColor.isLight(0xFF0B2A33.toInt()))
    }
}
