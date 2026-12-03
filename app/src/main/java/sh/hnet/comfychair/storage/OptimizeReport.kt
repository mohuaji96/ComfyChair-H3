package sh.hnet.comfychair.storage

/**
 * The change report the optimiser template asks the model to append after its prompt.
 *
 * Pure text in, pure text out: no Android types here on purpose, so every shape a model can
 * produce is testable without a device or a network call.
 *
 * The report is metadata. It must never reach the clipboard or the generate button, and the one
 * destructive thing this file does is cut it off the body — which is why [split] is tested against
 * the awkward shapes rather than only the happy one.
 */

/** What a report line is about. Two kinds are asked for; anything else is shown as written. */
enum class ChangeKind { CONFLICT, MERGE, OTHER }

/**
 * One report line.
 *
 * @param kind what the line is about
 * @param parts the pipe-separated fields; a conflict line carries deleted / against / reason
 */
data class ChangeRow(val kind: ChangeKind, val parts: List<String>) {
    /** 「无」 on a row means the model checked and found nothing, so it is not a count. */
    val isNone: Boolean
        get() = parts.firstOrNull()?.trim()?.let { it in NONE_WORDS } == true

    companion object {
        private val NONE_WORDS = setOf("无", "没有", "未发现", "none", "None", "—", "-", "/")
    }
}

/** A parsed report. [raw] is what the model wrote after the marker, kept for the history record. */
data class ChangeReport(val rows: List<ChangeRow>, val raw: String) {

    val conflicts: List<ChangeRow> get() = rows.filter { it.kind == ChangeKind.CONFLICT }
    val merges: List<ChangeRow> get() = rows.filter { it.kind == ChangeKind.MERGE }
    val notes: List<ChangeRow> get() = rows.filter { it.kind == ChangeKind.OTHER }

    /** Rows that actually happened; 「冲突：无」 and 「合并：无」 are information, not a count. */
    val conflictCount: Int get() = conflicts.count { !it.isNone }
    val mergeCount: Int get() = merges.count { !it.isNone }

    val isEmpty: Boolean get() = raw.isBlank()

    /**
     * One line for the history list, which renders a single ellipsised row.
     *
     * Older models answered with a single summary line and no bullets; that line is what they get
     * to keep rather than an empty note.
     */
    val summary: String
        get() {
            if (isEmpty) return ""
            if (conflictCount > 0 || mergeCount > 0) {
                return buildString {
                    if (conflictCount > 0) append("冲突 $conflictCount 处")
                    if (mergeCount > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("合并 $mergeCount 处")
                    }
                }
            }
            val firstNote = notes.firstOrNull()?.parts?.joinToString(" ").orEmpty().trim()
            if (firstNote.isNotBlank()) return firstNote
            // Rows that parsed but say nothing worth counting (「冲突：无」) should not be echoed;
            // only a block that produced no rows at all falls back to its own first line.
            return if (rows.isEmpty()) raw.lineSequence().firstOrNull().orEmpty().trim() else ""
        }
}

/** Body / one-line note / report block, as separated by [OptimizeReport.split]. */
data class ReportSplit(val body: String, val note: String, val detail: String)

object OptimizeReport {

    /** How many lines of one kind the caller shows before collapsing the rest. */
    const val MAX_PER_KIND = 6

    private val BULLET = Regex("""^\s*[-*•·]\s+(.*)$""")
    private val KEY_VALUE = Regex("""^([^:：]{1,8})[:：]\s*(.*)$""")

    /**
     * Cuts the report off [text] and returns the body without it.
     *
     * Everything from the marker line to the end is the report: a multi-line block that falls
     * through here would otherwise be pasted into the prompt box and sent to the server as part of
     * the prompt. A model that forgot the report simply yields an empty detail.
     */
    fun split(text: String): ReportSplit {
        val lines = text.lines()
        val cut = lines.indexOfFirst { isMarkerLine(it) }
        // A marker on the very first line cannot be a report appended to a body: cutting there
        // would empty the result box and hide the prompt inside the report. Leave the text alone.
        if (cut <= 0) return ReportSplit(text.trim(), "", "")
        // A fenced report leaves its opening ``` on the last body line; it is not prompt text.
        val body = trimTrailingFence(lines.subList(0, cut).joinToString("\n"))
        val detail = trimTrailingFence(
            lines.subList(cut, lines.size)
                .joinToString("\n")
                .let { stripMarker(it) }
        )
        return ReportSplit(body, parse(detail).summary, detail)
    }

    /** Parses a report block (already stripped of its marker) into rows. */
    fun parse(detail: String): ChangeReport {
        if (detail.isBlank()) return ChangeReport(emptyList(), "")
        val rows = detail.lineSequence().mapNotNull { line ->
            val bullet = BULLET.find(line)?.groupValues?.get(1)?.trim().orEmpty()
            // Prose after the marker is still information; keep it as an untagged line.
            val text = bullet.ifEmpty { line.trim() }
            // A fenced block contributes its ``` lines as rows otherwise.
            if (text.startsWith("```") || text.startsWith("~~~")) return@mapNotNull null
            if (text.isEmpty()) return@mapNotNull null
            val match = KEY_VALUE.find(text)
            if (match == null) {
                ChangeRow(ChangeKind.OTHER, listOf(text))
            } else {
                val key = match.groupValues[1].trim()
                val rest = match.groupValues[2].trim()
                when {
                    "冲突" in key || key.equals("conflict", true) || key.equals("conflicts", true) ->
                        ChangeRow(ChangeKind.CONFLICT, fields(rest))
                    "合并" in key || key.equals("merge", true) || key.equals("merged", true) ->
                        ChangeRow(ChangeKind.MERGE, fields(rest))
                    else -> ChangeRow(ChangeKind.OTHER, listOf(text))
                }
            }
        }.filter { it.parts.any { part -> part.isNotBlank() } }.toList()
        return ChangeReport(rows, detail.trim())
    }

    /** First [MAX_PER_KIND] of a group, plus the count of the ones left out. */
    fun cap(rows: List<ChangeRow>): Pair<List<ChangeRow>, Int> =
        if (rows.size <= MAX_PER_KIND) rows to 0 else rows.take(MAX_PER_KIND) to rows.size - MAX_PER_KIND

    /** Splits a conflict row's tail on the pipe the template asks for. */
    private fun fields(rest: String): List<String> =
        rest.split('|', '｜').map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf(rest.trim()) }

    /** Drops trailing blank lines and a dangling fence opener from a body. */
    private fun trimTrailingFence(text: String): String {
        val lines = text.lines().toMutableList()
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
        val last = lines.lastOrNull()?.trim().orEmpty()
        if (last == "```" || last == "~~~") lines.removeAt(lines.lastIndex)
        return lines.joinToString("\n").trim()
    }

    private fun isMarkerLine(line: String): Boolean {
        val t = line.trim().trimStart('#').trim()
        val lower = t.lowercase()
        return t.startsWith("[调整") || t.startsWith("【调整") ||
            t.startsWith("**调整") || t.startsWith("调整]") || t.startsWith("调整】") ||
            lower.startsWith("[changes]") || lower.startsWith("[change report]")
    }

    /** Drops the marker itself, keeping whatever the model wrote on the same line. */
    private fun stripMarker(block: String): String {
        val t = block.trimStart().trimStart('#').trimStart()
        val lower = t.lowercase()
        val body = when {
            t.startsWith("[调整") -> t.substringAfter(']', "")
            t.startsWith("【调整") -> t.substringAfter('】', "")
            t.startsWith("**调整") -> t.trimStart('*', ' ').removePrefix("调整").trimStart('*', ' ')
            t.startsWith("调整]") -> t.substringAfter(']', "")
            t.startsWith("调整】") -> t.substringAfter('】', "")
            lower.startsWith("[changes]") -> t.substringAfter(']', "")
            lower.startsWith("[change report]") -> t.substringAfter(']', "")
            else -> t
        }
        return body.trimStart(' ', '\t', ':', '：', '\n')
    }
}
