package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.connection.ConnectionPolicy
import sh.hnet.comfychair.connection.WebSocketState

class BackgroundConnectionPolicyTest {

    @Test
    fun shouldProbeOnResumeOnlyForStaleConnectedSocket() {
        val now = 100_000L
        assertFalse(ConnectionPolicy.shouldProbeOnResume(WebSocketState.Disconnected, 0L, now))
        assertFalse(ConnectionPolicy.shouldProbeOnResume(WebSocketState.Connecting, 0L, now))
        assertFalse(ConnectionPolicy.shouldProbeOnResume(WebSocketState.Connected, now - 5_000L, now))
        assertFalse(ConnectionPolicy.shouldProbeOnResume(WebSocketState.Connected, now - 19_999L, now))
        assertTrue(ConnectionPolicy.shouldProbeOnResume(WebSocketState.Connected, now - 20_000L, now))
        assertTrue(ConnectionPolicy.shouldProbeOnResume(WebSocketState.Connected, 0L, now))
    }

    @Test
    fun silentReconnectScheduleHasThreeGentleAttempts() {
        assertEquals(0L, ConnectionPolicy.silentReconnectDelayMs(0))
        assertEquals(1_000L, ConnectionPolicy.silentReconnectDelayMs(1))
        assertEquals(3_000L, ConnectionPolicy.silentReconnectDelayMs(2))
        assertNull(ConnectionPolicy.silentReconnectDelayMs(3))
    }

    @Test
    fun replacedOrClosedSocketsStopCounting() {
        val attempts = ConnectionPolicy.SocketAttempts()
        val first = attempts.next()
        assertTrue(attempts.accepts(first))

        // A new socket retires the one before it: its late "failed" must not read as a fresh drop
        val second = attempts.next()
        assertFalse(attempts.accepts(first))
        assertTrue(attempts.accepts(second))

        // Closing on purpose retires the live socket as well (disconnect, close before reopening)
        val third = attempts.next()
        assertFalse(attempts.accepts(second))
        assertTrue(attempts.accepts(third))
    }

    @Test
    fun watchBackoffEscalatesWithoutStopping() {
        assertEquals(ConnectionPolicy.WATCH_TICK_NORMAL_MS, ConnectionPolicy.watchBackoffMs(0))
        assertEquals(ConnectionPolicy.WATCH_TICK_NORMAL_MS, ConnectionPolicy.watchBackoffMs(3))
        assertEquals(ConnectionPolicy.WATCH_TICK_BACKOFF_1_MS, ConnectionPolicy.watchBackoffMs(4))
        assertEquals(ConnectionPolicy.WATCH_TICK_BACKOFF_1_MS, ConnectionPolicy.watchBackoffMs(7))
        assertEquals(ConnectionPolicy.WATCH_TICK_BACKOFF_2_MS, ConnectionPolicy.watchBackoffMs(8))
        assertEquals(ConnectionPolicy.WATCH_TICK_BACKOFF_2_MS, ConnectionPolicy.watchBackoffMs(100))
    }
}
