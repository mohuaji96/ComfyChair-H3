package sh.hnet.comfychair.workflow

/**
 * The prompt side of last-frame continuation.
 *
 * Two shapes exist in the wild: the structured prompts the H3 templates ship with
 * (`subject_definitions` / `summary` / `[Shot 1]`) and the free-form descriptions the official
 * examples use. The edit follows whichever one it is given instead of forcing a structure, and it
 * only ever adds the smallest line that names the frame.
 *
 * Ownership is the other half. The declaration this object writes and the one a user writes by
 * hand are the same sentence, so text alone cannot tell them apart: every edit reports what it
 * actually added, and [revert] removes only that. A hand-written line survives a switch-off.
 */
object H3Continuation {

    /** Returned when nothing was written, so the caller knows it owns no line. */
    const val NONE = -1

    /**
     * 早期版本给摘要首行加的标记。一张尾帧静态图不构成「续接」，所以不再写入；
     * 留着它只为把老稿子上那一行清掉。
     */
    private const val LEGACY_SUMMARY_FLAG = "[video continuation]"

    /** 正文用来标第一镜的写法；稿子里没有它，声明就不该指着这个编号说话。 */
    private const val SHOT_ONE = "[Shot 1]"

    private val DECLARED = Regex(
        """<Picture\s*(\d+)>\s+is\s+the\s+final\s+frame""",
        RegexOption.IGNORE_CASE
    )
    private val OUR_DECLARATION = Regex(
        """(?m)^<Picture\s*(\d+)>\s*is\s+the\s+final\s+frame\s+of\s+the\s+previous\s+segment[^\n]*\n?""",
        RegexOption.IGNORE_CASE
    )
    private val OUR_FREEFORM_ZH = Regex(
        """(?m)^<Picture \d+> 是上一段结尾的画面[^\n]*\n接着它继续[^\n]*\n?"""
    )
    // 写入时用的是 "final frame"，这里一直写的是 "last frame"，两个字对不上，于是英文自由
    // 文本那段关掉开关以后根本撤不掉：中文能撤、英文留在稿子里。
    private val OUR_FREEFORM_EN = Regex(
        """(?m)^<Picture \d+> is the final frame of the previous segment[^\n]*\nContinue from[^\n]*\n?""",
        RegexOption.IGNORE_CASE
    )
    /** 老稿子摘要首行那一行标记，清理旧数据时才用。 */
    private val LEGACY_SUMMARY_PREFIX = Regex("""(?m)^\[video continuation[^\]]*\] """)
    private val SECTION_AFTER_DEFINITIONS = Regex(
        """\n(?:summary|retention_analysis|detailed_description|overall_soundscape|non_diegetic_music):"""
    )

    /**
     * What one edit added: the picture it claimed, and whether it also flagged the summary.
     *
     * [flagged] 只对老稿子有意义——现在不再写摘要标记，新写的永远是 false。
     */
    data class Applied(
        val prompt: String,
        val declared: Int = NONE,
        val flagged: Boolean = false
    ) {
        val wrote: Boolean get() = declared != NONE || flagged
    }

    /**
     * The declaration, in the one wording every path uses.
     *
     * What it has to say is which frame this is, not what it happens to show: "providing the
     * starting composition, lighting, and pose" describes a reference picture, and a reference
     * picture is what the model then treats it as. Saying it *is* the first frame is a different
     * claim, and it is the one that keeps the clip from drifting off the frame we handed over.
     *
     * [shot] is the label the body uses for its first shot, when the prompt has one. A one-line
     * claim pointing at a label the body never uses would be worse than a general one, so the
     * caller passes null and this falls back to naming the opening shot in words.
     *
     * Kept on a single line: [revert] deletes the line it wrote, and a wrapped claim would only
     * lose its first line.
     */
    fun declaration(picture: Int, shot: String? = null): String {
        val first = if (shot != null) "$shot in the current segment" else "the opening shot"
        return "<Picture $picture> is the final frame of the previous segment and serves as the " +
            "exact first frame of $first, preserving the initial composition, camera " +
            "perspective, subject placement, pose, lighting, and scene state."
    }

    fun freeformLine(picture: Int, chinese: Boolean): String = if (chinese) {
        "<Picture $picture> 是上一段结尾的画面，也是本段开头那一镜的精确首帧，" +
            "保持原有构图、机位、主体位置、姿势、光线与场景状态。\n" +
            "接着它继续，正文只写下一步动作："
    } else {
        declaration(picture) + "\n" +
            "Continue from that frame, writing only the next action."
    }

    /** First final-frame claim in the prompt, whoever wrote it. */
    fun declaredPicture(prompt: String): Int? =
        DECLARED.find(prompt)?.groupValues?.get(1)?.toIntOrNull()

    /** 老稿子摘要首行还带着那一行标记没有；只在清理旧数据时用到。 */
    fun hasLegacySummaryFlag(prompt: String): Boolean = prompt.contains(LEGACY_SUMMARY_FLAG)

    /**
     * Adds the continuation claim, or leaves the prompt alone when [enabled] is false or a claim
     * for this picture is already there. The shape is decided by the prompt, not by us.
     */
    fun apply(
        prompt: String,
        picture: Int,
        enabled: Boolean,
        /** 界面是不是中文：稿子还空着的时候，没有别的信息可依据。 */
        interfaceChinese: Boolean = false
    ): Applied {
        if (!enabled) return Applied(prompt)
        if (declaredPicture(prompt) == picture) return Applied(prompt)

        if (!prompt.contains("subject_definitions:")) {
            val already = OUR_FREEFORM_ZH.containsMatchIn(prompt) ||
                OUR_FREEFORM_EN.containsMatchIn(prompt)
            if (already) return Applied(prompt)
            val chinese = looksChinese(prompt, interfaceChinese)
            return Applied(freeformLine(picture, chinese) + "\n\n" + prompt, picture)
        }

        // Another picture already claimed the final frame: two claims cancel each other out, so a
        // stale one is left for the user to fix rather than silently added to.
        if (declaredPicture(prompt) != null) return Applied(prompt)

        val shot = if (prompt.contains(SHOT_ONE)) SHOT_ONE else null
        // 摘要首行不再加标记：一张尾帧静态图不构成「续接」，加了反而在正文里多一句与画面不符的话。
        val out = insertInDefinitions(prompt, declaration(picture, shot))
        return Applied(out, picture)
    }

    /** Removes only the lines this object wrote, and nothing else. */
    fun revert(prompt: String, declared: Int, flagged: Boolean): String {
        if (declared == NONE && !flagged) return prompt
        var out = prompt
        if (declared != NONE) {
            // The two-line block goes first: the claim on its own is a prefix of it, and taking
            // the claim away first would leave the "Continue from …" line with nothing to match.
            out = OUR_FREEFORM_ZH.replace(out, "")
            out = OUR_FREEFORM_EN.replace(out, "")
            out = OUR_DECLARATION.replace(out) { match ->
                if (match.groupValues[1].toIntOrNull() == declared) "" else match.value
            }
        }
        // 早期版本写过的那一行也一并清掉：撤自己的声明时，稿子不该留着上一版加上去的标记。
        out = LEGACY_SUMMARY_PREFIX.replaceFirst(out, "")
        return out.replace(Regex("\n{3,}"), "\n\n").trim('\n')
    }

    /** Rewrites our declaration's picture number after the reference count changed. */
    fun renumber(prompt: String, from: Int, to: Int): String {
        if (from == to) return prompt
        var done = false
        return OUR_DECLARATION.replace(prompt) { match ->
            val number = match.groupValues[1].toIntOrNull()
            if (!done && number == from) {
                done = true
                match.value.replace("<Picture $from>", "<Picture $to>")
            } else {
                match.value
            }
        }
    }

    private fun insertInDefinitions(body: String, line: String): String {
        val header = body.indexOf("subject_definitions:")
        if (header < 0) return body
        val afterHeader = body.indexOf('\n', header)
        if (afterHeader < 0) return body + "\n" + line
        val nextSection = SECTION_AFTER_DEFINITIONS.find(body, afterHeader)
        val end = nextSection?.range?.first ?: body.length
        val section = body.substring(afterHeader + 1, end).trimEnd('\n')
        val rest = if (end < body.length) body.substring(end) else ""
        return body.substring(0, afterHeader + 1) + section + "\n" + line + rest
    }

    // An empty prompt has no language of its own, and it used to answer "not Chinese", so a
    // Chinese screen got an English line until the user typed something. Nothing in the text
    // can settle it then; the interface can.
    private fun looksChinese(text: String, interfaceChinese: Boolean): Boolean {
        val han = text.count { it in '一'..'鿿' }
        if (han == 0) return interfaceChinese
        return han * 20 > text.length
    }
}
