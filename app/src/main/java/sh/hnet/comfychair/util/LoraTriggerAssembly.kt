package sh.hnet.comfychair.util

import sh.hnet.comfychair.model.LoraSelection
import sh.hnet.comfychair.model.LoraTrigger

/**
 * Adds LoRA trigger words to a prompt at submission time.
 *
 * They are added here, not into the prompt field, because the library and story composers own their
 * text and a re-roll would overwrite anything typed into it. Here the words follow whatever the
 * prompt finally is, and the prompt the user sees stays what they wrote.
 */
object LoraTriggerAssembly {

    /**
     * [prompt] with [words] prepended before a comma and space, leaving out the ones it already contains.
     * Returns [prompt] untouched when nothing is left to add.
     */
    fun prepend(prompt: String, words: List<String>): String {
        val base = prompt.trim().trimStart(',', ' ', '\n')
        val missing = missingFrom(base, words)
        if (missing.isEmpty()) return prompt
        val addition = missing.joinToString(", ")
        return if (base.isEmpty()) addition else "$addition, $base"
    }

    /**
     * Preserved as an alias of [prepend]: triggers are uniformly placed at the start of the prompt.
     */
    fun append(prompt: String, words: List<String>): String = prepend(prompt, words)

    /**
     * Words from [triggers] that [prompt] doesn't already carry, in chain order.
     *
     * Chain order is the order the user reads on screen: the main chain, then high noise, then low
     * noise. Words are matched by whole token so `ohwx` doesn't count as already present inside
     * `ohwxyz`.
     */
    fun wordsFor(prompt: String, triggers: List<LoraTrigger>): List<String> =
        missingFrom(prompt.trim(), triggers.flatMap { it.activeWords })

    /** The words of the chains' selected LoRAs, in the given order. */
    fun triggersOf(chains: List<List<LoraSelection>>, lookup: (String) -> LoraTrigger): List<LoraTrigger> =
        chains.flatten()
            .filter { it.name.isNotBlank() }
            .map { lookup(it.name) }

    private fun missingFrom(prompt: String, words: List<String>): List<String> {
        if (words.isEmpty()) return emptyList()
        val haystack = prompt.lowercase()
        val seen = mutableSetOf<String>()
        return words.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { seen.add(it.lowercase()) }
            .filterNot { haystack.containsToken(it) }
            .toList()
    }

    /** True when [token] appears in the prompt on its own, not as part of a longer word. */
    private fun String.containsToken(token: String): Boolean {
        val needle = token.lowercase()
        var from = 0
        while (true) {
            val at = indexOf(needle, from)
            if (at < 0) return false
            val before = if (at == 0) null else this[at - 1]
            val afterIndex = at + needle.length
            val after = if (afterIndex >= length) null else this[afterIndex]
            if (!before.isWordChar() && !after.isWordChar()) return true
            from = at + 1
        }
    }

    /** Letters, digits and the separators trainers put inside a token (`ohwx_man`). */
    private fun Char?.isWordChar(): Boolean = this != null && (isLetterOrDigit() || this == '_' || this == '-')
}
