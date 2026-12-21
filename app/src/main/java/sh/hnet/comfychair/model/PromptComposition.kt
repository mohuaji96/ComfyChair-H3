package sh.hnet.comfychair.model

/**
 * Prompt templates: a saved prompt with a `{prompt}` placeholder that wraps the words written in its place ("a photo
 * of {prompt}, 35mm"). A preset whose text is such a template sits around the user's own words as a brick; several
 * can stack, each wrapping the next.
 */
object PromptTemplates {
    const val PLACEHOLDER = "{prompt}"

    fun placeholderCount(text: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = text.indexOf(PLACEHOLDER, from)
            if (at < 0) return count
            count++
            from = at + PLACEHOLDER.length
        }
    }

    /** A preset whose text wraps the words in its place: exactly one placeholder and some text around it. */
    fun isTemplate(text: String): Boolean = placeholderCount(text) == 1 && text.replace(PLACEHOLDER, "").isNotBlank()

    /** [template]'s text with [original] in place of its placeholder. */
    fun wrap(template: String, original: String): String = template.replace(PLACEHOLDER, original)

    /** The placeholder put into [text] at [selection]; the text with it and the cursor after it. */
    fun insertPlaceholder(text: String, selection: Int): Pair<String, Int> {
        val at = selection.coerceIn(0, text.length)
        return (text.substring(0, at) + PLACEHOLDER + text.substring(at)) to (at + PLACEHOLDER.length)
    }

    /**
     * What [prompt] would be inside [template]: the words in its place, or null when [prompt] isn't that template
     * around something. A template with text before or after the placeholder is recognized by those.
     */
    fun unwrap(prompt: String, template: String): String? {
        if (!isTemplate(template)) return null
        val before = template.substringBefore(PLACEHOLDER)
        val after = template.substringAfter(PLACEHOLDER)
        if (prompt.length < before.length + after.length) return null
        if (!prompt.startsWith(before) || !prompt.endsWith(after)) return null
        return prompt.substring(before.length, prompt.length - after.length)
    }
}

/** One template around the words written: the saved prompt it came from, and its text as it was when put on. */
data class PromptBrick(val templateId: String, val name: String, val text: String)

/**
 * A prompt holding templates around the words written ([original]). [bricks] run from the outermost template to the
 * innermost; [text] is the whole prompt, [before] and [after] the template text on either side of the words. A
 * composition with no bricks left is the words baked into plain text: kept so the text isn't wrapped again by itself.
 */
data class PromptComposition(val original: String, val bricks: List<PromptBrick>) {
    val text: String get() = before + original + after
    val before: String get() = bricks.joinToString("") { it.text.substringBefore(PromptTemplates.PLACEHOLDER) }
    val after: String get() = bricks.reversed().joinToString("") { it.text.substringAfter(PromptTemplates.PLACEHOLDER) }

    /** A new template wrapped around everything; the outermost. */
    fun withTop(preset: PromptPreset): PromptComposition =
        copy(bricks = listOf(PromptBrick(preset.id, preset.name, preset.prompt)) + bricks)

    /** Without the template at [index]; when none is left, its text kept as the words written. */
    fun without(index: Int): PromptComposition {
        val left = bricks.filterIndexed { i, _ -> i != index }
        return if (left.isEmpty()) baked() else copy(bricks = left)
    }

    /** Split into plain words: what [text] is now, with no template around it. */
    fun baked(): PromptComposition = PromptComposition(text, emptyList())

    /** The template [preset] edited: its bricks take the new text and name; the words written stay. */
    fun withTemplate(preset: PromptPreset): PromptComposition =
        copy(bricks = bricks.map { if (it.templateId == preset.id) it.copy(name = preset.name, text = preset.prompt) else it })

    companion object {
        /** Depth of bricks kept for one prompt: past this the outer ones fall off (8 is past a sensible stack). */
        const val KEPT = 8

        /**
         * The composition [prompt] is, from [presets] (and their templates): [previous], when given, is what the prompt
         * was saved as. Same text → still that composition; anything else → the user edited it, so no composition
         * (and it isn't wrapped anew by itself). Without [previous] the text is read as templates around words.
         */
        fun compositionOf(prompt: String, presets: List<PromptPreset>, previous: PromptComposition? = null): PromptComposition? {
            if (previous != null) return previous.takeIf { it.text == prompt }
            if (prompt.isEmpty()) return null
            val templates = presets.filter { PromptTemplates.isTemplate(it.prompt) }
            if (templates.isEmpty()) return null
            val bricks = mutableListOf<PromptBrick>()
            var rest = prompt
            while (bricks.size < KEPT) {
                val (preset, inner) = templates
                    .mapNotNull { preset -> PromptTemplates.unwrap(rest, preset.prompt)?.takeIf { it.length < rest.length }?.let { preset to it } }
                    .maxByOrNull { it.second.length }
                    ?: break
                bricks += PromptBrick(preset.id, preset.name, preset.prompt)
                rest = inner
            }
            return if (bricks.isEmpty()) null else PromptComposition(rest, bricks)
        }
    }
}
