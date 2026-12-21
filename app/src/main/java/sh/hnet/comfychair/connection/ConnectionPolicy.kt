package sh.hnet.comfychair.connection

/**
 * Pure rules of the connection state machine, kept apart from [ConnectionManager] so they can be unit-tested:
 * the state a dropped socket leaves behind, the reconnect budget, and when a `status` message calls for a `/queue` poll.
 */
object ConnectionPolicy {

    const val MAX_RECONNECT_ATTEMPTS = 8

    /** A running job's status messages arrive every second; a stale-queue check is worth an HTTP call at most this often. */
    const val STALE_QUEUE_POLL_INTERVAL_MS = 5_000L

    /**
     * State to publish the moment the live socket fails. Never [WebSocketState.Connecting]: a socket that is gone but
     * still looks like it is connecting blocks openWebSocket(), ensureWebSocket() and attemptSilentReconnect().
     */
    fun stateOnWebSocketFailure(reason: String?): WebSocketState =
        WebSocketState.Failed(reason = reason, failureType = ConnectionFailure.NETWORK)

    /** State to publish when the socket closes (cleanly or not), before any reconnect is scheduled. */
    fun stateOnWebSocketClosed(code: Int): WebSocketState = WebSocketState.Disconnected

    /**
     * State to keep when scheduleReconnect() skips because a manual connect/reconnect owns the connection. A leftover
     * Connecting is downgraded to Disconnected so the next openWebSocket()/ensureWebSocket()/silent reconnect can
     * start again instead of being locked out.
     */
    fun stateWhenReconnectSkipped(current: WebSocketState): WebSocketState =
        if (current is WebSocketState.Connecting) WebSocketState.Disconnected else current

    /** A fresh connect() or a cleared logout flag gives the next drop the full retry budget again. */
    fun attemptsAfterConnect(current: Int): Int = 0

    /** Logout parks the budget at its limit so no auto-reconnect follows. */
    fun attemptsAfterLogout(): Int = MAX_RECONNECT_ATTEMPTS

    fun canReconnect(attempts: Int): Boolean = attempts < MAX_RECONNECT_ATTEMPTS

    /**
     * Whether a WebSocket `status` message should trigger an HTTP /queue poll because more of our jobs are tracked
     * than the server queue holds.
     *
     * ComfyUI reports `exec_info.queue_remaining` as `PromptQueue.get_tasks_remaining()` =
     * `len(queue) + len(currently_running)`, i.e. pending **plus** executing. [QueueState.ownActiveJobCount] counts
     * exactly our PENDING + EXECUTING jobs, so the two counts are comparable; polling is throttled so a running job
     * doesn't turn into one HTTP `/queue` per status message: immediately when `queue_remaining` changes, otherwise
     * at most once per [STALE_QUEUE_POLL_INTERVAL_MS].
     */
    fun shouldPollQueueOnStatus(
        ownActiveJobCount: Int,
        queueRemaining: Int,
        previousQueueRemaining: Int?,
        elapsedSinceLastPollMs: Long?
    ): Boolean {
        if (ownActiveJobCount <= queueRemaining) return false
        if (previousQueueRemaining == null || queueRemaining != previousQueueRemaining) return true
        return elapsedSinceLastPollMs == null || elapsedSinceLastPollMs >= STALE_QUEUE_POLL_INTERVAL_MS
    }
}
