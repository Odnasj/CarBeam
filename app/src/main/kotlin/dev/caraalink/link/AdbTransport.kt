package dev.caraalink.link

import android.os.Process
import android.util.Log
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.usb.UsbAccessoryConnection
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Device side of the ADB-over-AOA link the head unit speaks. Wire behaviour
 * matches what was confirmed from CarbitLink's libjadbd (claude/roadmap.md):
 * a 24-byte zero write before reading, jadbd's exact CNXN reply, and header
 * and payload sent as separate writes. Streams follow the public ADB spec:
 * OPEN -> OKAY(local, remote), WRTE needs an OKAY before the next WRTE.
 */
class AdbTransport(
    private val conn: UsbAccessoryConnection,
    private val logger: DiagnosticLogger,
    private val handlerFor: (service: String) -> StreamHandler?,
    private val onClosed: (reason: String) -> Unit,
) : CarTransport {

    interface StreamHandler {
        fun onOpen(stream: MirrorStream) {}
        fun onData(stream: MirrorStream, data: ByteArray)
        fun onClose(stream: MirrorStream) {}
    }

    /**
     * Tracks whole writes separately from chunks of the currently-in-flight write so
     * [clearBacklog] never drops the trailing chunks of a frame whose leading bytes
     * (including its 4-byte MirrorDataChannel length prefix) were already transmitted.
     */
    internal class ChunkedWriteQueue {
        private val pendingWrites = ArrayDeque<Queued>()
        private val activeChunks = ArrayDeque<ByteArray>()

        @Synchronized
        fun enqueue(data: ByteArray) {
            if (data.isEmpty()) return
            pendingWrites.add(Queued(data))
        }

        @Synchronized
        fun pollNextChunk(maxData: Int): ByteArray? {
            if (activeChunks.isEmpty()) {
                val next = pendingWrites.poll()?.bytes ?: return null
                var off = 0
                val chunkLimit = maxData.coerceAtLeast(1)
                while (off < next.size) {
                    val n = minOf(chunkLimit, next.size - off)
                    activeChunks.add(next.copyOfRange(off, off + n))
                    off += n
                }
            }
            return activeChunks.poll()
        }

        @Synchronized
        fun backlogAgeMs(): Long = pendingWrites.peek()?.ageMs() ?: 0L

        @Synchronized
        fun clearUnsentWrites() {
            pendingWrites.clear()
        }
    }

    inner class Stream(override val localId: Int, val remoteId: Int, val service: String, val handler: StreamHandler) : MirrorStream {
        private val writeQueue = ChunkedWriteQueue()
        private var canSend = true
        @Volatile override var closed = false
            private set

        /** Queues [data] as an atomic message; [pump] splits into [maxData] chunks one WRTE per OKAY. */
        override fun write(data: ByteArray) {
            if (closed || data.isEmpty()) return
            writeQueue.enqueue(data)
            pump()
        }

        override fun backlogAgeMs(): Long = writeQueue.backlogAgeMs()

        override fun clearBacklog() = writeQueue.clearUnsentWrites()

        internal fun onRemoteOkay() {
            synchronized(this) { canSend = true }
            pump()
        }

        private fun pump() {
            val chunk = synchronized(this) {
                if (!canSend || closed) return
                val c = writeQueue.pollNextChunk(maxData) ?: return
                canSend = false
                c
            }
            sendPacket(CMD_WRTE, localId, remoteId, chunk)
        }

        fun close() {
            if (closed) return
            closed = true
            sendPacket(CMD_CLSE, localId, remoteId, EMPTY)
            streams.remove(localId)
            handler.onClose(this)
        }

        internal fun closedByRemote() {
            if (closed) return
            closed = true
            streams.remove(localId)
            handler.onClose(this)
        }
    }

    private val running = AtomicBoolean(false)
    private val streams = ConcurrentHashMap<Int, Stream>()
    private val nextLocalId = AtomicInteger(1)
    private val writeLock = Any()
    private val totalBytesRead = AtomicLong(0L)
    private val totalBytesWritten = AtomicLong(0L)
    @Volatile private var lastCounterPublishMs = 0L
    @Volatile private var maxData = 4096
    @Volatile private var cnxnReceived = false
    private var readThread: Thread? = null
    private var watchdogThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        readThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            // One reversible experiment, not a confirmed fix (chatgpt-status.md
            // "External repo review for the EIO lead"): BLECarbitlink's own
            // protocol notes cite the *exact* EIO signature we keep hitting --
            // "a redundant set_configuration() on an already-configured
            // accessory makes the FIRST bulk write fail with EIO" -- from their
            // Linux host-side emulator, not proven against the real
            // CarbitLink dongle. A short settle delay before our own first
            // write can't fix a cause on CarbitLink's side, but if their host
            // stack is still finishing USB enumeration/configuration right as
            // we reopen (most likely right after our own reconnect retry),
            // writing the zero kick immediately is the worst possible timing
            // to land in that window. Cheap and reversible; revert if it
            // makes no measurable difference to EIO frequency.
            try {
                Thread.sleep(300)
            } catch (_: InterruptedException) {
                return@Thread // stop() interrupted the settle delay and already closed the transport.
            }
            // Confirmed real (owner-captured log, 2026-11-09): when the
            // accessory has already vanished (physical USB-C disconnect at
            // the port level, not an app-layer issue), every one of
            // sendZeroKick()'s 50 attempts fails and it used to just return
            // silently -- readLoop() then entered anyway and blocked forever
            // on conn.input.read(), a plain FileInputStream over the raw fd
            // with no read timeout. That dead thread never called stop(),
            // so scheduleTransportReconnect() never ran again and the only
            // way out was force-quitting the app. Skip readLoop() entirely
            // when the handshake write itself never got through.
            if (sendZeroKick()) {
                startCnxnWatchdog()
                readLoop()
            } else {
                // Phrasing matches UsbLinkForegroundService.isTransportIoFailure()
                // so this is treated as a retryable transport failure, not a
                // clean close -- otherwise this path would stop the service
                // outright instead of trying to reconnect.
                stop("write failed: device not responding after zero kick retries")
            }
        }, "AdbTransport").also { it.start() }
    }

    override fun stop(reason: String) {
        if (!running.compareAndSet(true, false)) return
        watchdogThread?.interrupt()
        watchdogThread = null
        streams.values.toList().forEach { it.closedByRemote() }
        conn.close()
        readThread?.interrupt()
        logger.log("Transport stopped: $reason")
        publishByteCounters(force = true)
        onClosed(reason)
    }

    /** Returns false if every attempt failed -- caller must not enter [readLoop] on that fd. */
    private fun sendZeroKick(): Boolean {
        repeat(50) { attempt ->
            try {
                synchronized(writeLock) { conn.output.write(ByteArray(24)); conn.output.flush() }
                totalBytesWritten.addAndGet(24L)
                publishByteCounters(force = true)
                logger.log("zero kick sent (attempt ${attempt + 1}), waiting for CNXN")
                return true
            } catch (e: IOException) {
                logger.log("zero kick attempt ${attempt + 1} failed: ${e.message}")
                try { Thread.sleep(20) } catch (_: InterruptedException) { return false } // stopped mid-retry
            }
        }
        return false
    }

    private fun startCnxnWatchdog() {
        watchdogThread?.interrupt()
        watchdogThread = Thread({
            try {
                for (delayMs in CNXN_RETRY_DELAYS_MS) {
                    Thread.sleep(delayMs)
                    if (!running.get() || cnxnReceived) return@Thread
                    logger.log("CNXN not received yet -- sending retry zero kick")
                    try {
                        synchronized(writeLock) {
                            conn.output.write(ByteArray(24))
                            conn.output.flush()
                        }
                    } catch (e: IOException) {
                        stop("write failed: ${e.message ?: "io error"}")
                        return@Thread
                    }
                }
                Thread.sleep(CNXN_FINAL_WAIT_MS)
                if (running.get() && !cnxnReceived) {
                    stop("watchdog: no CNXN from head unit after ${CNXN_TOTAL_TIMEOUT_MS / 1000}s")
                }
            } catch (_: InterruptedException) {
            }
        }, "AdbTransport-watchdog").also {
            it.isDaemon = true
            it.start()
        }
    }

    private fun readLoop() {
        // 16 KB = the accessory driver's bulk buffer; the probe that worked live used this size.
        val buffer = ByteArray(16 * 1024)
        var pending = ByteArray(0)
        var reason = "read failed: end of stream"
        try {
            while (running.get()) {
                val n = conn.input.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                totalBytesRead.addAndGet(n.toLong())
                publishByteCounters(force = false)
                pending += buffer.copyOfRange(0, n)
                var offset = 0
                while (offset + 24 <= pending.size) {
                    if (!headerValid(pending, offset)) {
                        offset++
                        continue
                    }
                    val hb = ByteBuffer.wrap(pending, offset, 24).order(ByteOrder.LITTLE_ENDIAN)
                    val len = hb.getInt(offset + 12)
                    if (!isPayloadLengthValid(len)) {
                        // Corrupted or accidental magic match: advance past header byte to resync.
                        offset++
                        continue
                    }
                    if (pending.size - offset < 24 + len) break
                    val payload = pending.copyOfRange(offset + 24, offset + 24 + len)
                    handlePacket(hb.getInt(offset), hb.getInt(offset + 4), hb.getInt(offset + 8), payload)
                    offset += 24 + len
                }
                if (offset > 0) {
                    pending = if (offset >= pending.size) EMPTY else pending.copyOfRange(offset, pending.size)
                }
            }
        } catch (e: IOException) {
            reason = formatReadFailure(e)
        } catch (e: Exception) {
            Log.e(TAG, "readLoop crashed", e)
            reason = "read failed: crash ${e.message}"
        }
        stop(reason)
    }

    private fun handlePacket(cmd: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        when (cmd) {
            CMD_CNXN -> {
                cnxnReceived = true
                watchdogThread?.interrupt()
                watchdogThread = null
                // Values per libjadbd TransportBase::handleConn (claude/roadmap.md).
                val isNew = (arg0 == VERSION || arg0 == VERSION_SKIP_CHECKSUM) && arg1 != 0x1000
                maxData = negotiateMaxData(arg0, arg1)
                logger.log("CNXN from head unit v=0x${Integer.toHexString(arg0)} maxdata=$arg1 '${ascii(payload)}'")
                // Old streams belong to the previous connection.
                streams.values.toList().forEach { it.closedByRemote() }
                sendPacket(CMD_CNXN, if (isNew) VERSION_SKIP_CHECKSUM else VERSION, maxData, BANNER)
            }
            CMD_OPEN -> {
                val service = ascii(payload).trimEnd('\u0000')
                val handler = handlerFor(service)
                if (handler == null) {
                    logger.log("OPEN '$service' remote=$arg0 -> refused")
                    sendPacket(CMD_CLSE, 0, arg0, EMPTY)
                    return
                }
                val stream = Stream(nextLocalId.getAndIncrement(), arg0, service, handler)
                streams[stream.localId] = stream
                logger.log("OPEN '$service' remote=$arg0 -> local=${stream.localId}")
                sendPacket(CMD_OKAY, stream.localId, arg0, EMPTY)
                handler.onOpen(stream)
            }
            CMD_WRTE -> {
                val stream = streams[arg1]
                if (stream == null) {
                    sendPacket(CMD_CLSE, 0, arg0, EMPTY)
                    return
                }
                sendPacket(CMD_OKAY, stream.localId, stream.remoteId, EMPTY)
                try {
                    stream.handler.onData(stream, payload)
                } catch (e: Exception) {
                    Log.e(TAG, "handler for ${stream.service} threw", e)
                    logger.log("handler ${stream.service} threw: $e")
                }
            }
            CMD_OKAY -> streams[arg1]?.onRemoteOkay()
            CMD_CLSE -> {
                val stream = streams[arg1]
                if (stream != null) {
                    logger.log("CLSE '${stream.service}' local=${stream.localId}")
                    stream.closedByRemote()
                }
            }
            else -> logger.log("unhandled ADB cmd 0x${Integer.toHexString(cmd)}")
        }
    }

    private fun sendPacket(cmd: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(cmd).putInt(arg0).putInt(arg1).putInt(payload.size)
            .putInt(payload.sumOf { it.toInt() and 0xFF })
            .putInt(cmd xor -1).array()
        try {
            synchronized(writeLock) {
                conn.output.write(header)
                if (payload.isNotEmpty()) conn.output.write(payload)
                conn.output.flush()
            }
            totalBytesWritten.addAndGet((24 + payload.size).toLong())
            publishByteCounters(force = false)
        } catch (e: IOException) {
            logger.log("write failed: ${e.message}")
            if (running.get()) {
                Thread { stop("write failed: ${e.message}") }.start()
            }
        }
    }

    private fun publishByteCounters(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCounterPublishMs < 500L) return
        lastCounterPublishMs = now
        val read = totalBytesRead.get()
        val written = totalBytesWritten.get()
        ConnectionStateHolder.update { it.copy(bytesRead = read, bytesWritten = written) }
    }

    private fun headerValid(b: ByteArray, offset: Int = 0): Boolean {
        val bb = ByteBuffer.wrap(b, offset, 24).order(ByteOrder.LITTLE_ENDIAN)
        return bb.getInt(offset + 20) == bb.getInt(offset) xor -1
    }

    private fun ascii(b: ByteArray) = String(b, Charsets.US_ASCII)

    companion object {
        private const val TAG = "AdbTransport"
        private const val VERSION = 0x01000000
        private const val VERSION_SKIP_CHECKSUM = 0x01000001
        internal const val MAX_PAYLOAD_BYTES = 4 * 1024 * 1024
        private val CNXN_RETRY_DELAYS_MS = longArrayOf(3_000L, 3_000L)
        private const val CNXN_FINAL_WAIT_MS = 6_000L
        private const val CNXN_TOTAL_TIMEOUT_MS = 12_000L
        private val EMPTY = ByteArray(0)
        private val BANNER = "device::ro.product.name=jadbd".toByteArray(Charsets.US_ASCII)

        internal fun isPayloadLengthValid(len: Int): Boolean = len in 0..MAX_PAYLOAD_BYTES

        internal fun negotiateMaxData(version: Int, peerMaxData: Int): Int {
            val isNew = (version == VERSION || version == VERSION_SKIP_CHECKSUM) && peerMaxData != 0x1000
            return if (isNew && peerMaxData > 0) peerMaxData.coerceIn(512, MAX_PAYLOAD_BYTES) else 4096
        }

        internal fun formatReadFailure(e: IOException?): String =
            "read failed: ${e?.message?.takeIf { it.isNotBlank() } ?: "io error"}"

        private fun cmd(s: String) = s[0].code or (s[1].code shl 8) or (s[2].code shl 16) or (s[3].code shl 24)
        val CMD_CNXN = cmd("CNXN")
        val CMD_OPEN = cmd("OPEN")
        val CMD_OKAY = cmd("OKAY")
        val CMD_CLSE = cmd("CLSE")
        val CMD_WRTE = cmd("WRTE")
    }
}
