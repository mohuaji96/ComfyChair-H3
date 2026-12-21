package sh.hnet.comfychair.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 清空提示词后的撤销记录：不跟页面走，回到那一格时还在时限内、还空着就照样给；打了新字、
 * 过了时限、或者记的是别的地方就不给；调用方的记号原样带回来。
 */
class PromptClearUndoStoreTest {

    private val window = 120_000L

    @Test
    fun `the cleared prompt is offered again when coming back to the same empty slot`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "a long prompt", now = 1_000L)

        // 离开页面后再回来，格子还是空的
        val offer = store.pending("h3", "", now = 5_000L)
        assertEquals("a long prompt", offer?.text)
    }

    @Test
    fun `the tag comes back with the offer`() {
        val store = PromptClearUndoStore(window)
        store.record("t2i:positive", "a prompt", now = 0L, tag = "preset-7")

        assertEquals("preset-7", store.pending("t2i:positive", "", now = 1_000L)?.tag)
    }

    @Test
    fun `another slot never sees it`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "h3 prompt", now = 0L)

        assertNull(store.pending("burst:seg-1", "", now = 1_000L))
        assertNull(store.pending("t2i:positive", "", now = 1_000L))
    }

    @Test
    fun `typing something new drops the old prompt`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "old", now = 0L)

        assertNull(store.pending("h3", "new text", now = 1_000L))
        // 也不该再留给下一次
        assertNull(store.pending("h3", "", now = 2_000L))
    }

    @Test
    fun `an edit in the same slot drops the old prompt`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "old", now = 0L)

        store.onTyped("h3", "x")
        assertNull(store.pending("h3", "", now = 1_000L))
    }

    @Test
    fun `an edit in another slot leaves it alone`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "old", now = 0L)

        store.onTyped("t2v:positive", "x")
        assertEquals("old", store.pending("h3", "", now = 1_000L)?.text)
    }

    @Test
    fun `clearing an empty prompt records nothing and replaces the old record`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "first", now = 0L)
        store.record("h3", "", now = 1_000L)
        assertEquals("first", store.pending("h3", "", now = 2_000L)?.text)

        store.record("h3", "second", now = 3_000L)
        assertEquals("second", store.pending("h3", "", now = 4_000L)?.text)
    }

    @Test
    fun `after the window passes the offer is gone for good`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "old", now = 0L)

        assertNull(store.pending("h3", "", now = window + 1))
        // 已作废，不会因为时间回拨又冒出来
        assertNull(store.pending("h3", "", now = 1_000L))
    }

    @Test
    fun `clearing by hand ends the offer`() {
        val store = PromptClearUndoStore(window)
        store.record("h3", "old", now = 0L)
        store.clear()

        assertNull(store.pending("h3", "", now = 1_000L))
    }
}
