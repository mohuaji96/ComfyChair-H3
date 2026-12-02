package sh.hnet.comfychair.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * The words a LoRA needs in the prompt before it takes effect, as its own file records them.
 *
 * Read from the file's metadata ([Source.FETCHED]) or typed in by hand ([Source.MANUAL]).
 * [enabled] is the per-entry switch: off keeps the words on file but leaves them out of the prompt.
 */
data class LoraTrigger(
    val words: List<String> = emptyList(),
    val source: Source = Source.NONE,
    val enabled: Boolean = true,
    /** Why the last read failed; null once it succeeds. A file that records nothing is not a failure. */
    val failure: LoraTriggerRead.Failed? = null,
    /**
     * User-selected trigger words. If null, defaults to selecting the first word only.
     * When user toggles selections, this set holds the explicitly chosen words.
     */
    val selectedWords: Set<String>? = null
) {
    enum class Source { NONE, FETCHED, MANUAL }

    /** The words currently selected by the user, defaulting to the first word if untouched. */
    val effectiveSelectedWords: Set<String> get() {
        if (words.isEmpty()) return emptySet()
        return selectedWords ?: setOf(words.first())
    }

    /** The words this entry contributes when a job is submitted. */
    val activeWords: List<String> get() {
        if (!enabled || words.isEmpty()) return emptyList()
        val chosen = effectiveSelectedWords
        return words.filter { it in chosen }
    }

    fun toggleWord(word: String): LoraTrigger {
        val current = effectiveSelectedWords
        val next = if (word in current) current - word else current + word
        return copy(selectedWords = next)
    }

    /** Nothing recorded and nothing typed in yet. */
    val isEmpty: Boolean get() = words.isEmpty()

    companion object {
        /** Plain phrase written by Civitai and by the common trainer scripts. */
        private const val KEY_TRIGGER_PHRASE = "modelspec.trigger_phrase"
        /** Dataset folder → tag counts; the folder name is the trained token. */
        private const val KEY_TAG_FREQUENCY = "ss_tag_frequency"
        /** Civitai's own block, when it survived the download. */
        private const val KEY_CIVITAI = "civitai"
        private const val KEY_TRAINED_WORDS = "trainedWords"

        private const val MAX_WORDS = 16

        /** Kohya writes `<repeats>_<dataset>`; the repeats count is not part of the token. */
        private val DATASET_PREFIX = Regex("^\\d+[_-]")

        /**
         * Words from a `/view_metadata` response body, i.e. the file's `__metadata__` block.
         *
         * An empty list means the file records none. A body that isn't JSON throws, so a caller can
         * tell "nothing recorded" from "couldn't read".
         */
        fun parseMetadata(body: String): List<String> {
            val metadata = JSONObject(body)
            val found = mutableListOf<String>()

            metadata.optString(KEY_TRIGGER_PHRASE).takeIf { it.isNotBlank() }?.let { found += splitPhrase(it) }

            // Safetensors metadata holds strings only, so ss_tag_frequency arrives as JSON in a string
            openJson(metadata.opt(KEY_TAG_FREQUENCY))?.let { frequency ->
                frequency.keys().asSequence()
                    .sortedByDescending { key -> tagCount(frequency.optJSONObject(key)) }
                    .forEach { key -> datasetToken(key)?.let { found += it } }
            }

            openJson(metadata.opt(KEY_CIVITAI))?.optJSONArray(KEY_TRAINED_WORDS)?.let { trained ->
                for (i in 0 until trained.length()) {
                    trained.optString(i).takeIf { it.isNotBlank() }?.let { found += splitPhrase(it) }
                }
            }

            return dedupe(found)
        }

        /**
         * Words from LoRA Manager's own API (`/api/lm/loras/get-trigger-words`).
         *
         * That plugin keeps `civitai.trainedWords` in a sidecar `.metadata.json` beside the file —
         * including words the user typed in by hand — and the safetensors header often has none of
         * them. Entries may arrive as an array or as one comma-separated string, and a hand-typed
         * entry can hold several words. `null` means "nothing usable here": the plugin isn't
         * installed, the file isn't in its library, or it has no words. Callers then fall back to
         * the file's own `__metadata__`.
         */
        fun parseLoraManagerWords(body: String): List<String>? {
            val root = openJson(body) ?: return null
            if (!root.optBoolean("success", false)) return null
            val raw = when (val words = root.opt("trigger_words")) {
                is JSONArray -> (0 until words.length()).flatMap { i -> splitPhrase(words.optString(i)) }
                is String -> splitPhrase(words)
                else -> return null
            }
            return dedupe(raw).takeIf { it.isNotEmpty() }
        }

        /** A value that is either a nested object or the same object serialised into a string. */
        private fun openJson(value: Any?): JSONObject? = when (value) {
            is JSONObject -> value
            is String -> runCatching { JSONObject(value) }.getOrNull()
            else -> null
        }

        /** `ohwx man` for a phrase, one word for a token; blanks and bare counts are dropped. */
        private fun splitPhrase(phrase: String): List<String> =
            phrase.split(',', ';', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.toIntOrNull() == null }

        /** `10_ohwx_man` → `ohwx man`; a folder that is only a repeat count carries no token. */
        private fun datasetToken(folder: String): String? {
            val token = folder.replace(DATASET_PREFIX, "")
                .replace('_', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
            return token.takeIf { it.isNotEmpty() && it.toIntOrNull() == null }
        }

        /** How often the dataset was seen, so the most trained token is listed first. */
        private fun tagCount(tags: JSONObject?): Int {
            if (tags == null) return 0
            return tags.keys().asSequence().sumOf { tags.optInt(it, 0) }
        }

        /** Case-insensitive, order kept, capped so one bad file can't flood a prompt. */
        private fun dedupe(words: List<String>): List<String> {
            val seen = mutableSetOf<String>()
            val unique = mutableListOf<String>()
            for (word in words) {
                if (seen.add(word.lowercase())) unique += word
                if (unique.size >= MAX_WORDS) break
            }
            return unique
        }
    }
}

/**
 * What one read of a LoRA file's metadata came back with.
 */
sealed interface LoraTriggerRead {
    /** The file records these words. */
    data class Found(val words: List<String>) : LoraTriggerRead

    /** The file was read but records no words (most LoRAs never had any). */
    data object Empty : LoraTriggerRead

    /**
     * The read itself didn't work. [reason] picks the sentence the user sees and [detail] is the
     * technical part (an HTTP status, an exception name) shown after it.
     */
    data class Failed(val reason: Reason, val detail: String? = null) : LoraTriggerRead {
        enum class Reason { OFFLINE, HTTP, IO, PARSE }
    }
}
