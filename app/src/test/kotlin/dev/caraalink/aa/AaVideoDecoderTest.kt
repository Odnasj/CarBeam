package dev.caraalink.aa

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaVideoDecoderTest {

    @Test
    fun `inspectAnnexBNal detects SPS and PPS config-only payloads`() {
        val config = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F, // SPS (type 7)
            0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte(), // PPS (type 8)
        )
        val summary = AaVideoDecoder.inspectAnnexBNal(config)
        assertTrue(summary.hasSpsOrPps)
        assertFalse(summary.hasIdr)
        assertFalse(summary.hasNonIdrSlice)
        assertTrue(summary.isConfigOnly)
    }

    @Test
    fun `inspectAnnexBNal detects inline SPS PPS plus IDR keyframe`() {
        val frame = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F, // SPS
            0x00, 0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, // PPS
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte(), // IDR (type 5)
        )
        val summary = AaVideoDecoder.inspectAnnexBNal(frame)
        assertTrue(summary.hasSpsOrPps)
        assertTrue(summary.hasIdr)
        assertFalse(summary.isConfigOnly)
    }

    @Test
    fun `inspectAnnexBNal identifies non-IDR P-frame slices without falsely flagging IDR`() {
        val pFrame = byteArrayOf(0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x22, 0x05)
        val summary = AaVideoDecoder.inspectAnnexBNal(pFrame)
        assertFalse(summary.hasSpsOrPps)
        assertFalse(summary.hasIdr)
        assertTrue(summary.hasNonIdrSlice)
        assertFalse(summary.isConfigOnly)
    }
}
