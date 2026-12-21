package sh.hnet.comfychair.burst.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import sh.hnet.comfychair.burst.model.BurstSegment

/** 编辑页纯逻辑修复：分段重排/删除时保留各自的自定义名称。 */
class BurstEditorAuditFixTest {

    @Test
    fun `renumber keeps every segments custom name`() {
        val segments = listOf(
            BurstSegment(id = "s1", name = "开场"),
            BurstSegment(id = "s2", name = ""),
            BurstSegment(id = "s3", name = "高潮")
        )

        val renumbered = renumber(segments)

        assertEquals(listOf("开场", "", "高潮"), renumbered.map { it.name })
        assertEquals(listOf("s1", "s2", "s3"), renumbered.map { it.id })
    }
}
