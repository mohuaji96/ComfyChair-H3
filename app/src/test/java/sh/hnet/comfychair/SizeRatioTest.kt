package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.ui.components.generation.CommonSizes
import sh.hnet.comfychair.ui.components.generation.SizeOrientation
import sh.hnet.comfychair.ui.components.generation.SizeRatioRows
import sh.hnet.comfychair.ui.components.generation.SizeRatios
import sh.hnet.comfychair.ui.components.generation.SizeSteps
import sh.hnet.comfychair.ui.components.generation.orientationOf
import sh.hnet.comfychair.ui.components.generation.partnerSide
import sh.hnet.comfychair.ui.components.generation.pulledToStep
import sh.hnet.comfychair.ui.components.generation.ratioOf
import sh.hnet.comfychair.ui.components.generation.sizeFromAnchor
import sh.hnet.comfychair.ui.components.generation.snapSide

/**
 * The size popup's ratio chips: picking a shape keeps the side that was typed and fills in the other
 * one, so typing 1080 and picking 9:16 gives 1080×1920 rather than rewriting both numbers.
 */
class SizeRatioTest {

    private fun ratio(label: String) = SizeRatios.first { it.label == label }

    @Test
    fun `the typed width is kept and the height filled in`() {
        val (width, height) = sizeFromAnchor(1080, ratio("9:16"), keepWidth = true)
        assertEquals(1080, width)
        assertEquals(1920, height)
    }

    @Test
    fun `the typed height is kept and the width filled in`() {
        val (width, height) = sizeFromAnchor(1920, ratio("9:16"), keepWidth = false)
        assertEquals(1080, width)
        assertEquals(1920, height)
    }

    @Test
    fun `a typed side is never rewritten, not even to the grid`() {
        // 1081 is off the 8 px grid; the app fills the other side instead of tidying this one
        val (width, height) = sizeFromAnchor(1081, ratio("16:9"), keepWidth = true)
        assertEquals(1081, width)
        assertEquals(0, height % 8)
    }

    @Test
    fun `landscape and portrait shapes come out the right way round`() {
        val (tallWidth, tallHeight) = sizeFromAnchor(1024, ratio("9:16"), keepWidth = true)
        assertTrue(tallWidth < tallHeight)
        val (wideWidth, wideHeight) = sizeFromAnchor(1024, ratio("16:9"), keepWidth = true)
        assertTrue(wideWidth > wideHeight)
        // 3:4 and 4:3 are the same shape turned around: the same 1024 on the kept side gives the
        // two pairs transposed
        val (portraitW, portraitH) = sizeFromAnchor(1024, ratio("3:4"), keepWidth = true)
        val (landscapeW, landscapeH) = sizeFromAnchor(1024, ratio("4:3"), keepWidth = false)
        assertEquals(portraitW, landscapeH)
        assertEquals(portraitH, landscapeW)
    }

    @Test
    fun `the filled side is snapped to eight and stays inside the field range`() {
        SizeRatios.forEach { current ->
            val (filledWidth, filledHeight) = sizeFromAnchor(1080, current, keepWidth = true)
            assertEquals("${current.label} width", 1080, filledWidth)
            assertEquals("${current.label} height", 0, filledHeight % 8)
            assertTrue("${current.label} height $filledHeight", filledHeight in 16..4096)
            val (otherWidth, otherHeight) = sizeFromAnchor(1080, current, keepWidth = false)
            assertEquals("${current.label} height", 1080, otherHeight)
            assertTrue("${current.label} width $otherWidth", otherWidth in 16..4096)
        }
    }

    @Test
    fun `an empty side falls back to a one megapixel square`() {
        val (width, height) = sizeFromAnchor(0, ratio("1:1"), keepWidth = true)
        assertEquals(1024, width)
        assertEquals(1024, height)
    }

    @Test
    fun `the twelve shapes are four to a row`() {
        assertEquals(3, SizeRatioRows.size)
        SizeRatioRows.forEach { assertEquals(4, it.size) }
        assertEquals(listOf("1:1", "3:4", "4:3", "2:3", "3:2", "9:16", "16:9", "21:9",
            "4:5", "5:4", "1:2", "2:1"), SizeRatios.map { it.label })
    }

    @Test
    fun `a computed side lands on the eight pixel grid and never leaves the field range`() {
        assertEquals(1024, snapSide(1024))
        assertEquals(1024, snapSide(1021))
        assertEquals(1032, snapSide(1029))
        assertEquals(16, snapSide(1))
        assertEquals(16, snapSide(-500))
        assertEquals(4096, snapSide(999_999))
    }

    @Test
    fun `orientation reads off the two numbers`() {
        assertEquals(SizeOrientation.PORTRAIT, orientationOf(1080, 1920))
        assertEquals(SizeOrientation.LANDSCAPE, orientationOf(1920, 1080))
        assertEquals(SizeOrientation.SQUARE, orientationOf(1024, 1024))
        // 缺一边就说不清，界面宁可不写方向
        assertNull(orientationOf(0, 1920))
        assertNull(orientationOf(1080, 0))
    }

    @Test
    fun `the ratio is the shape the numbers already make`() {
        assertEquals("9:16", ratioOf(1080, 1920)?.label)
        assertEquals("16:9", ratioOf(1920, 1080)?.label)
        assertEquals("1:1", ratioOf(1024, 1024)?.label)
        assertEquals("21:9", ratioOf(2100, 900)?.label)
        // 尺寸对不上任何一档（差一个像素、或本来就没这个比例），就当作没选中
        assertNull(ratioOf(1080, 1921))
        assertNull(ratioOf(1000, 1000 + 300))
        assertNull(ratioOf(0, 0))
    }

    @Test
    fun `the locked side follows the typed one`() {
        assertEquals(1920, partnerSide(1080, 9, 16, typedIsWidth = true))
        assertEquals(1080, partnerSide(1920, 9, 16, typedIsWidth = false))
        // 算出来不在 8 的格子上就对齐过去：1080 的 3:4 是 1440，1000 的 3:4 是 1333.3 → 1336
        assertEquals(1440, partnerSide(1080, 3, 4, typedIsWidth = true))
        assertEquals(1336, partnerSide(1000, 3, 4, typedIsWidth = true))
        // 越过上限就夹住，不给一个填不进去的数
        assertEquals(4096, partnerSide(16000, 21, 9, typedIsWidth = false))
    }

    @Test
    fun `an unusable reference side is not guessed at`() {
        assertNull(partnerSide(0, 9, 16, typedIsWidth = true))
        assertNull(partnerSide(1080, 0, 0, typedIsWidth = true))
        assertNull(partnerSide(1080, 9, 0, typedIsWidth = false))
    }

    @Test
    fun `a pair the app filled in is still recognised as its ratio`() {
        // 16:9 拿 1024 的当高应该是 1820.4，对齐到 8 的格子后是 1824，严格相等就认不出来了：
        // 结果八个体裁格一个不亮，读数里也只剩「横向」。截图里那组 1824×1024 就是它。
        assertEquals("16:9", ratioOf(1824, 1024)?.label)
        assertEquals("9:16", ratioOf(1024, 1824)?.label)
        assertEquals("3:4", ratioOf(1024, 1368)?.label)
        assertEquals("21:9", ratioOf(2392, 1024)?.label)
        // 手输的不在格子上，仍旧不替玩家认领一个他没点的比例
        assertNull(ratioOf(1080, 1921))
        assertNull(ratioOf(1000, 1300))
    }

    @Test
    fun `no ratio is lost after snapping, at any step`() {
        // 起点扫遍 8 的整数倍：现在每点一个比例，出来的那一对必须还能认出是这个比例
        SizeSteps.forEach { step ->
            // 起点跟着档位放大：格子太粗的时候（128 宽按 64 排），16:9 和 3:2 会落到同一个数上，
            // 那种粒度本来就说不清是哪个比例，不在这一条里管。
            listOf(step * 24, step * 40, step * 56).filter { it <= 4096 }.forEach { anchor ->
                listOf(true, false).forEach { keepWidth ->
                    SizeRatios.forEach { shape ->
                        // 保住的那一边已经顶着上限时，另一边会被夹住，形状必然变样：那种情况不在这里管
                        val ideal = if (keepWidth) anchor.toDouble() * shape.height / shape.width
                        else anchor.toDouble() * shape.width / shape.height
                        if (ideal <= 4096) {
                            val (width, height) = sizeFromAnchor(anchor, shape, keepWidth, step)
                            assertEquals(
                                "倍数 $step / 起点 $anchor / ${shape.label} / 保持${if (keepWidth) "宽" else "高"} → $width×$height",
                                shape.label,
                                ratioOf(width, height, step)?.label
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `the step decides the grid the filled side lands on`() {
        val (wideWidth, wideHeight) = sizeFromAnchor(1024, ratio("16:9"), keepWidth = false, step = 64)
        assertEquals(1024, wideHeight)
        assertEquals(0, wideWidth % 64)
        assertEquals("16:9", ratioOf(wideWidth, wideHeight, 64)?.label)
        // 换档以后每一对边都落在新格子上
        SizeSteps.forEach { step ->
            val (width, height) = sizeFromAnchor(1024, ratio("9:16"), keepWidth = true, step = step)
            assertEquals("$step width", 0, width % step)
            assertEquals("$step height", 0, height % step)
        }
    }

    @Test
    fun `the locked side follows the typed one on the chosen grid`() {
        // 1000 的 3:4 是 1333.3：按 8 落 1336，按 16 落 1328，按 32 和 64 都落 1344
        assertEquals(1336, partnerSide(1000, 3, 4, typedIsWidth = true, step = 8))
        assertEquals(1328, partnerSide(1000, 3, 4, typedIsWidth = true, step = 16))
        assertEquals(1344, partnerSide(1000, 3, 4, typedIsWidth = true, step = 32))
        assertEquals(1344, partnerSide(1000, 3, 4, typedIsWidth = true, step = 64))
    }

    @Test
    fun `a side the app computes can always be typed back in`() {
        // 上限跟输入框的校验一致（1..4096）：算出来一个填不进去的数，用户只会看到报错
        assertEquals(4096, sizeFromAnchor(4000, ratio("9:16"), keepWidth = true).second)
        assertEquals(4096, partnerSide(16000, 21, 9, typedIsWidth = false))
    }

    @Test
    fun `a side off the grid hides the ratio until the pair is pulled in`() {
        // 截图里那组 1080×608：1080 不是 16 的整数倍（16×67 是 1072，16×68 是 1088），
        // 于是这一组读不出比例，八个格一个不亮，跟玩家点没点比例无关。
        assertNull(ratioOf(1080, 608, 16))
        // 同两个数字在 8 的倍数下就认得出来：1080 和 608 都是 8 的整数倍
        assertEquals("16:9", ratioOf(1080, 608, 8)?.label)
        // 拉进 16 的格子以后，这一组重新读得出比例
        val (pulledWidth, pulledHeight) = pulledToStep(1080, 608, 16, keepWidth = true)!!
        assertEquals(1088, pulledWidth)
        assertEquals(608, pulledHeight)
        assertEquals("16:9", ratioOf(pulledWidth, pulledHeight, 16)?.label)
    }

    @Test
    fun `switching to a wider step pulls the kept side into the new grid too`() {
        // 保住的那一边也得落格，否则换档以后它一直悬在格子中间，怎么算都读不出比例
        pulledToStep(1080, 1920, 16, keepWidth = true)!!.let { (width, height) ->
            assertEquals(0, width % 16)
            assertEquals(0, height % 16)
            assertEquals("9:16", ratioOf(width, height, 16)?.label)
        }
        // 高度为准时落的是高度那一边的格子，宽按原来的宽高比跟着重算
        pulledToStep(1080, 608, 16, keepWidth = false)!!.let { (width, height) ->
            assertEquals(1088, width)
            assertEquals(608, height)
        }
        // 手输的零头在换档时一起收掉：1921 收成 1920
        assertEquals(1080 to 1920, pulledToStep(1080, 1921, 8, keepWidth = true))
    }

    @Test
    fun `a pair already on the grid is left alone when the step changes`() {
        assertNull(pulledToStep(1024, 1024, 16))
        assertNull(pulledToStep(1088, 608, 16))
        assertNull(pulledToStep(0, 1024, 16))
        // 拉过一遍以后再拉一遍不动：否则每换一次倍数数字都会抖一下
        val once = pulledToStep(1080, 608, 16)!!
        assertNull(pulledToStep(once.first, once.second, 16))
    }

    @Test
    fun `picking a ratio tidies the kept side before filling the other one`() {
        // 点比例时保住的那一边先落格：1080 配 16 的倍数去点 16:9，得到 1088×608 而不是 1080×608
        val anchor = snapSide(1080, 16)
        val (width, height) = sizeFromAnchor(anchor, ratio("16:9"), keepWidth = true, step = 16)
        assertEquals(1088, width)
        assertEquals(608, height)
        assertEquals("16:9", ratioOf(width, height, 16)?.label)
    }

    @Test
    fun `every common size is on the grid and inside the field range`() {
        assertEquals(6, CommonSizes.size)
        CommonSizes.forEach { (width, height) ->
            assertEquals("$width width", 0, width % 8)
            assertEquals("$height height", 0, height % 8)
            assertTrue("$width×$height", width in 16..4096 && height in 16..4096)
        }
    }
}
