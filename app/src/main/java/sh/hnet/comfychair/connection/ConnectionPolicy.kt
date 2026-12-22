package sh.hnet.comfychair.connection

/**
 * Pure rules of the connection state machine, kept apart from [ConnectionManager] so they can be unit-tested:
 * the state a dropped socket leaves behind, the reconnect budget, and when a `status` message calls for a `/queue` poll.
 */
object ConnectionPolicy {

    const val MAX_RECONNECT_ATTEMPTS = 8

    /** A running job's status messages arrive every second; a stale-queue check is worth an HTTP call at most this often. */
    const val STALE_QUEUE_POLL_INTERVAL_MS = 5_000L

    /** If no WebSocket traffic arrived within this window when returning to foreground, probe the socket instead of trusting Connected. */
    const val RESUME_STALE_THRESHOLD_MS = 20_000L

    /** Gentle retry schedule for silent resume/network-recovery reconnects: immediate, +1s, +3s. */
    val SILENT_RECONNECT_DELAYS_MS: List<Long> = listOf(0L, 1_000L, 3_000L)

    /** Background watch polling cadence: 5s normally, backing off to 15s and 30s during outages instead of giving up permanently. */
    const val WATCH_TICK_NORMAL_MS = 5_000L
    const val WATCH_TICK_BACKOFF_1_MS = 15_000L
    const val WATCH_TICK_BACKOFF_2_MS = 30_000L

    /**
     * Whether a foreground resume should actively probe a WebSocket that still claims Connected.
     * Android can freeze/drop sockets in the background without delivering onFailure immediately.
     */
    fun shouldProbeOnResume(
        state: WebSocketState,
        lastActivityElapsedMs: Long,
        nowElapsedMs: Long
    ): Boolean {
        if (state !is WebSocketState.Connected) return false
        if (lastActivityElapsedMs <= 0L) return true
        return (nowElapsedMs - lastActivityElapsedMs) >= RESUME_STALE_THRESHOLD_MS
    }

    /** Returns the delay before silent reconnect attempt [attemptIndex] (0-based), or null when retries are exhausted. */
    fun silentReconnectDelayMs(attemptIndex: Int): Long? =
        SILENT_RECONNECT_DELAYS_MS.getOrNull(attemptIndex)

    /** Delay before the next background watch tick based on consecutive failed ticks. Never stops permanently while tasks remain live. */
    fun watchBackoffMs(consecutiveFailures: Int): Long = when {
        consecutiveFailures <= 3 -> WATCH_TICK_NORMAL_MS
        consecutiveFailures <= 7 -> WATCH_TICK_BACKOFF_1_MS
        else -> WATCH_TICK_BACKOFF_2_MS
    }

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
     * Bookkeeping for "which socket may still report back".
     *
     * Every open, and every deliberate close or replacement, takes the next stamp; callbacks carry the stamp of the
     * socket that produced them. A socket we closed on purpose still calls back with "failed", and taking that for a
     * fresh drop is what made the connection lost dialog flash every two seconds: the retry it scheduled then closed
     * the socket that had just connected, which reported failed again, and so on.
     */
    class SocketAttempts {
        @Volatile
        private var current = 0L

        /** Retires the sockets opened so far and returns the stamp for the one being opened now. */
        fun next(): Long {
            current += 1
            return current
        }

        /** True only for the socket that is still the live one. */
        fun accepts(stamp: Long): Boolean = stamp == current
    }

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
