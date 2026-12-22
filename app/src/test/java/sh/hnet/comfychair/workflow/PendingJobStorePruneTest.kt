package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Test

/** The local "still waiting" ledger must not grow forever: finished and stale rows go on the next save. */
class PendingJobStorePruneTest {

    private fun job(id: String, state: String, at: Long) =
        PendingJobStore.PendingJob(id, "srv", "H3", at, state)

    @Test
    fun `keeps only live recent jobs and the job being saved`() {
        val now = 1_800_000_000_000L
        val day = 24L * 3600 * 1000
        val jobs = listOf(
            job("done", "COMPLETED", now - day),
            job("failed", "FAILED", now - day),
            job("live", "RUNNING", now - day),
            job("stale", "QUEUED", now - 8 * day),
            job("fresh", "QUEUED", now - 1000),
        )

        val kept = PendingJobStore.prune(jobs, now, keepId = "done").map { it.promptId }.sorted()

        assertEquals(listOf("done", "fresh", "live"), kept)
    }

    @Test
    fun `nothing being saved still removes every finished row`() {
        val now = 1_800_000_000_000L
        val jobs = listOf(
            job("done", "COMPLETED", now),
            job("failed", "FAILED", now),
        )

        assertEquals(emptyList<PendingJobStore.PendingJob>(), PendingJobStore.prune(jobs, now))
    }
}
