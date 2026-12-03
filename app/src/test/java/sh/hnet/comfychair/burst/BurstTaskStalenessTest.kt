package sh.hnet.comfychair.burst

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot

/**
 * 「多久没对上号」与「从来没对上过」是两件事。
 *
 * 混在一起时，队列抽屉会拿 0 去减当前时间，得出「29938428 分钟前最后一次对上号」——
 * 一个从没读过服务器的任务，被说成有「最后一次」，而且那个数字是 1970 年的。
 */
class BurstTaskStalenessTest {

    private val now = 1_796_000_000_000L

    private fun task(status: String, lastSyncAt: Long) = BurstTaskSnapshot(
        id = "c-1",
        name = "深夜",
        projectId = "p-1",
        status = status,
        lastSyncAt = lastSyncAt
    )

    @Test
    fun `a task never read from the server is unsynced rather than stale`() {
        val fresh = task("running", 0L)
        assertTrue(fresh.neverSynced())
        // 关键：不能再算成 stale，否则界面上那句「N 分钟前」是拿 1970 年减出来的。
        assertFalse(fresh.isStale(now))
    }

    @Test
    fun `a task read a moment ago is neither unsynced nor stale`() {
        val read = task("running", now - 5_000L)
        assertFalse(read.neverSynced())
        assertFalse(read.isStale(now))
    }

    @Test
    fun `a task read within the grace window stays live`() {
        // 四十秒以内是八轮读数：一次超时加一次慢读，不该就把屏幕上那条标成说不清。
        val read = task("running", now - 39_000L)
        assertFalse(read.isStale(now))
    }

    @Test
    fun `a task read long ago is stale`() {
        val read = task("running", now - 41_000L)
        assertTrue(read.isStale(now))
        assertFalse(read.neverSynced())
    }

    @Test
    fun `a finished task is never stale however old the reading`() {
        // 终态本来就不会再变，旧不旧无关紧要；把它标成「状态未知」只会让人以为还要等。
        val done = task("completed", now - 86_400_000L)
        assertFalse(done.isStale(now))
    }

    @Test
    fun `the mid-flight states count as live for the queue row`() {
        // 按过暂停或停止、服务器还没认账的那几秒，这条仍要在队列里露面。
        listOf("pausing", "stopping", "submitting").forEach { status ->
            assertTrue("$status should be live", status in BurstTaskSnapshot.LIVE_STATUSES)
        }
    }
}
