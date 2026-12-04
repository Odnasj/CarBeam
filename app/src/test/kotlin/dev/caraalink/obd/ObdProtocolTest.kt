package dev.caraalink.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdProtocolTest {

    @Test
    fun parseSupportedPidsBitmaskDecodes0100And0120() {
        // BE 1F A8 13 -> classic common PIDs bitmask:
        // byte0 0xBE = 1011 1110 -> PIDs 01, 03, 04, 05, 06, 07
        // byte1 0x1F = 0001 1111 -> PIDs 0C, 0D, 0E, 0F, 10
        // byte2 0xA8 = 1010 1000 -> PIDs 11, 13, 15
        // byte3 0x13 = 0001 0011 -> PIDs 1C, 1F, 20
        val pids = ObdProtocol.parseSupportedPidsBitmask(0x00, "SEARCHING...\r41 00 BE 1F A8 13\r>")
        assertTrue(0x01 in pids)
        assertTrue(0x04 in pids)
        assertTrue(0x05 in pids)
        assertTrue(0x0C in pids)
        assertTrue(0x0D in pids)
        assertTrue(0x10 in pids)
        assertTrue(0x11 in pids)
        assertTrue(0x20 in pids)
        assertFalse(0x02 in pids)
        assertTrue(0x0E in pids)

        // Base 0x20 -> 41 20 80 01 00 00 -> PID 0x21 and 0x30
        val pids20 = ObdProtocol.parseSupportedPidsBitmask(0x20, "412080010000\r>")
        assertEquals(setOf(0x21, 0x30), pids20)
    }

    @Test
    fun parseMode01PidsDecodesEngineRpmSpeedTempLoadVoltageFuel() {
        val base = ObdLiveSnapshot(connectionState = ObdConnectionState.CONNECTED)
        val now = 10_000L

        // RPM: (0x1A * 256 + 0xF8) / 4 = 6904 / 4 = 1726 RPM
        val afterRpm = ObdProtocol.parseMode01Pid(0x0C, "41 0C 1A F8\r>", base, now)
        assertNotNull(afterRpm)
        assertEquals(1726, afterRpm?.rpm)

        // Speed: 0x5A = 90 km/h (also sets lastSpeedUpdatedMs)
        val afterSpeed = ObdProtocol.parseMode01Pid(0x0D, "7E8 03 41 0D 5A\r>", base, now)
        assertEquals(90, afterSpeed?.speedKmh)
        assertEquals(now, afterSpeed?.lastSpeedUpdatedMs)
        assertTrue(afterSpeed!!.hasFreshSpeed(now + 1_000L))
        assertFalse(afterSpeed.hasFreshSpeed(now + 5_000L))

        // Coolant & sub-zero ambient temperature (A - 40)
        val afterCoolant = ObdProtocol.parseMode01Pid(0x05, "41 05 82", base, now) // 130 - 40 = 90 °C
        assertEquals(90, afterCoolant?.coolantTempC)
        val afterColdAmbient = ObdProtocol.parseMode01Pid(0x46, "41 46 1E", base, now) // 30 - 40 = -10 °C
        assertEquals(-10, afterColdAmbient?.ambientTempC)

        // Engine Load / Throttle / Fuel Level (A * 100 / 255)
        val afterLoad = ObdProtocol.parseMode01Pid(0x04, "41 04 FF", base, now)
        assertEquals(100f, afterLoad!!.engineLoadPct!!, 0.05f)
        val afterThrottle = ObdProtocol.parseMode01Pid(0x11, "41 11 00", base, now)
        assertEquals(0f, afterThrottle!!.throttlePct!!, 0.05f)
        val afterFuel = ObdProtocol.parseMode01Pid(0x2F, "41 2F 80", base, now)
        assertEquals(50.2f, afterFuel!!.fuelLevelPct!!, 0.3f)

        // Control Module Voltage (0142): (0x37 * 256 + 0xDC) / 1000 = 14300 / 1000 = 14.3V
        val afterVolt = ObdProtocol.parseMode01Pid(0x42, "41 42 37 DC", base, now)
        assertEquals(14.3f, afterVolt!!.voltageV!!, 0.01f)

        // MAP / MAF / Fuel Rate / Hybrid SOC / Oil
        assertEquals(101, ObdProtocol.parseMode01Pid(0x0B, "41 0B 65", base, now)?.mapKpa)
        assertEquals(12.34f, ObdProtocol.parseMode01Pid(0x10, "41 10 04 D2", base, now)!!.mafGramsPerSec!!, 0.01f)
        assertEquals(1.5f, ObdProtocol.parseMode01Pid(0x5E, "41 5E 00 1E", base, now)!!.fuelRateLph!!, 0.01f)
        assertEquals(78.4f, ObdProtocol.parseMode01Pid(0x5B, "41 5B C8", base, now)!!.hybridBatterySocPct!!, 0.5f)
        assertEquals(95, ObdProtocol.parseMode01Pid(0x5C, "41 5C 87", base, now)?.oilTempC)

        // MIL & DTC count (0101): A=0x82 -> MIL on, 2 DTCs
        val mil = ObdProtocol.parseMode01Pid(0x01, "41 01 82 00 00 00", base, now)
        assertTrue(mil!!.milOn)
        assertEquals(2, mil.ecuDtcCount)
    }

    @Test
    fun rejectsNoDataAndErrorsAndParsesAtRvVoltage() {
        val base = ObdLiveSnapshot(connectionState = ObdConnectionState.CONNECTED)
        assertNull(ObdProtocol.parseMode01Pid(0x0C, "NO DATA\r>", base, 5000L))
        assertTrue(ObdProtocol.isErrorResponse("CAN ERROR\r>"))
        assertFalse(ObdProtocol.isErrorResponse("41 0C 0B B8\r>"))

        assertEquals(13.8f, ObdProtocol.parseAtRvVoltage("13.8V\r>")!!, 0.01f)
        assertEquals(12.4f, ObdProtocol.parseAtRvVoltage("12,4 V")!!, 0.01f)
        assertNull(ObdProtocol.parseAtRvVoltage("?"))
    }

    @Test
    fun parseMode03DtcsHandlesSingleFrameAndIsoTpMultiLineAcrossCategories() {
        // Single CAN frame with count byte 02 -> P0301 (03 01), C0123 (41 23)
        val single = ObdProtocol.parseMode03Dtcs("43 02 03 01 41 23 00 00\r>")
        assertEquals(listOf("P0301", "C0123"), single.map { it.code })
        assertEquals(ObdDtcCode.Category.POWERTRAIN, single[0].category)
        assertEquals(ObdDtcCode.Category.CHASSIS, single[1].category)

        // Multi-line ISO-TP: count 03 -> P0171 (01 71), B1004 (90 04), U0100 (C1 00)
        val multi = ObdProtocol.parseMode03Dtcs(
            """
            009
            0: 43 03 01 71 90 04
            1: C1 00 00 00 00 00
            >
            """.trimIndent(),
        )
        assertEquals(listOf("P0171", "B1004", "U0100"), multi.map { it.code })
        assertEquals(ObdDtcCode.Category.BODY, multi[1].category)
        assertEquals(ObdDtcCode.Category.NETWORK, multi[2].category)

        // Zero DTCs
        assertTrue(ObdProtocol.parseMode03Dtcs("43 00\r>").isEmpty())
        assertTrue(ObdProtocol.parseMode03Dtcs("NO DATA\r>").isEmpty())
    }
}
