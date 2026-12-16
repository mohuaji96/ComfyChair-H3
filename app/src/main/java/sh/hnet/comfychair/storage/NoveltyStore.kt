package sh.hnet.comfychair.storage

import android.content.Context

/**
 * Persists whether "Novelty" mode is enabled for the Creative template,
 * and extracts recent ideas from optimization history to avoid repetitive outputs.
 */
object NoveltyStore {

    private const val PREFS = "NoveltySettings"
    private const val KEY_ENABLED = "novelty_enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /**
     * Extracts up to [maxCount] recent visual ideas from the optimization history.
     */
    fun extractRecentIdeas(context: Context, maxCount: Int = 4): List<String> {
        val records = OptimizeHistoryStore.all(context).take(maxCount)
        if (records.isEmpty()) return emptyList()

        val ideaRegex = Regex("""^-\s*构思[：:]\s*(.+)$""", RegexOption.MULTILINE)

        return records.mapNotNull { record ->
            val match = ideaRegex.find(record.detail)
            val idea = match?.groupValues?.get(1)?.trim()
            when {
                !idea.isNullOrBlank() -> idea
                record.note.isNotBlank() && !record.note.contains("无冲突") -> record.note.take(60)
                record.input.isNotBlank() -> record.input.take(40)
                else -> null
            }
        }.filter { it.isNotBlank() }.distinct()
    }

    /**
     * Appends an anti-repetition constraint block to the prompt rules when recent ideas exist.
     */
    fun appendNoveltyConstraint(rules: String, ideas: List<String>): String {
        if (ideas.isEmpty()) return rules
        val listText = ideas.mapIndexed { index, idea -> "${index + 1}. $idea" }.joinToString("\n")
        return rules + "\n\n" +
            "================================================================\n" +
            "NOVELTY & ANTI-REPETITION CONSTRAINT (强制新鲜感避重要求)\n" +
            "================================================================\n" +
            "以下是你最近在本次会话或近期历史中已使用过的画面构思：\n" +
            "$listText\n\n" +
            "在本次创作中，请坚决避开上述已出现的构思、动作关系、色彩基调与视角套路，换一套完全不同的视觉切入点，带来新鲜感！\n"
    }
}
