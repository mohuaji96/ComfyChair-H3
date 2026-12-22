package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sh.hnet.comfychair.util.LoraWeightInput

class LoraWeightInputTest {

    @Test
    fun filterAllowsClearingAndSingleDecimalPoint() {
        assertEquals("", LoraWeightInput.filter(""))
        assertEquals("0.", LoraWeightInput.filter("0."))
        assertEquals("0.75", LoraWeightInput.filter("0.7.5"))
        assertEquals("0.5", LoraWeightInput.filter("0,5"))
        assertEquals("1.2", LoraWeightInput.filter("a1.2b"))
        assertEquals("1.2", LoraWeightInput.filter("-1.2", allowNegative = false))
        assertEquals("-1.2", LoraWeightInput.filter("-1.2", allowNegative = true))
        assertEquals("-1.2", LoraWeightInput.filter("--1-2".replace("1-2", "1.2"), allowNegative = true))
    }

    @Test
    fun parseReturnsNullOnEmptyOrIncompletePrefixes() {
        assertNull(LoraWeightInput.parse("", 0.0, 2.0))
        assertNull(LoraWeightInput.parse(".", 0.0, 2.0))
        assertNull(LoraWeightInput.parse("-", -10.0, 10.0))
        assertNull(LoraWeightInput.parse("-.", -10.0, 10.0))
    }

    @Test
    fun parseClampsValidNumbersAndNormalizesZero() {
        assertEquals(0.0, LoraWeightInput.parse("0", 0.0, 2.0)!!, 1e-9)
        assertEquals(0.0, LoraWeightInput.parse("-0.0", -2.0, 2.0)!!, 1e-9)
        assertEquals(0.8, LoraWeightInput.parse("0.8", 0.0, 2.0)!!, 1e-9)
        assertEquals(0.8, LoraWeightInput.parse(".8", 0.0, 2.0)!!, 1e-9)
        assertEquals(2.0, LoraWeightInput.parse("5.0", 0.0, 2.0)!!, 1e-9)
        assertEquals(0.0, LoraWeightInput.parse("-1.0", 0.0, 2.0)!!, 1e-9)
    }

    @Test
    fun formatProducesCleanReadableDecimals() {
        assertEquals("0.0", LoraWeightInput.format(0.0))
        assertEquals("0.0", LoraWeightInput.format(-0.0))
        assertEquals("1.0", LoraWeightInput.format(1.0))
        assertEquals("0.75", LoraWeightInput.format(0.75))
    }
}
