package sh.hnet.comfychair.burst.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 连拍任务卡上的采样预览该不该画。
 *
 * 判据只有一条：这条链当前这一段在不在跑。**不比任务号。**
 *
 * 以前这里要求「帧上的任务号」和「记录上的任务号」逐字相等，看着最严谨，实际把画面全
 * 挡掉了：帧上的号来自 websocket 的 execution_start，记录上的号来自五秒一次的进度轮询；
 * 段与段之间记录上的号还会短暂变空，服务器自己的默认预览帧则完全不带号。于是 H3 页一直
 * 有画面，连拍任务卡一直空着。
 */
class BurstPreviewMatchTest {

    @Test
    fun `same prompt id is the same run`() {
        assertTrue(BurstPreviewMatch.accepts(true, "p-1", "p-1"))
    }

    @Test
    fun `a mismatched id still shows while the chain runs`() {
        // 号错开是常态：记录上的号来自五秒一次的轮询，帧上的号来自 execution_start，
        // 段与段之间记录还会停上一段。以前按「必须相等」处理，画面就一直空着。
        // 连拍串行执行，链在跑就认定画面是它的；代价只是电脑上同时跑别的任务时可能
        // 短暂画到别人的中间帧，比一张白卡好。
        assertTrue(BurstPreviewMatch.accepts(true, "p-1", "p-2"))
    }

    @Test
    fun `a frame without an id is still this run's picture`() {
        // 服务器默认预览（二进制那条路）不带号；链在跑，画面就是它的。
        assertTrue(BurstPreviewMatch.accepts(true, "p-1", null))
        assertTrue(BurstPreviewMatch.accepts(true, "p-1", "   "))
    }

    @Test
    fun `a record that has not read its id yet still takes the frame`() {
        // 刚提交的头几秒、段与段之间，记录上的号是空的；这时把帧丢掉就是一张白卡。
        assertTrue(BurstPreviewMatch.accepts(true, null, "p-1"))
        assertTrue(BurstPreviewMatch.accepts(true, "", "p-1"))
    }

    @Test
    fun `a finished or queued chain shows no live preview`() {
        // 画面只属于正在跑的那一段：结束之后留在卡片上的是结果，不是预览。
        assertFalse(BurstPreviewMatch.accepts(false, "p-1", "p-1"))
        assertFalse(BurstPreviewMatch.accepts(false, null, null))
    }
}
