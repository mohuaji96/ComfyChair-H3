package sh.hnet.comfychair.burst.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 连拍编辑器的退出路：没改动直接走；有改动先存再走；存到一半再按不理；存失败留在原地可以重试。
 */
class BurstEditorSaveGateTest {

    @Test
    fun `clean editor leaves at once`() {
        val gate = BurstEditorSaveGate()
        assertFalse(gate.dirty)

        assertEquals(EditorExitDecision.LEAVE, gate.onExitRequest())
        assertTrue(gate.exiting)
        // 走的过程中再按一次不会变成再退一层
        assertEquals(EditorExitDecision.IGNORE, gate.onExitRequest())
    }

    @Test
    fun `edited editor saves before leaving`() {
        val gate = BurstEditorSaveGate()
        val rev = gate.onEdited()
        assertTrue(gate.dirty)

        assertEquals(EditorExitDecision.SAVE_THEN_LEAVE, gate.onExitRequest())
        assertEquals(EditorExitDecision.IGNORE, gate.onExitRequest())

        gate.onSaved(rev)
        assertFalse(gate.dirty)
    }

    @Test
    fun `confirming an old edit does not clear newer ones`() {
        val gate = BurstEditorSaveGate()
        val first = gate.onEdited()
        val second = gate.onEdited()

        gate.onSaved(first)
        assertTrue(gate.dirty)
        // 确认的号比现有的还大也不能越过已记的改动
        gate.onSaved(second + 5)
        assertFalse(gate.dirty)
        assertTrue(gate.dirty.not())
    }

    @Test
    fun `a failed exit save stays and lets the next press try again`() {
        val gate = BurstEditorSaveGate()
        gate.onEdited()
        assertEquals(EditorExitDecision.SAVE_THEN_LEAVE, gate.onExitRequest())

        gate.onExitSaveFailed()
        assertFalse(gate.exiting)
        assertTrue(gate.dirty)
        assertEquals(EditorExitDecision.SAVE_THEN_LEAVE, gate.onExitRequest())
    }
}
