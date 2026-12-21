package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.model.PromptComposition
import sh.hnet.comfychair.model.PromptPreset
import sh.hnet.comfychair.model.PromptTemplates
import sh.hnet.comfychair.model.ScreenType

/** Prompt templates and the compositions they make around the words written. */
class PromptCompositionTest {
    private fun preset(name: String, prompt: String, id: String = name) =
        PromptPreset.create(ScreenType.TEXT_TO_IMAGE, name, prompt, emptyList()).copy(id = id)

    private val photo = preset("Photo", "a photo of {prompt}, 35mm")
    private val style = preset("Ink", "ink drawing style, {prompt}, thick lines")
    private val plain = preset("Plain", "just some words")

    @Test
    fun templateNeedsOnePlaceholderAndTextAroundIt() {
        assertTrue(PromptTemplates.isTemplate(photo.prompt))
        // Text on either side of the placeholder is enough
        assertTrue(PromptTemplates.isTemplate("just {prompt}"))
        assertFalse(PromptTemplates.isTemplate("{prompt}"))
        assertFalse(PromptTemplates.isTemplate("two {prompt} and {prompt}"))
        assertFalse(PromptTemplates.isTemplate(plain.prompt))
        assertFalse(PromptTemplates.isTemplate(""))
        assertEquals(2, PromptTemplates.placeholderCount("{prompt} x {prompt}"))
    }

    @Test
    fun insertPlaceholder_landsAtTheSelectionWithTheCursorAfterIt() {
        assertEquals("ab{prompt}cd" to 10, PromptTemplates.insertPlaceholder("abcd", 2))
        assertEquals("{prompt}abc" to 8, PromptTemplates.insertPlaceholder("abc", 0))
        assertEquals("abc{prompt}" to 11, PromptTemplates.insertPlaceholder("abc", 99))
    }

    @Test
    fun aTemplateWrapsTheWordsAndTheTextIsTheWholePrompt() {
        val c = PromptComposition("a cat", emptyList()).withTop(photo)
        assertEquals("a photo of a cat, 35mm", c.text)
        assertEquals(listOf("a photo of "), listOf(c.before))
        assertEquals(", 35mm", c.after)
    }

    @Test
    fun asecondTemplateGoesOutsideTheFirst() {
        val c = PromptComposition("a cat", emptyList()).withTop(photo).withTop(style)
        assertEquals("ink drawing style, a photo of a cat, 35mm, thick lines", c.text)
        // The newest template is the outermost
        assertEquals(listOf("Ink", "Photo"), c.bricks.map { it.name })
        assertEquals("a cat", c.original)
    }

    @Test
    fun compositionIsReadBackFromTheText() {
        val c = PromptComposition("a cat", emptyList()).withTop(photo).withTop(style)
        val read = PromptComposition.compositionOf(c.text, listOf(photo, style, plain))
        assertEquals(c.text, read?.text)
        assertEquals("a cat", read?.original)
        assertEquals(listOf("Ink", "Photo"), read?.bricks?.map { it.name })
        // A plain prompt is no composition
        assertNull(PromptComposition.compositionOf("two cats on a sofa", listOf(photo, style, plain)))
        assertNull(PromptComposition.compositionOf("", listOf(photo)))
    }

    @Test
    fun previousCompositionHoldsWhileTheTextIsItsOwnAndIsLeftBehindOnAnyEdit() {
        val c = PromptComposition("a cat", emptyList()).withTop(photo)
        assertEquals(c, PromptComposition.compositionOf(c.text, listOf(photo), previous = c))
        // An edit elsewhere in the text: no composition (and the text isn't read back into one)
        val edited = c.text.replace("cat", "dog")
        assertNull(PromptComposition.compositionOf(edited, listOf(photo), previous = c))
    }

    @Test
    fun removingATemplateKeepsTheRestAndTheLastOneLeavesPlainText() {
        val two = PromptComposition("a cat", emptyList()).withTop(photo).withTop(style)
        val one = two.without(0)
        assertEquals(listOf("Photo"), one.bricks.map { it.name })
        assertEquals("a photo of a cat, 35mm", one.text)
        val none = one.without(0)
        assertTrue(none.bricks.isEmpty())
        // Baked: the text stays as it was, and it isn't read as a composition again
        assertEquals("a photo of a cat, 35mm", none.text)
        assertEquals("a photo of a cat, 35mm", none.original)
        assertEquals(none, PromptComposition.compositionOf(none.text, listOf(photo), previous = none))
        // Edits to the plain text still make no composition while the baked one is what it was
        assertNull(PromptComposition.compositionOf("someone else", listOf(photo), previous = none))
    }

    @Test
    fun mergingBakesTheWordsWithEveryTemplate() {
        val two = PromptComposition("a cat", emptyList()).withTop(photo).withTop(style)
        val baked = two.baked()
        assertEquals(two.text, baked.original)
        assertEquals(two.text, baked.text)
        assertTrue(baked.bricks.isEmpty())
    }

    @Test
    fun anEditedTemplateUpdatesTheCompositionsThatUseIt() {
        val c = PromptComposition("a cat", emptyList()).withTop(photo).withTop(style)
        val newer = photo.copy(name = "Photo 2", prompt = "a film photo of {prompt}, 50mm")
        val updated = c.withTemplate(newer)
        assertEquals("ink drawing style, a film photo of a cat, 50mm, thick lines", updated.text)
        assertEquals("a cat", updated.original)
        assertEquals("Photo 2", updated.bricks[1].name)
        // A template not in the composition changes nothing
        assertEquals(updated, updated.withTemplate(plain))
    }
}
