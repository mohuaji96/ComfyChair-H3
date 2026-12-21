package sh.hnet.comfychair.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.viewmodel.GalleryItem

/**
 * 删除撤销到期后的分流：仅本地条目只在本机删除（文件、墓碑、缓存淘汰、元数据），
 * 只有非本地的任务 id 才发给服务器；混合删除时本地成功数要计入总数。
 */
class GalleryLocalDeleteTest {

    private fun item(promptId: String, filename: String, localOnly: Boolean = false) = GalleryItem(
        promptId = promptId,
        filename = filename,
        subfolder = "",
        type = "output",
        isVideo = false,
        localOnly = localOnly
    )

    private fun removed(vararg items: GalleryItem) =
        items.mapIndexed { index, item -> IndexedValue(index, item) }

    @Test
    fun `plan sends only non-local prompt ids to the server`() {
        val frame = item("local_frame", "frame_1.png", localOnly = true)
        val job = item("job", "out.png")

        val (localItems, remoteIds) = GalleryUndo.planDeletion(
            removed(frame, job),
            requested = setOf("local_frame", "job")
        )

        assertEquals(listOf(frame), localItems)
        assertEquals(setOf("job"), remoteIds)
    }

    @Test
    fun `a local-only deletion never reaches the server`() {
        val frame = item("local_frame", "frame_1.png", localOnly = true)

        val (localItems, remoteIds) = GalleryUndo.planDeletion(
            removed(frame),
            requested = setOf("local_frame")
        )

        assertEquals(1, localItems.size)
        assertTrue(remoteIds.isEmpty())
    }

    @Test
    fun `a requested id with no entry on the list still goes to the server`() {
        val (localItems, remoteIds) = GalleryUndo.planDeletion(
            removed(item("job", "out.png")),
            requested = setOf("job", "gone")
        )

        assertTrue(localItems.isEmpty())
        assertEquals(setOf("job", "gone"), remoteIds)
    }

    @Test
    fun `a job that still has a server entry is not hidden by its local one`() {
        val localCopy = item("mixed", "local.png", localOnly = true)
        val serverCopy = item("mixed", "out.png")

        val (localItems, remoteIds) = GalleryUndo.planDeletion(
            removed(localCopy, serverCopy),
            requested = setOf("mixed")
        )

        assertEquals(listOf(localCopy), localItems)
        assertEquals(setOf("mixed"), remoteIds)
    }

    @Test
    fun `mixed deletion counts the phone's own entries in the total`() {
        assertEquals(3, GalleryUndo.succeededCount(localSucceeded = 1, remoteSucceeded = 2))
        assertEquals(2, GalleryUndo.succeededCount(localSucceeded = 2, remoteSucceeded = 0))
        assertEquals(0, GalleryUndo.succeededCount(localSucceeded = -1, remoteSucceeded = -2))
    }
}
