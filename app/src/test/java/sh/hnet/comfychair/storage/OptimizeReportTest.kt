package sh.hnet.comfychair.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The report is cut off the body, so the one thing these tests must prove is that the cut never
 * eats prompt text and never leaves report text behind. Everything else here is display shaping.
 */
class OptimizeReportTest {

    private val body = "2D anime illustration of a dormitory bedroom, morning light."

    @Test
    fun `no report leaves the body untouched`() {
        val split = OptimizeReport.split(body)
        assertEquals(body, split.body)
        assertEquals("", split.detail)
        assertEquals("", split.note)
    }

    @Test
    fun `multi line report is cut from the marker to the end`() {
        val text = """
            $body

            [调整]
            - 冲突：湿衣服 | 已完全赤裸 | 两者不能同时成立
            - 合并：晨光 / 暖光 → 清晨侧光
            - 未新增内容
        """.trimIndent()
        val split = OptimizeReport.split(text)
        assertEquals(body, split.body)
        assertTrue(split.body.contains("[调整]").not())
        assertTrue(split.body.contains("冲突").not())
        assertTrue(split.detail.startsWith("- 冲突："))
        assertEquals("冲突 1 处 · 合并 1 处", split.note)
    }

    @Test
    fun `full width brackets are recognised`() {
        val split = OptimizeReport.split("$body\n\n【调整】\n- 冲突：无\n")
        assertEquals(body, split.body)
        assertEquals("- 冲突：无", split.detail)
        assertEquals("", split.note)
    }

    @Test
    fun `markdown bold marker is recognised`() {
        val split = OptimizeReport.split("$body\n\n**调整**\n- 合并：a / b → c")
        assertEquals(body, split.body)
        assertEquals("- 合并：a / b → c", split.detail)
    }

    @Test
    fun `english markers are recognised`() {
        val split = OptimizeReport.split("$body\n\n[Changes]\n- Conflict: wet clothes | fully nude | cannot both hold")
        assertEquals(body, split.body)
        assertEquals(1, OptimizeReport.parse(split.detail).conflictCount)
    }

    @Test
    fun `report glued to the body without a blank line is still cut`() {
        val split = OptimizeReport.split("$body\n[调整]\n- 未新增内容")
        assertEquals(body, split.body)
        assertEquals("- 未新增内容", split.detail)
    }

    @Test
    fun `marker on the first line is not treated as a report`() {
        // Cutting here would empty the result box and hide the prompt inside the report.
        val text = "[调整]\n$body"
        val split = OptimizeReport.split(text)
        assertEquals(text.trim(), split.body)
        assertEquals("", split.detail)
    }

    @Test
    fun `detail keeps no marker and no leading blank lines`() {
        val split = OptimizeReport.split("$body\n\n\n[调整]\n\n- 未新增内容\n")
        assertEquals("- 未新增内容", split.detail)
    }

    @Test
    fun `prompt tags stay in the body because the runner splits before stripping`() {
        val split = OptimizeReport.split("<prompt>$body</prompt>\n\n[调整]\n- 未新增内容")
        assertEquals("<prompt>$body</prompt>", split.body)
        assertEquals("- 未新增内容", split.detail)
    }

    @Test
    fun `conflict none row is information not a count`() {
        val report = OptimizeReport.parse("- 冲突：无\n- 未新增内容")
        assertEquals(0, report.conflictCount)
        assertEquals(1, report.conflicts.size)
        assertTrue(report.conflicts.first().isNone)
        // The summary falls through to the other row, which is where the real information is.
        assertEquals("未新增内容", report.summary)
    }

    @Test
    fun `conflict row keeps its three fields`() {
        val report = OptimizeReport.parse("- 冲突：湿衣服 | 已完全赤裸 | 两者不能同时成立")
        val row = report.conflicts.single()
        assertEquals(listOf("湿衣服", "已完全赤裸", "两者不能同时成立"), row.parts)
    }

    @Test
    fun `conflict row with only a removed word still parses`() {
        val row = OptimizeReport.parse("- 冲突：多余的第三人").conflicts.single()
        assertEquals(listOf("多余的第三人"), row.parts)
    }

    @Test
    fun `empty field between pipes is dropped rather than shown as a gap`() {
        val row = OptimizeReport.parse("- 冲突：湿衣服 |  | 冲突").conflicts.single()
        assertEquals(listOf("湿衣服", "冲突"), row.parts)
    }

    @Test
    fun `more than six rows of one kind are capped`() {
        val block = (1..9).joinToString("\n") { "- 冲突：词$it | 彼$it | 原因$it" }
        val report = OptimizeReport.parse(block)
        assertEquals(9, report.conflicts.size)
        val (shown, hidden) = OptimizeReport.cap(report.conflicts)
        assertEquals(OptimizeReport.MAX_PER_KIND, shown.size)
        assertEquals(3, hidden)
    }

    @Test
    fun `prose without bullets is kept as an other row`() {
        val report = OptimizeReport.parse("删掉了湿衣服，因为和完全赤裸冲突。")
        assertEquals(1, report.notes.size)
        assertTrue(report.summary.isNotBlank())
    }

    @Test
    fun `old single line report becomes the summary and the detail`() {
        val split = OptimizeReport.split("$body\n[调整] 删掉了湿衣服和多余道具")
        assertEquals(body, split.body)
        assertEquals("删掉了湿衣服和多余道具", split.detail)
        assertEquals("删掉了湿衣服和多余道具", split.note)
    }

    @Test
    fun `summary counts both kinds when both happened`() {
        val split = OptimizeReport.split(
            "$body\n\n[调整]\n- 冲突：a | b | c\n- 冲突：d | e | f\n- 合并：g / h → i"
        )
        assertEquals("冲突 2 处 · 合并 1 处", split.note)
    }

    @Test
    fun `blank report block yields empty report`() {
        val report = OptimizeReport.parse("")
        assertTrue(report.isEmpty)
        assertEquals(0, report.rows.size)
    }

    @Test
    fun `body keeps its internal blank lines`() {
        val two = "$body\n\nSecond paragraph of the prompt."
        val split = OptimizeReport.split("$two\n\n[调整]\n- 未新增内容")
        assertEquals(two, split.body)
    }

    @Test
    fun `fenced report leaves no fence behind in the body`() {
        // The lite template used to ask for a fenced block; a fence opener left on the last body
        // line is not prompt text and must not be pasted into the prompt box.
        val text = "<prompt>$body</prompt>\n\n```\n[调整]\n- 未新增内容\n```"
        val split = OptimizeReport.split(text)
        assertEquals("<prompt>$body</prompt>", split.body)
        assertEquals("- 未新增内容", split.detail)
        assertEquals(0, OptimizeReport.parse(split.detail).rows.count { it.parts.any { p -> p.contains("```") } })
    }

    @Test
    fun `report after the closing prompt tag is reachable because the caller splits first`() {
        // The network layer cuts the report off the raw answer before it unwraps `<prompt>`;
        // this pins the shape it hands over, which is what the runner then parses.
        val raw = "<prompt>$body</prompt>\n\n[调整]\n- 冲突：湿衣服 | 已完全赤裸 | 不能同时成立"
        val split = OptimizeReport.split(raw)
        assertEquals("<prompt>$body</prompt>", split.body)
        assertEquals(1, OptimizeReport.parse(split.detail).conflictCount)
    }

    @Test
    fun `merge row saying none is not counted`() {
        // The model answers a merge check with 「- 合并：无」. That row is information, not one merge:
        // counting it made the header say 「合并 1 处」 above a body that read 「合并 无」.
        val report = OptimizeReport.parse("- 合并：无")
        assertEquals(1, report.merges.size)
        assertTrue(report.merges.first().isNone)
        assertEquals(0, report.mergeCount)
        assertEquals(0, report.conflictCount)
    }

    @Test
    fun `summary falls back to the note when both kinds say none`() {
        val split = OptimizeReport.split(
            "$body\n\n[调整]\n- 冲突：无\n- 合并：无\n- 未新增内容"
        )
        assertEquals("未新增内容", split.note)
    }
}
