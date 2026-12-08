package dev.caraalink.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarWebAdShieldTest {

    @Test
    fun selectsDesktopChromeUaForYouTubeMusicAndMobileForYouTubeMobile() {
        assertTrue(CarWebShield.needsDesktopUserAgent("https://music.youtube.com"))
        assertTrue(CarWebShield.needsDesktopUserAgent("https://music.youtube.com/watch?v=abc"))
        assertTrue(CarWebShield.needsDesktopUserAgent("https://www.youtube.com/watch?v=abc"))
        assertTrue(CarWebShield.needsDesktopUserAgent("https://app.plex.tv"))

        assertFalse(CarWebShield.needsDesktopUserAgent("https://m.youtube.com"))
        assertFalse(CarWebShield.needsDesktopUserAgent("https://m.twitch.tv"))
        assertFalse(CarWebShield.needsDesktopUserAgent("https://maps.google.com"))
    }

    @Test
    fun buildsCleanChromeUasWithoutWebViewMarkers() {
        val sampleDefaultUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UQ1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/129.0.6668.100 Mobile Safari/537.36"

        val mobile = CarWebShield.buildMobileChromeUa(sampleDefaultUa)
        assertFalse(mobile.contains("; wv"))
        assertFalse(mobile.contains("Version/4.0"))
        assertTrue(mobile.contains("Chrome/129.0.6668.100"))
        assertTrue(mobile.contains("Mobile Safari"))

        val desktop = CarWebShield.buildDesktopChromeUa(sampleDefaultUa)
        assertTrue(desktop.contains("X11; Linux x86_64"))
        assertTrue(desktop.contains("Chrome/129.0.6668.100"))
        assertFalse(desktop.contains("; wv"))
        assertFalse(desktop.contains("Mobile"))
    }

    @Test
    fun blocksAdDomainsAndYouTubeAdEndpointsWhileAllowingNormalVideoStreams() {
        assertEquals(
            CarWebShield.BlockDecision.EMPTY_TEXT,
            CarWebShield.evaluateRequest("https://googleads.g.doubleclick.net/pagead/id", shieldEnabled = true),
        )
        assertEquals(
            CarWebShield.BlockDecision.EMPTY_JSON,
            CarWebShield.evaluateRequest("https://m.youtube.com/youtubei/v1/player/ad_break?prettyPrint=false", shieldEnabled = true),
        )
        assertEquals(
            CarWebShield.BlockDecision.EMPTY_TEXT,
            CarWebShield.evaluateRequest("https://music.youtube.com/api/stats/ads?ns=yt", shieldEnabled = true),
        )
        assertEquals(
            CarWebShield.BlockDecision.EMPTY_TEXT,
            CarWebShield.evaluateRequest("https://rr2---sn-abc.googlevideo.com/videoplayback?oad=1&itag=18", shieldEnabled = true),
        )

        // Normal video/audio streams & YouTube app shell MUST pass through untouched
        assertEquals(
            CarWebShield.BlockDecision.NONE,
            CarWebShield.evaluateRequest("https://rr2---sn-abc.googlevideo.com/videoplayback?expire=170000&source=youtube&itag=140", shieldEnabled = true),
        )
        assertEquals(
            CarWebShield.BlockDecision.NONE,
            CarWebShield.evaluateRequest("https://music.youtube.com/youtubei/v1/player?prettyPrint=false", shieldEnabled = true),
        )
        assertEquals(
            CarWebShield.BlockDecision.NONE,
            CarWebShield.evaluateRequest("https://m.youtube.com/watch?v=dQw4w9WgXcQ", shieldEnabled = true),
        )

        // Respects Shield toggle when disabled
        assertEquals(
            CarWebShield.BlockDecision.NONE,
            CarWebShield.evaluateRequest("https://googleads.g.doubleclick.net/pagead/id", shieldEnabled = false),
        )
    }

    @Test
    fun enforcesHttpsMainFrameAndBlocksExternalIntentHijacks() {
        assertTrue(CarWebShield.isAllowedNavigationScheme("https", isMainFrame = true))
        assertFalse(CarWebShield.isAllowedNavigationScheme("http", isMainFrame = true))
        assertFalse(CarWebShield.isAllowedNavigationScheme("intent", isMainFrame = true))
        assertFalse(CarWebShield.isAllowedNavigationScheme("vnd.youtube", isMainFrame = true))
        assertTrue(CarWebShield.isAllowedNavigationScheme("blob", isMainFrame = false))
        assertFalse(CarWebShield.isAllowedNavigationScheme("blob", isMainFrame = true))
    }
}
