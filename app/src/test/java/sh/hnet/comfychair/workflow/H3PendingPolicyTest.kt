package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 0.10.1: the progress notification counted stale H3 records as running tasks
 * (one image job showed as three). These rules decide what may still count.
 */
class H3PendingPolicyTest {

    private val server = "http://192.168.1.10:8188"
    private val now = 1_800_000_000_000L

    private fun job(id: String, at: Long, serverId: String = server) =
        PendingJobStore.PendingJob(id, serverId, "H3 文生视频", at, "QUEUED")

    @Test
    fun `a record from another server is dropped and never counted`() {
        val old = job("p1", now - 600_000, serverId = "http://192.168.1.99:8188")
        assertEquals(
            PendingVerdict.DROP,
            H3PendingPolicy.verdict(old, server, queuedIds = setOf("p1"), inHistory = false, now = now)
        )
        // even a very fresh one that claims another server must not be counted
        val fresh = job("p2", now - 1_000, serverId = "http://192.168.1.99:8188")
        assertEquals(
            PendingVerdict.DROP,
            H3PendingPolicy.verdict(fresh, server, queuedIds = setOf("p2"), inHistory = false, now = now)
        )
    }

    @Test
    fun `a record found in the server history is finished`() {
        assertEquals(
            PendingVerdict.FINISHED,
            H3PendingPolicy.verdict(job("p1", now - 60_000), server, emptySet(), inHistory = true, now = now)
        )
    }

    @Test
    fun `a fresh submission counts even before the queue lists it`() {
        val fresh = job("p1", now - 5_000)
        assertEquals(
            PendingVerdict.LIVE,
            H3PendingPolicy.verdict(fresh, server, queuedIds = emptySet(), inHistory = false, now = now)
        )
    }

    @Test
    fun `an old record still on the queue counts as running`() {
        assertEquals(
            PendingVerdict.LIVE,
            H3PendingPolicy.verdict(job("p1", now - 120_000), server, setOf("p1", "p2"), false, now)
        )
    }

    @Test
    fun `an unreadable queue never marks records dead`() {
        assertEquals(
            PendingVerdict.LIVE,
            H3PendingPolicy.verdict(job("p1", now - 120_000), server, queuedIds = null, inHistory = false, now = now)
        )
    }

    @Test
    fun `a stale record gone from queue and history is dropped`() {
        assertEquals(
            PendingVerdict.DROP,
            H3PendingPolicy.verdict(job("p1", now - 120_000), server, queuedIds = emptySet(), inHistory = false, now = now)
        )
    }

    @Test
    fun `a record without a server id is checked against the current server`() {
        val noServer = job("p1", now - 120_000, serverId = "")
        assertEquals(PendingVerdict.LIVE, H3PendingPolicy.verdict(noServer, server, setOf("p1"), false, now))
        assertEquals(PendingVerdict.DROP, H3PendingPolicy.verdict(noServer, server, emptySet(), false, now))
    }

    @Test
    fun `only genuine tasks are counted`() {
        assertEquals(1, H3PendingPolicy.runningCount(ownQueueCount = 1, liveH3Count = 0))
        assertEquals(3, H3PendingPolicy.runningCount(ownQueueCount = 1, liveH3Count = 2))
        assertEquals(0, H3PendingPolicy.runningCount(ownQueueCount = 0, liveH3Count = 0))
        assertEquals(0, H3PendingPolicy.runningCount(ownQueueCount = -1, liveH3Count = 0))
    }
}
