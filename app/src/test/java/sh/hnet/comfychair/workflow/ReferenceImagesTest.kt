package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recognition and filling of a workflow's reference image slots (1..16, either naming). */
class ReferenceImagesTest {

    @Test
    fun slots_areSortedNumbersOfEitherNaming() {
        val placeholders = setOf(
            "positive_prompt", "reference_image_3", "reference_1", "reference_15", "reference_image_10",
            "reference_image_17", "reference_image_0", "reference_image_x", "seed"
        )
        // 17 and 0 are past what a workflow may take; numbers are sorted, not compared as text ("10" before "3")
        assertEquals(listOf(1, 3, 10, 15), ReferenceImages.slots(placeholders))
    }

    @Test
    fun slots_ofAWorkflowWithoutReferences_areEmpty() {
        assertTrue(ReferenceImages.slots(setOf("positive_prompt", "seed", "width")).isEmpty())
    }

    @Test
    fun slotOf_readsPlaceholdersAndTheOlderMarker() {
        assertEquals(4, ReferenceImages.slotOf("{{reference_image_4}}"))
        assertEquals(12, ReferenceImages.slotOf("{{reference_12}}"))
        assertEquals(6, ReferenceImages.slotOf("reference_image_6.png [input]"))
        assertNull(ReferenceImages.slotOf("uploaded_image.png [input]"))
        assertNull(ReferenceImages.slotOf("{{image_filename}}"))
        assertNull(ReferenceImages.slotOf("my_reference_image_1.png"))
    }

    @Test
    fun markerIsTheFixedOlderFormOnly() {
        assertTrue(ReferenceImages.isMarker("reference_image_9.png [input]"))
        assertFalse(ReferenceImages.isMarker("{{reference_image_9}}"))
        assertFalse(ReferenceImages.isMarker("reference_9.png [input]"))
        assertFalse(ReferenceImages.isMarker("uploaded_image.png [input]"))
    }

    @Test
    fun fill_replacesEveryFormOfThatSlotOnly() {
        val json = """{"a":"{{reference_image_2}}","b":"{{reference_2}}","c":"reference_image_2.png [input]","d":"{{reference_image_12}}","e":"reference_image_12.png [input]"}"""
        val filled = ReferenceImages.fill(json, 2, "up2.png [input]")
        assertEquals(
            """{"a":"up2.png [input]","b":"up2.png [input]","c":"up2.png [input]","d":"{{reference_image_12}}","e":"reference_image_12.png [input]"}""",
            filled
        )
    }

    @Test
    fun appManagedValue_coversEveryReferenceForm() {
        assertTrue(TemplateKeyRegistry.isAppManagedValue("reference_image_15.png [input]"))
        assertTrue(TemplateKeyRegistry.isAppManagedValue("{{reference_image_15}}"))
        assertTrue(TemplateKeyRegistry.isAppManagedValue("{{reference_3}}"))
        assertTrue(TemplateKeyRegistry.isAppManagedValue("uploaded_image.png [input]"))
        assertFalse(TemplateKeyRegistry.isAppManagedValue("fixed.safetensors"))
    }
}
