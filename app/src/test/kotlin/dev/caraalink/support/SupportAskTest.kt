package dev.caraalink.support

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportAskTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000 * day

    @Test
    fun dueOnlyForHelpedNonSupportersEveryThirtyDays() {
        assertTrue(SupportAsk.isDue(helped = true, supported = false, lastShownAt = 0, now = now))
        assertFalse(SupportAsk.isDue(helped = false, supported = false, lastShownAt = 0, now = now))
        assertFalse(SupportAsk.isDue(helped = true, supported = true, lastShownAt = 0, now = now))
        assertFalse(SupportAsk.isDue(helped = true, supported = false, lastShownAt = now - 30 * day + 1, now = now))
        assertTrue(SupportAsk.isDue(helped = true, supported = false, lastShownAt = now - 30 * day, now = now))
    }

    @Test
    fun aClockMovedBackwardsStillAsks() {
        assertTrue(SupportAsk.isDue(helped = true, supported = false, lastShownAt = now + 5 * day, now = now))
    }

    @Test
    fun normalizesValidPaypalLinksAndHandles() {
        assertEquals("https://paypal.me/carbeam", SupportAsk.normalizePaypalUrl("https://paypal.me/carbeam/"))
        assertEquals("https://paypal.me/carbeam", SupportAsk.normalizePaypalUrl("http://paypal.me/carbeam"))
        assertEquals("https://paypal.me/carbeam", SupportAsk.normalizePaypalUrl("paypal.me/carbeam"))
        assertEquals("https://paypal.me/carbeam", SupportAsk.normalizePaypalUrl("@carbeam"))
        assertEquals("https://paypal.me/carbeam", SupportAsk.normalizePaypalUrl("carbeam"))
        assertEquals(
            "https://www.paypal.com/paypalme/carbeam",
            SupportAsk.normalizePaypalUrl("https://www.paypal.com/paypalme/carbeam"),
        )
        assertEquals("paypal.me/carbeam", SupportAsk.paypalDisplayLabel("https://paypal.me/carbeam"))
    }

    @Test
    fun rejectsInvalidOrNonPaypalUrls() {
        assertNull(SupportAsk.normalizePaypalUrl(""))
        assertNull(SupportAsk.normalizePaypalUrl("   "))
        assertNull(SupportAsk.normalizePaypalUrl("javascript:alert(1)"))
        assertNull(SupportAsk.normalizePaypalUrl("https://evil.example.com/paypal.me/test"))
        assertNull(SupportAsk.normalizePaypalUrl("https://paypal.me/"))
    }

    @Test
    fun theCarPageComesBackWeekly() {
        val week = SupportAsk.CAR_PAGE_INTERVAL_MS
        assertFalse(SupportAsk.isDue(helped = true, supported = false, lastShownAt = now - 7 * day + 1, now = now, interval = week))
        assertTrue(SupportAsk.isDue(helped = true, supported = false, lastShownAt = now - 7 * day, now = now, interval = week))
    }

    @Test
    fun defaultPaypalUrlIsStaticOdnasj() {
        assertEquals("https://paypal.me/odnasj", SupportAsk.DEFAULT_PAYPAL_URL)
        assertEquals("paypal.me/odnasj", SupportAsk.paypalDisplayLabel(SupportAsk.DEFAULT_PAYPAL_URL))
    }
}
