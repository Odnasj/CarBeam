package dev.caraalink.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChunkedWriteQueueTest {

    @Test
    fun `clearUnsentWrites drops queued whole frames without truncating active frame chunks`() {
        val q = AdbTransport.ChunkedWriteQueue()
        val firstFrame = ByteArray(10) { i -> (i + 1).toByte() }
        val staleSecondFrame = ByteArray(6) { i -> (100 + i).toByte() }
        val freshKeyFrame = ByteArray(5) { i -> (200 + i).toByte() }

        q.enqueue(firstFrame)
        q.enqueue(staleSecondFrame)

        // Start sending firstFrame in 4-byte chunks -> consumes bytes [1, 2, 3, 4]
        val c1 = q.pollNextChunk(maxData = 4)!!
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), c1)

        // Flushing backlog must drop staleSecondFrame, NEVER the rest of firstFrame
        q.clearUnsentWrites()
        q.enqueue(freshKeyFrame)

        val c2 = q.pollNextChunk(maxData = 4)!!
        val c3 = q.pollNextChunk(maxData = 4)!!
        assertArrayEquals(byteArrayOf(5, 6, 7, 8), c2)
        assertArrayEquals(byteArrayOf(9, 10), c3)

        // After firstFrame completes cleanly on the wire, freshKeyFrame begins intact
        val k1 = q.pollNextChunk(maxData = 4)!!
        val k2 = q.pollNextChunk(maxData = 4)!!
        assertArrayEquals(byteArrayOf(200.toByte(), 201.toByte(), 202.toByte(), 203.toByte()), k1)
        assertArrayEquals(byteArrayOf(204.toByte()), k2)
        assertNull(q.pollNextChunk(maxData = 4))
    }
}
