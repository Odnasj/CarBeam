package dev.caraalink.connection

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ConnectionStateHolderTest {

    @Test
    fun addListenerDeduplicatesSameInstanceAndUnsubscribesCleanly() {
        val calls = AtomicInteger(0)
        val listener: (ConnectionSnapshot) -> Unit = { calls.incrementAndGet() }

        try {
            ConnectionStateHolder.addListener(listener)
            ConnectionStateHolder.addListener(listener)

            ConnectionStateHolder.update { it.copy(bytesRead = it.bytesRead + 1L) }
            assertEquals(1, calls.get())

            ConnectionStateHolder.removeListener(listener)
            ConnectionStateHolder.update { it.copy(bytesRead = it.bytesRead + 1L) }
            assertEquals(1, calls.get())
        } finally {
            ConnectionStateHolder.removeListener(listener)
            ConnectionStateHolder.update { ConnectionSnapshot() }
        }
    }
}
