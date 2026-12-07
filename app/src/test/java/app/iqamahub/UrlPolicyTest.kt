package app.iqamahub

import app.iqamahub.UrlPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {
    @Test fun appPagesStayInside() {
        assertEquals(Decision.INTERNAL, UrlPolicy.decide("https://iqamahub.app/"))
        assertEquals(Decision.INTERNAL, UrlPolicy.decide("https://iqamahub.app/#quran"))
        assertEquals(Decision.INTERNAL, UrlPolicy.decide("HTTPS://IqamaHub.app/api/iqama"))
    }

    @Test fun otherSitesOpenInAnotherApp() {
        assertEquals(Decision.EXTERNAL, UrlPolicy.decide("https://example.com/"))
        assertEquals(Decision.EXTERNAL, UrlPolicy.decide("https://evil-iqamahub.app/"))
        assertEquals(Decision.EXTERNAL, UrlPolicy.decide("https://iqamahub.app.evil.com/"))
        assertEquals(Decision.EXTERNAL, UrlPolicy.decide("mailto:someone@example.com"))
    }

    @Test fun lookAlikeTricksAreNotTheApp() {
        assertEquals(Decision.EXTERNAL, UrlPolicy.decide("https://iqamahub.app@evil.com/"))
        assertEquals(Decision.EXTERNAL, UrlPolicy.decide("https://iqamahub.app:8443/"))
    }

    @Test fun unsafeSchemesAreBlocked() {
        listOf(
            "http://iqamahub.app/", "javascript:alert(1)", "file:///sdcard/x.html",
            "intent://x#Intent;scheme=https;end", "data:text/html,hi", "", "   ", "not a url",
        ).forEach { assertEquals(it, Decision.BLOCKED, UrlPolicy.decide(it)) }
        assertEquals(Decision.BLOCKED, UrlPolicy.decide(null))
    }

    @Test fun permissionsOnlyForTheAppOrigin() {
        assertTrue(UrlPolicy.isAppOrigin("https://iqamahub.app"))
        assertFalse(UrlPolicy.isAppOrigin("https://example.com"))
        assertFalse(UrlPolicy.isAppOrigin(null))
    }
}
