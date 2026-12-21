package sh.hnet.comfychair.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Items 13, 25 and 26: pure connection-state, retry-budget and stale-queue-poll rules. */
class ConnectionPolicyTest {

    @Test
    fun aFailedSocketNeverStaysConnecting() {
        val state = ConnectionPolicy.stateOnWebSocketFailure("reset")
        assertTrue(state is WebSocketState.Failed)
        assertFalse(state is WebSocketState.Connecting)
        assertFalse(ConnectionPolicy.stateOnWebSocketClosed(1006) is WebSocketState.Connecting)
        assertTrue(ConnectionPolicy.stateOnWebSocketClosed(1000) is WebSocketState.Disconnected)
    }

    @Test
    fun skippingAutoReconnectDowngradesStaleConnecting() {
        assertEquals(
            WebSocketState.Disconnected,
            ConnectionPolicy.stateWhenReconnectSkipped(WebSocketState.Connecting)
        )
        // Other states are kept as they are
        val failed = WebSocketState.Failed("x", ConnectionFailure.NETWORK)
        assertEquals(failed, ConnectionPolicy.stateWhenReconnectSkipped(failed))
    }

    @Test
    fun aFreshConnectOrClearedLogoutRestoresTheRetryBudget() {
        assertEquals(0, ConnectionPolicy.attemptsAfterConnect(ConnectionPolicy.MAX_RECONNECT_ATTEMPTS))
        val afterLogout = ConnectionPolicy.attemptsAfterLogout()
        assertFalse(ConnectionPolicy.canReconnect(afterLogout))
        // clearLogoutFlag() / connect() run the same reset rule before the first drop
        val afterLogin = ConnectionPolicy.attemptsAfterConnect(afterLogout)
        assertTrue(ConnectionPolicy.canReconnect(afterLogin))
    }

    @Test
    fun noQueuePollWhenOurActiveJobsFitTheServerQueue() {
        assertFalse(ConnectionPolicy.shouldPollQueueOnStatus(1, 1, null, null))
        assertFalse(ConnectionPolicy.shouldPollQueueOnStatus(2, 3, 3, null))
    }

    @Test
    fun queueMismatchPollsOnceThenThrottles() {
        // ComfyUI's queue_remaining counts pending + running; our active count is pending + executing
        assertTrue("first mismatch is checked", ConnectionPolicy.shouldPollQueueOnStatus(1, 0, null, null))
        assertFalse(
            "next status message a second later must not poll again",
            ConnectionPolicy.shouldPollQueueOnStatus(1, 0, 0, 950L)
        )
        assertTrue(
            "after the interval another check is allowed",
            ConnectionPolicy.shouldPollQueueOnStatus(1, 0, 0, ConnectionPolicy.STALE_QUEUE_POLL_INTERVAL_MS)
        )
    }

    @Test
    fun changedQueueRemainingChecksImmediately() {
        // queue_remaining changed since the last status: no need to wait for the interval
        assertTrue(ConnectionPolicy.shouldPollQueueOnStatus(2, 1, 2, 100L))
        // never polled before (elapsed unknown): the first mismatch is checked
        assertTrue(ConnectionPolicy.shouldPollQueueOnStatus(1, 0, 0, null))
    }
}
