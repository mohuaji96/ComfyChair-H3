package sh.hnet.comfychair.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.viewmodel.GalleryItem

/**
 * 图库删除撤销的记账：一次删除带走整个任务的全部输出，撤销按原位放回；查看器退出时剩下的撤销时间接着算。
 */
class GalleryUndoTest {

    private fun item(promptId: String, filename: String, index: Int) = GalleryItem(
        promptId = promptId,
        filename = filename,
        subfolder = "",
        type = "output",
        isVideo = false,
        index = index
    )

    private val list = listOf(
        item("a", "a1.png", 5),
        item("a", "a2.png", 4),
        item("b", "b1.png", 3),
        item("c", "c1.png", 2),
        item("c", "c2.png", 1)
    )

    @Test
    fun `hide takes every output of the job and keeps the rest in order`() {
        val (left, removed) = GalleryUndo.hide(list, setOf("b"))

        assertEquals(listOf("a1.png", "a2.png", "c1.png", "c2.png"), left.map { it.filename })
        assertEquals(listOf("b1.png"), removed.map { it.value.filename })
    }

    @Test
    fun `hide keeps the old place of each entry`() {
        val (left, removed) = GalleryUndo.hide(list, setOf("a", "c"))

        assertEquals(listOf("b1.png"), left.map { it.filename })
        assertEquals(listOf(0, 1, 3, 4), removed.map { it.index })
    }

    @Test
    fun `hide of ids that are not on the list changes nothing`() {
        val (left, removed) = GalleryUndo.hide(list, setOf("gone"))

        assertEquals(list, left)
        assertTrue(removed.isEmpty())
    }

    @Test
    fun `restore puts entries back where they were`() {
        val (left, removed) = GalleryUndo.hide(list, setOf("a", "c"))

        assertEquals(list, GalleryUndo.restore(left, removed))
    }

    @Test
    fun `restore keeps entries in the list when it has moved on`() {
        val (left, removed) = GalleryUndo.hide(list, setOf("a", "c"))
        // A refresh added something behind the entries; the old places are past the end now
        val moved = left + item("d", "d1.png", 0)

        val back = GalleryUndo.restore(moved, removed)

        assertEquals(6, back.size)
        assertEquals(
            setOf("a1.png", "a2.png", "b1.png", "c1.png", "c2.png", "d1.png"),
            back.map { it.filename }.toSet()
        )
    }

    @Test
    fun `carry over gives the whole window when the viewer bar has just gone up`() {
        assertEquals(GalleryUndo.WINDOW_MS, GalleryUndo.carryOverMs(0))
    }

    @Test
    fun `carry over hands over what is left of the window`() {
        assertEquals(3_000L, GalleryUndo.carryOverMs(1_000))
    }

    @Test
    fun `carry over leaves enough time to tap undo when little is left`() {
        assertEquals(GalleryUndo.MIN_CARRY_MS, GalleryUndo.carryOverMs(3_900))
        assertEquals(GalleryUndo.MIN_CARRY_MS, GalleryUndo.carryOverMs(60_000))
    }

    @Test
    fun `carry over never adds time beyond the window`() {
        assertEquals(GalleryUndo.WINDOW_MS, GalleryUndo.carryOverMs(-5_000))
    }
}
