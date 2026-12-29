package sh.hnet.comfychair.workflow

/**
 * Decides what to do with a recorded H3 submission that still says it is waiting.
 *
 * The background watch counts "own queue jobs + waiting H3 records" for its notification.
 * Records that belong to another server, or that are neither on the server's queue nor in
 * its history any more, used to be counted as running tasks (one image job showed as three)
 * and stayed in the ledger forever. Kept as pure rules so this can be unit-tested.
 */
enum class PendingVerdict {
    /** Still on this server's queue (or too fresh to ask): counts as a running task. */
    LIVE,

    /** Server history has it: drop the record, it will never need checking again. */
    FINISHED,

    /** Belongs to another server, or vanished from queue and history: drop the record. */
    DROP
}

object H3PendingPolicy {

    /** Just after submitting, /queue may not list the job yet; don't call it vanished this soon. */
    const val FRESH_GRACE_MS = 30_000L

    /**
     * @param endpoint The server this app is connected to right now.
     * @param queuedIds Prompt ids on that server's queue (running + pending), or null when the
     *   queue could not be read (offline, timeout): an unknown queue must not mark records dead.
     * @param inHistory Whether `endpoint`'s history already has this prompt (finished or failed).
     */
    fun verdict(
        job: PendingJobStore.PendingJob,
        endpoint: String,
        queuedIds: Set<String>?,
        inHistory: Boolean,
        now: Long,
        currentServerId: String = ""
    ): PendingVerdict {
        if (job.serverId.isNotEmpty() && job.serverId != endpoint && job.serverId != currentServerId) {
            return PendingVerdict.DROP
        }
        if (inHistory) return PendingVerdict.FINISHED
        val age = now - job.submittedAt
        if (job.submittedAt > 0 && age in 0..FRESH_GRACE_MS) return PendingVerdict.LIVE
        if (queuedIds == null) return PendingVerdict.LIVE
        return if (job.promptId in queuedIds) PendingVerdict.LIVE else PendingVerdict.DROP
    }

    /**
     * How many tasks the progress notification should mention.
     *
     * Only the in-memory own-queue jobs plus H3 records verified as live on this server count:
     * a record that is about to be dropped must not be shown as a running task.
     */
    fun runningCount(ownQueueCount: Int, liveH3Count: Int): Int =
        ownQueueCount.coerceAtLeast(0) + liveH3Count.coerceAtLeast(0)
}
