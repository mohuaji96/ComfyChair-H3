package sh.hnet.comfychair.cache

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 清空缓存确认框的记数：只统计当前图库里实际存在的收藏项，待删张数永远不会是负数。
 */
class LocalCachePolicyTest {

    @Test
    fun `only favourites that are still in the gallery count`() {
        val favorites = setOf("p1_a.png", "gone_b.png", "deleted_c.png")
        val keys = listOf("p1_a.png", "p2_d.png", "p3_e.png")

        assertEquals(1, LocalCachePolicy.favoriteCount(keys, favorites))
    }

    @Test
    fun `stale favourites never make the removed count negative`() {
        assertEquals(0, LocalCachePolicy.removableCount(total = 0, retainedFavorites = 5))
        assertEquals(0, LocalCachePolicy.removableCount(total = 2, retainedFavorites = 2))
        assertEquals(0, LocalCachePolicy.removableCount(total = 1, retainedFavorites = 3))
    }

    @Test
    fun `removed count is the entries minus the favourites actually kept`() {
        val keys = listOf("p1_a.png", "p2_b.png", "p3_c.png", "p4_d.png")
        val favorites = setOf("p1_a.png", "p2_b.png", "stale_x.png")
        val kept = LocalCachePolicy.favoriteCount(keys, favorites)

        assertEquals(2, kept)
        assertEquals(2, LocalCachePolicy.removableCount(keys.size, kept))
    }

    @Test
    fun `no favourites leaves every entry removable`() {
        assertEquals(0, LocalCachePolicy.favoriteCount(listOf("a", "b"), emptySet()))
        assertEquals(3, LocalCachePolicy.removableCount(3, 0))
    }
}
