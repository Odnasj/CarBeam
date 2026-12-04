package dev.caraalink.obd

import java.util.Locale
import kotlin.math.roundToInt

enum class ObdConnectionState {
    DISCONNECTED,
    CONNECTING,
    INITIALIZING,
    CONNECTED,
    ERROR,
}

enum class ObdTransportKind {
    NONE,
    CLASSIC,
    BLE,
}

enum class ObdPidSpec(
    val pid: Int,
    val command: String,
    val isFastTier: Boolean,
) {
    MIL_STATUS(0x01, "0101", isFastTier = false),
    ENGINE_LOAD(0x04, "0104", isFastTier = true),
    COOLANT_TEMP(0x05, "0105", isFastTier = false),
    MAP_PRESSURE(0x0B, "010B", isFastTier = false),
    ENGINE_RPM(0x0C, "010C", isFastTier = true),
    VEHICLE_SPEED(0x0D, "010D", isFastTier = true),
    INTAKE_TEMP(0x0F, "010F", isFastTier = false),
    MAF_RATE(0x10, "0110", isFastTier = false),
    THROTTLE_POS(0x11, "0111", isFastTier = true),
    FUEL_LEVEL(0x2F, "012F", isFastTier = false),
    CONTROL_VOLTAGE(0x42, "0142", isFastTier = false),
    AMBIENT_TEMP(0x46, "0146", isFastTier = false),
    HYBRID_SOC(0x5B, "015B", isFastTier = false),
    OIL_TEMP(0x5C, "015C", isFastTier = false),
    FUEL_RATE(0x5E, "015E", isFastTier = false),
}

data class ObdDtcCode(
    val code: String,
    val category: Category,
) {
    enum class Category {
        POWERTRAIN,
        CHASSIS,
        BODY,
        NETWORK,
    }
}

data class ObdLiveSnapshot(
    val connectionState: ObdConnectionState = ObdConnectionState.DISCONNECTED,
    val transportUsed: ObdTransportKind = ObdTransportKind.NONE,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val protocolName: String? = null,
    val statusMessage: String? = null,
    val lastUpdatedMs: Long = 0L,
    val lastSpeedUpdatedMs: Long = 0L,
    val supportedPids: Set<Int> = emptySet(),
    val rpm: Int? = null,
    val speedKmh: Int? = null,
    val engineLoadPct: Float? = null,
    val throttlePct: Float? = null,
    val coolantTempC: Int? = null,
    val intakeTempC: Int? = null,
    val ambientTempC: Int? = null,
    val oilTempC: Int? = null,
    val fuelLevelPct: Float? = null,
    val voltageV: Float? = null,
    val mapKpa: Int? = null,
    val mafGramsPerSec: Float? = null,
    val fuelRateLph: Float? = null,
    val hybridBatterySocPct: Float? = null,
    val milOn: Boolean = false,
    val ecuDtcCount: Int = 0,
    val dtcs: List<ObdDtcCode> = emptyList(),
    val dtcScanInProgress: Boolean = false,
    val lastDtcScanMs: Long = 0L,
) {
    val isConnected: Boolean
        get() = connectionState == ObdConnectionState.CONNECTED

    val isBusyOrConnected: Boolean
        get() = connectionState == ObdConnectionState.CONNECTING ||
            connectionState == ObdConnectionState.INITIALIZING ||
            connectionState == ObdConnectionState.CONNECTED

    fun hasFreshSpeed(nowMs: Long, maxAgeMs: Long = FRESH_SPEED_TTL_MS): Boolean =
        isConnected && speedKmh != null && lastSpeedUpdatedMs > 0L && (nowMs - lastSpeedUpdatedMs) in 0L..maxAgeMs

    companion object {
        const val FRESH_SPEED_TTL_MS = 2_500L
    }
}

/**
 * Pure SAE J1979 / ELM327 ASCII protocol encoder & decoder (no Android dependencies).
 */
object ObdProtocol {

    val INIT_COMMANDS: List<String> = listOf(
        "AT Z",
        "AT E0",
        "AT L0",
        "AT S0",
        "AT H0",
        "AT AT1",
        "AT ST 32",
        "AT SP 0",
    )

    val DISCOVERY_BASES: List<Pair<Int, String>> = listOf(
        0x00 to "0100",
        0x20 to "0120",
        0x40 to "0140",
        0x60 to "0160",
    )

    private val NOISE_PREFIXES = listOf(
        "SEARCHING",
        "BUS INIT",
        "AT",
        "ELM327",
    )

    private val ERROR_TOKENS = listOf(
        "NO DATA",
        "UNABLE TO CONNECT",
        "BUS ERROR",
        "CAN ERROR",
        "DATA ERROR",
        "FB ERROR",
        "BUFFER FULL",
        "STOPPED",
        "ACT ALERT",
        "LV RESET",
        "ERR",
        "?",
    )

    fun cleanResponseLines(raw: String): List<String> =
        raw.replace('>', '\n')
            .replace('\r', '\n')
            .lineSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { line ->
                line.isNotEmpty() && NOISE_PREFIXES.none { prefix -> line.startsWith(prefix) }
            }
            .toList()

    fun isErrorResponse(raw: String): Boolean {
        val upper = raw.uppercase(Locale.US)
        if (ERROR_TOKENS.any { token ->
                if (token == "?") upper.trim() == "?" || upper.contains("\n?") else upper.contains(token)
            }
        ) {
            // Only classify as pure error if there's no valid Mode 41/43 hex line alongside it.
            val hasValidFrame = cleanResponseLines(raw).any { line ->
                val compact = extractCleanHex(line)
                compact.startsWith("41") || compact.startsWith("43")
            }
            return !hasValidFrame
        }
        return false
    }

    /**
     * Parses a Mode 01 supported-PID bitmask response (`0100`, `0120`, `0140`, `0160`).
     */
    fun parseSupportedPidsBitmask(basePid: Int, rawResponse: String): Set<Int> {
        val bytes = extractMode01PayloadBytes(basePid, rawResponse) ?: return emptySet()
        if (bytes.size < 4) return emptySet()
        val out = LinkedHashSet<Int>()
        for (byteIndex in 0 until 4) {
            val b = bytes[byteIndex]
            for (bit in 0 until 8) {
                val mask = 1 shl (7 - bit)
                if ((b and mask) != 0) {
                    out.add(basePid + byteIndex * 8 + bit + 1)
                }
            }
        }
        return out
    }

    /**
     * Extracts raw payload bytes `[A, B, C, ...]` for a given Mode 01 [pid] from any standard
     * ELM327 response (spaced, compact, multi-ECU, or CAN multi-line).
     */
    fun extractMode01PayloadBytes(pid: Int, rawResponse: String): List<Int>? {
        val pidHex = String.format(Locale.US, "%02X", pid and 0xFF)
        val header = "41$pidHex"
        for (line in cleanResponseLines(rawResponse)) {
            val tokens = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.size >= 3) {
                for (t in 0 until tokens.size - 1) {
                    if (tokens[t] == "41" && tokens[t + 1] == pidHex) {
                        val restHex = tokens.subList(t + 2, tokens.size).joinToString("") { extractCleanHex(it) }
                        val bytes = hexToByteList(restHex)
                        if (bytes.isNotEmpty()) return bytes
                    }
                }
            }
            val hex = extractCleanHex(line)
            if (hex.length < 6) continue
            val idx = findHeaderIndex(hex, header) ?: continue
            val payloadHex = hex.substring(idx + 4)
            val bytes = hexToByteList(payloadHex)
            if (bytes.isNotEmpty()) return bytes
        }
        return null
    }

    /**
     * Parses a Mode 01 PID response and returns an updated [ObdLiveSnapshot], or null if invalid / `NO DATA`.
     */
    fun parseMode01Pid(
        pid: Int,
        rawResponse: String,
        current: ObdLiveSnapshot,
        nowMs: Long,
    ): ObdLiveSnapshot? {
        val bytes = extractMode01PayloadBytes(pid, rawResponse) ?: return null
        return when (pid) {
            0x01 -> {
                if (bytes.isEmpty()) return null
                val a = bytes[0]
                val milOn = (a and 0x80) != 0
                val count = a and 0x7F
                current.copy(
                    milOn = milOn,
                    ecuDtcCount = count,
                    lastUpdatedMs = nowMs,
                )
            }
            0x04 -> {
                val a = bytes.firstOrNull() ?: return null
                val pct = ((a * 100f) / 255f).coerceIn(0f, 100f)
                current.copy(engineLoadPct = pct, lastUpdatedMs = nowMs)
            }
            0x05 -> {
                val a = bytes.firstOrNull() ?: return null
                current.copy(coolantTempC = a - 40, lastUpdatedMs = nowMs)
            }
            0x0B -> {
                val a = bytes.firstOrNull() ?: return null
                current.copy(mapKpa = a, lastUpdatedMs = nowMs)
            }
            0x0C -> {
                if (bytes.size < 2) return null
                val rpm = (((bytes[0] * 256) + bytes[1]) / 4.0f).roundToInt().coerceIn(0, 16_000)
                current.copy(rpm = rpm, lastUpdatedMs = nowMs)
            }
            0x0D -> {
                val a = bytes.firstOrNull() ?: return null
                current.copy(
                    speedKmh = a.coerceIn(0, 300),
                    lastUpdatedMs = nowMs,
                    lastSpeedUpdatedMs = nowMs,
                )
            }
            0x0F -> {
                val a = bytes.firstOrNull() ?: return null
                current.copy(intakeTempC = a - 40, lastUpdatedMs = nowMs)
            }
            0x10 -> {
                if (bytes.size < 2) return null
                val maf = ((bytes[0] * 256) + bytes[1]) / 100f
                current.copy(mafGramsPerSec = maf, lastUpdatedMs = nowMs)
            }
            0x11 -> {
                val a = bytes.firstOrNull() ?: return null
                val pct = ((a * 100f) / 255f).coerceIn(0f, 100f)
                current.copy(throttlePct = pct, lastUpdatedMs = nowMs)
            }
            0x2F -> {
                val a = bytes.firstOrNull() ?: return null
                val pct = ((a * 100f) / 255f).coerceIn(0f, 100f)
                current.copy(fuelLevelPct = pct, lastUpdatedMs = nowMs)
            }
            0x42 -> {
                if (bytes.size < 2) return null
                val volts = ((bytes[0] * 256) + bytes[1]) / 1000f
                current.copy(voltageV = volts, lastUpdatedMs = nowMs)
            }
            0x46 -> {
                val a = bytes.firstOrNull() ?: return null
                current.copy(ambientTempC = a - 40, lastUpdatedMs = nowMs)
            }
            0x5B -> {
                val a = bytes.firstOrNull() ?: return null
                val pct = ((a * 100f) / 255f).coerceIn(0f, 100f)
                current.copy(hybridBatterySocPct = pct, lastUpdatedMs = nowMs)
            }
            0x5C -> {
                val a = bytes.firstOrNull() ?: return null
                current.copy(oilTempC = a - 40, lastUpdatedMs = nowMs)
            }
            0x5E -> {
                if (bytes.size < 2) return null
                val lph = ((bytes[0] * 256) + bytes[1]) / 20f
                current.copy(fuelRateLph = lph, lastUpdatedMs = nowMs)
            }
            else -> null
        }
    }

    fun parseAtRvVoltage(rawResponse: String): Float? {
        val match = Regex("""(\d{1,2}(?:[.,]\d{1,2})?)\s*V?""").find(rawResponse.uppercase(Locale.US))
            ?: return null
        val parsed = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return null
        return parsed.takeIf { it in 5.0f..36.0f }
    }

    /**
     * Parses Mode 03 stored diagnostic trouble codes (`43 ...`), including multi-line ISO-TP frames.
     */
    fun parseMode03Dtcs(rawResponse: String): List<ObdDtcCode> {
        if (isErrorResponse(rawResponse)) return emptyList()
        val lines = cleanResponseLines(rawResponse)
        if (lines.isEmpty()) return emptyList()

        // Reassemble multi-line ISO-TP (`0: 43 ...`, `1: ...`) or plain `43 ...` lines
        val payloadBytes = mutableListOf<Int>()
        var inIsoTp = false
        for (line in lines) {
            val frameColon = Regex("""^([0-9A-F]{1,2}):\s*(.+)$""").find(line)
            if (frameColon != null) {
                val seq = frameColon.groupValues[1]
                val hex = extractCleanHex(frameColon.groupValues[2])
                if (seq == "0" && hex.startsWith("43")) {
                    inIsoTp = true
                    val bytes = hexToByteList(hex.substring(2))
                    // ISO-TP CAN Mode 03 starts with byte count when length is odd or first byte is count?
                    // On CAN 11-bit/29-bit Mode 03: response is `43 <count> <A1> <B1> ...` whereas ISO 9141/14230 omits count (`43 <A1> <B1>`).
                    payloadBytes.addAll(stripOptionalCanDtcCountIfNeeded(bytes))
                    continue
                } else if (inIsoTp) {
                    payloadBytes.addAll(hexToByteList(hex))
                    continue
                }
            }

            val hex = extractCleanHex(line)
            if (hex.startsWith("43")) {
                val bytes = hexToByteList(hex.substring(2))
                payloadBytes.addAll(stripOptionalCanDtcCountIfNeeded(bytes))
            } else if (hex.length in 3..4 && hex.all { it in '0'..'9' || it in 'A'..'F' }) {
                // Skip ISO-TP total-byte-count header lines like "00A"
                continue
            }
        }

        val out = LinkedHashMap<String, ObdDtcCode>()
        var i = 0
        while (i + 1 < payloadBytes.size) {
            val a = payloadBytes[i]
            val b = payloadBytes[i + 1]
            i += 2
            if (a == 0 && b == 0) continue
            val dtc = decodeDtcPair(a, b)
            out.putIfAbsent(dtc.code, dtc)
        }
        return out.values.toList()
    }

    private fun stripOptionalCanDtcCountIfNeeded(bytes: List<Int>): List<Int> {
        if (bytes.size >= 3 && bytes.size % 2 == 1) {
            // SAE J1979 over ISO 15765-4 puts [numDtcs] right after 0x43 (so total remaining bytes is 1 + 2*N = odd, or padded to 6 bytes in single CAN frame)
            return bytes.drop(1)
        }
        return bytes
    }

    internal fun decodeDtcPair(a: Int, b: Int): ObdDtcCode {
        val (prefix, category) = when ((a ushr 6) and 0x03) {
            0 -> 'P' to ObdDtcCode.Category.POWERTRAIN
            1 -> 'C' to ObdDtcCode.Category.CHASSIS
            2 -> 'B' to ObdDtcCode.Category.BODY
            else -> 'U' to ObdDtcCode.Category.NETWORK
        }
        val d2 = ((a ushr 4) and 0x03).toString(16).uppercase(Locale.US)
        val d3 = (a and 0x0F).toString(16).uppercase(Locale.US)
        val d4 = ((b ushr 4) and 0x0F).toString(16).uppercase(Locale.US)
        val d5 = (b and 0x0F).toString(16).uppercase(Locale.US)
        return ObdDtcCode(code = "$prefix$d2$d3$d4$d5", category = category)
    }

    private fun extractCleanHex(line: String): String {
        val sb = StringBuilder(line.length)
        for (ch in line) {
            if (ch in '0'..'9' || ch in 'A'..'F') sb.append(ch)
        }
        return sb.toString()
    }

    private fun findHeaderIndex(hex: String, header: String): Int? {
        if (hex.startsWith(header)) return 0
        // If headers were enabled by adapter despite AT H0:
        // 11-bit CAN (7E8 03 -> offset 5, 07E8 03 -> offset 6), ISO 9141 (offset 6), 29-bit CAN (offset 10)
        val idx = hex.indexOf(header)
        if (idx in listOf(2, 4, 5, 6, 8, 10)) return idx
        return null
    }

    private fun hexToByteList(hex: String): List<Int> {
        val evenLen = hex.length and 1.inv()
        if (evenLen <= 0) return emptyList()
        val out = ArrayList<Int>(evenLen / 2)
        var i = 0
        while (i < evenLen) {
            val v = hex.substring(i, i + 2).toIntOrNull(16) ?: break
            out.add(v)
            i += 2
        }
        return out
    }
}
