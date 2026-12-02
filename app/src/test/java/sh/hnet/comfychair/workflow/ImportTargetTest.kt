package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.WorkflowType

/**
 * 导入对话框的「工作流类型」：六个普通类型原样不动，后面接四个 H3 模式。
 * H3 的文件靠这一项定位，图形自己判不出的多核心文件也靠它才能进来。
 */
class ImportTargetTest {

    @Test
    fun theDropdownOffersTheSixOrdinaryTypesThenTheTwoH3Modes() {
        assertEquals(8, ImportTarget.all.size)
        assertEquals(
            listOf(
                "TTI", "ITI_INPAINTING", "ITI_EDITING", "TTV", "ITV", "V2V",
                "H3_FRAMES", "H3_R2V"
            ),
            ImportTarget.all.map { it.name }
        )
    }

    @Test
    fun onlyTheLastTwoNameAnH3Mode() {
        assertEquals(6, ImportTarget.all.count { !it.isH3 })
        assertEquals(2, ImportTarget.all.count { it.isH3 })
        ImportTarget.all.filter { !it.isH3 }.forEach { assertNull(it.h3Mode) }
    }

    @Test
    fun aRecognisedH3ModePreselectsItsOwnEntry() {
        assertEquals(ImportTarget.H3_FRAMES, ImportTarget.ofMode(H3WorkflowAdapter.Mode.T2V))
        assertEquals(ImportTarget.H3_FRAMES, ImportTarget.ofMode(H3WorkflowAdapter.Mode.I2V))
        assertEquals(ImportTarget.H3_FRAMES, ImportTarget.ofMode(H3WorkflowAdapter.Mode.FL2V))
        assertEquals(ImportTarget.H3_R2V, ImportTarget.ofMode(H3WorkflowAdapter.Mode.R2V))
        // 判不出来时留空，让人自己选，而不是猜一个
        assertNull(ImportTarget.ofMode(H3WorkflowAdapter.Mode.AMBIGUOUS))
        assertNull(ImportTarget.ofMode(null))
    }

    @Test
    fun everyOrdinaryTypeStillHasItsPlainEntry() {
        WorkflowType.entries.forEach { type ->
            val target = ImportTarget.ofType(type)
            assertTrue("$type 缺少普通项", target != null && !target.isH3 && target.type == type)
        }
    }

    @Test
    fun h3EntriesCarryTheTypeTheirGenerationScreenUses() {
        assertEquals(WorkflowType.TTV, ImportTarget.H3_FRAMES.type)
        assertEquals(WorkflowType.ITV, ImportTarget.H3_R2V.type)
        // 顺序上 H3 必须排在六个普通项之后，否则下拉里会先看到 H3
        assertFalse(ImportTarget.all.first().isH3)
    }
}
