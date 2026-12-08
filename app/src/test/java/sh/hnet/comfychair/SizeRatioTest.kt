package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.ui.components.generation.CommonSizes
import sh.hnet.comfychair.ui.components.generation.SizeOrientation
import sh.hnet.comfychair.ui.components.generation.SizeRatioRows
import sh.hnet.comfychair.ui.components.generation.SizeRatios
import sh.hnet.comfychair.ui.components.generation.orientationOf
import sh.hnet.comfychair.ui.components.generation.partnerSide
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
            assertTrue("${current.label} height $filledHeight", filledHeight in 16..16384)
            val (otherWidth, otherHeight) = sizeFromAnchor(1080, current, keepWidth = false)
            assertEquals("${current.label} height", 1080, otherHeight)
            assertTrue("${current.label} width $otherWidth", otherWidth in 16..16384)
        }
    }

    @Test
    fun `an empty side falls back to a one megapixel square`() {
        val (width, height) = sizeFromAnchor(0, ratio("1:1"), keepWidth = true)
        assertEquals(1024, width)
        assertEquals(1024, height)
    }

    @Test
    fun `the shapes are eight, four to a row`() {
        assertEquals(2, SizeRatioRows.size)
        SizeRatioRows.forEach { assertEquals(4, it.size) }
        assertEquals(8, SizeRatios.size)
        assertEquals(8, SizeRatios.map { it.label }.distinct().size)
    }

    @Test
    fun `a computed side lands on the eight pixel grid and never leaves the field range`() {
        assertEquals(1024, snapSide(1024))
        assertEquals(1024, snapSide(1021))
        assertEquals(1032, snapSide(1029))
        assertEquals(16, snapSide(1))
        assertEquals(16, snapSide(-500))
        assertEquals(16384, snapSide(999_999))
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
        assertEquals(16384, partnerSide(16000, 21, 9, typedIsWidth = false))
    }

    @Test
    fun `an unusable reference side is not guessed at`() {
        assertNull(partnerSide(0, 9, 16, typedIsWidth = true))
        assertNull(partnerSide(1080, 0, 0, typedIsWidth = true))
        assertNull(partnerSide(1080, 9, 0, typedIsWidth = false))
    }

    @Test
    fun `every common size is on the grid and inside the field range`() {
        assertEquals(6, CommonSizes.size)
        CommonSizes.forEach { (width, height) ->
            assertEquals("$width width", 0, width % 8)
            assertEquals("$height height", 0, height % 8)
            assertTrue("$width×$height", width in 16..16384 && height in 16..16384)
        }
    }
}
