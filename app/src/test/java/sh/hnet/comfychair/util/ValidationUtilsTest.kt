package sh.hnet.comfychair.util

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Item 16: an enabled numeric field cleared by the user is an error, not silently accepted. */
class ValidationUtilsTest {

    @Test
    fun stepsRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateSteps(""))
        assertNotNull(ValidationUtils.validateSteps("   "))
        assertNotNull(ValidationUtils.validateSteps("0"))
        assertNotNull(ValidationUtils.validateSteps("256"))
        assertNull(ValidationUtils.validateSteps("20"))
    }

    @Test
    fun cfgRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateCfg(""))
        assertNotNull(ValidationUtils.validateCfg("abc"))
        assertNotNull(ValidationUtils.validateCfg("101"))
        assertNull(ValidationUtils.validateCfg("7.0"))
    }

    @Test
    fun denoiseRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateDenoise(""))
        assertNotNull(ValidationUtils.validateDenoise("1.5"))
        assertNull(ValidationUtils.validateDenoise("0.5"))
    }

    @Test
    fun batchSizeRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateBatchSize(""))
        assertNotNull(ValidationUtils.validateBatchSize("0"))
        assertNotNull(ValidationUtils.validateBatchSize("65"))
        assertNull(ValidationUtils.validateBatchSize("1"))
    }

    @Test
    fun lengthRequiresAValue() {
        assertNotNull(ValidationUtils.validateLength(""))
        assertNotNull(ValidationUtils.validateLength("0"))
        assertNull(ValidationUtils.validateLength("33"))
    }

    @Test
    fun frameRateRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateFrameRate(""))
        assertNotNull(ValidationUtils.validateFrameRate("0"))
        assertNotNull(ValidationUtils.validateFrameRate("121"))
        assertNull(ValidationUtils.validateFrameRate("16"))
    }

    @Test
    fun scaleByRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateScaleBy(""))
        assertNotNull(ValidationUtils.validateScaleBy("0"))
        assertNotNull(ValidationUtils.validateScaleBy("9"))
        assertNull(ValidationUtils.validateScaleBy("1.5"))
    }

    @Test
    fun stopAtClipLayerRequiresAValueInRange() {
        assertNotNull(ValidationUtils.validateStopAtClipLayer(""))
        assertNotNull(ValidationUtils.validateStopAtClipLayer("0"))
        assertNotNull(ValidationUtils.validateStopAtClipLayer("-25"))
        assertNull(ValidationUtils.validateStopAtClipLayer("-1"))
    }

    @Test
    fun seedRequiresAValue() {
        assertNotNull(ValidationUtils.validateSeed(""))
        assertNotNull(ValidationUtils.validateSeed("-1"))
        assertNull(ValidationUtils.validateSeed("0"))
    }

    @Test
    fun nodeNumberEditorsAlsoRejectAClearedValue() {
        assertNotNull(ValidationUtils.validateWholeNumber(""))
        assertNotNull(ValidationUtils.validateInt(""))
        assertNotNull(ValidationUtils.validateFloat(""))
        assertNull(ValidationUtils.validateWholeNumber("5"))
        assertNull(ValidationUtils.validateFloat("0.5"))
    }
}
