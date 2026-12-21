package sh.hnet.comfychair.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 查看器快速滑动时，旧页面的异步加载结果不能覆盖新页面：只有索引与条目键都对得上才允许写回。
 */
class MediaViewerLoadGuardTest {

    private fun item(promptId: String, filename: String) = MediaViewerItem(
        promptId = promptId,
        filename = filename,
        subfolder = "",
        type = "output",
        isVideo = true
    )

    private val first = item("p1", "a.mp4")
    private val second = item("p2", "b.mp4")

    @Test
    fun `an answer for the page still shown lands`() {
        assertTrue(
            MediaViewerLoadGuard.isCurrent(
                requestedIndex = 0,
                requestedKey = MediaViewerLoadGuard.keyOf(first),
                currentIndex = 0,
                currentKey = MediaViewerLoadGuard.keyOf(first)
            )
        )
    }

    @Test
    fun `an answer after a fast swipe is dropped`() {
        assertFalse(
            MediaViewerLoadGuard.isCurrent(
                requestedIndex = 0,
                requestedKey = MediaViewerLoadGuard.keyOf(first),
                currentIndex = 1,
                currentKey = MediaViewerLoadGuard.keyOf(second)
            )
        )
    }

    @Test
    fun `the same index with another entry is dropped too`() {
        assertFalse(
            MediaViewerLoadGuard.isCurrent(
                requestedIndex = 0,
                requestedKey = MediaViewerLoadGuard.keyOf(first),
                currentIndex = 0,
                currentKey = MediaViewerLoadGuard.keyOf(second)
            )
        )
    }

    @Test
    fun `a missing current entry never matches`() {
        assertNull(MediaViewerLoadGuard.keyAt(listOf(first), 1))
        assertFalse(
            MediaViewerLoadGuard.isCurrent(
                requestedIndex = 1,
                requestedKey = MediaViewerLoadGuard.keyOf(second),
                currentIndex = 1,
                currentKey = MediaViewerLoadGuard.keyAt(listOf(first), 1)
            )
        )
    }

    @Test
    fun `entry key matches the cache key string`() {
        assertEquals("${first.promptId}_${first.filename}", MediaViewerLoadGuard.keyOf(first))
        assertEquals(MediaViewerLoadGuard.keyOf(first), MediaViewerLoadGuard.keyAt(listOf(first, second), 0))
    }
}
