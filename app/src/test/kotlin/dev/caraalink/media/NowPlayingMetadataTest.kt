package dev.caraalink.media

import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingMetadataTest {

    @Test
    fun interpolatedPositionAdvancesWhenPlayingAndStaysFixedWhenPaused() {
        val playing = NowPlayingMetadata(
            title = "Midnight City",
            artist = "M83",
            isPlaying = true,
            durationMs = 240_000L,
            positionMs = 30_000L,
            playbackSpeed = 1.5f,
            positionTimestampMs = 1_000L,
        )
        // +10s elapsed at 1.5x speed => +15s => 45,000ms
        assertEquals(45_000L, playing.interpolatedPositionMs(11_000L))
        assertEquals(45_000f / 240_000f, playing.progressFraction(11_000L), 0.0001f)

        // Clamped at track duration
        assertEquals(240_000L, playing.interpolatedPositionMs(500_000L))
        assertEquals(1f, playing.progressFraction(500_000L), 0.0001f)

        // Paused never advances beyond stored positionMs
        val paused = playing.copy(isPlaying = false)
        assertEquals(30_000L, paused.interpolatedPositionMs(11_000L))
    }

    @Test
    fun handlesZeroDurationAndFormatsShortAndLongTimestamps() {
        val unknownDuration = NowPlayingMetadata(
            isPlaying = true,
            durationMs = 0L,
            positionMs = -500L,
            positionTimestampMs = 1_000L,
        )
        assertEquals(0L, unknownDuration.interpolatedPositionMs(10_000L))
        assertEquals(0f, unknownDuration.progressFraction(10_000L), 0.0001f)

        assertEquals("00:00", NowPlayingMetadata.formatDurationMs(-100L))
        assertEquals("03:45", NowPlayingMetadata.formatDurationMs(225_000L))
        assertEquals("1:02:09", NowPlayingMetadata.formatDurationMs(3_729_000L))
    }
}
