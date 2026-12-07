package dev.caraalink.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `isNewerVersion handles semver comparisons accurately`() {
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", "1.6.0"))
        assertTrue(UpdateChecker.isNewerVersion("v1.7.0", "1.6.0"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.6.0", "1.6.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.5.9", "1.6.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.6.0", "1.6.1"))
    }

    @Test
    fun `selectApkAssetUrl prefers CarBeam apk over versioned apk`() {
        val release = JSONObject().put(
            "assets",
            JSONArray()
                .put(JSONObject().put("name", "CarBeam-v1.6.1.apk").put("browser_download_url", "https://example.com/CarBeam-v1.6.1.apk"))
                .put(JSONObject().put("name", "CarBeam.apk").put("browser_download_url", "https://example.com/CarBeam.apk")),
        )
        assertEquals("https://example.com/CarBeam.apk", UpdateChecker.selectApkAssetUrl(release))
    }

    @Test
    fun `selectApkAssetUrl returns null when no apk asset exists`() {
        val release = JSONObject().put(
            "assets",
            JSONArray().put(JSONObject().put("name", "notes.txt").put("browser_download_url", "https://example.com/notes.txt")),
        )
        assertNull(UpdateChecker.selectApkAssetUrl(release))
    }
}
