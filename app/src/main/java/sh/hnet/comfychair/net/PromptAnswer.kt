package sh.hnet.comfychair.net

import sh.hnet.comfychair.storage.OptimizeReport

/** The prompt body and the change report, separated out of one model answer. */
data class AnswerSplit(val body: String, val report: String)

/**
 * Turns a raw chat-model answer into the prompt body plus its change report.
 *
 * Two things on this path eat the report, and both have done it before:
 *  - unwrapping `<prompt>…</prompt>` keeps only what is inside the tags, so a report written after
 *    the closing tag disappears;
 *  - taking the last fenced block takes the report itself when the model fences it.
 *
 * So the order is fixed: cut the report off the raw answer first, unwrap the body second. Pure
 * text in and out, no Android types, so the awkward shapes are testable without a device.
 */
object PromptAnswer {

    private val PROMPT_BLOCK = Regex("<prompt>([\\s\\S]*?)</prompt>", RegexOption.IGNORE_CASE)
    private val FENCE_BLOCK = Regex("```[a-zA-Z]*\\n([\\s\\S]*?)```")

    private val PREFIXES = listOf(
        "optimized prompt:", "prompt:", "here is the optimized prompt:",
        "优化后的提示词：", "优化后：", "提示词："
    )

    fun split(answer: String): AnswerSplit {
        val split = OptimizeReport.split(answer)
        return AnswerSplit(unwrap(split.body), split.detail)
    }

    /** Drops the wrappers a chat model likes to add even when told not to. */
    fun unwrap(text: String): String {
        var value = text.trim()
        PROMPT_BLOCK.find(value)?.let { return it.groupValues[1].trim() }
        // A model that ignores the wrapper usually still fences its final draft; the last
        // fence is the one it settled on, earlier ones are discarded attempts.
        lastFencedBlock(value)?.let { return it }
        value = value.removePrefix("```").removeSuffix("```").trim()
        value = Regex("^```[a-zA-Z]*\\n").replace(value, "").trim()
        val lower = value.lowercase()
        PREFIXES.firstOrNull { lower.startsWith(it) }?.let {
            value = value.substring(it.length).trim()
        }
        return value
    }

    private fun lastFencedBlock(text: String): String? {
        val matches = FENCE_BLOCK.findAll(text).toList()
        if (matches.isEmpty()) return null
        return matches.last().groupValues[1].trim().takeIf { it.isNotBlank() }
    }
}
