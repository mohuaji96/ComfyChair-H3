package sh.hnet.comfychair.ui.components.generation

import org.junit.Assert.assertEquals
import org.junit.Test

/** The queue sheet shows the prompt only for workflows that take one; others show the workflow's name. */
class GenerationJobDescriptionTest {

    @Test
    fun `prompt workflow keeps the prompt`() {
        val description = jobDescriptionFor(hasPositivePrompt = true, positivePrompt = "a quiet street", workflow = "Flux")
        assertEquals("a quiet street", description.prompt)
        assertEquals("Flux", description.workflow)
    }

    @Test
    fun `workflow without prompt leaves the prompt empty for the workflow name`() {
        val description = jobDescriptionFor(hasPositivePrompt = false, positivePrompt = "stale text", workflow = "Upscale")
        assertEquals("", description.prompt)
        assertEquals("Upscale", description.workflow)
    }
}
