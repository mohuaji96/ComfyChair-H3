package sh.hnet.comfychair

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The templates ask for two things at once — the prompt body, and a change report appended to it —
 * and the models weight whatever comes last and whatever sounds like a hard stop.
 *
 * Both ways this went wrong before are pinned here, because both shipped: a "only the prompt"
 * line that contradicts the report, and a fenced report block that the answer unwrapper takes for
 * the prompt itself. A contradiction in a template is invisible in review and silent at runtime,
 * so it is checked mechanically.
 */
class PromptTemplateReportConsistencyTest {

    private fun builtIn(name: String): String {
        val file = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name"))
            .firstOrNull { it.exists() }
        assumeTrue("asset $name not reachable from the test working dir", file != null)
        return file!!.readText(Charsets.UTF_8)
    }

    /** Lines that tell the model the prompt is all it may write. */
    private fun hardStopLines(body: String): List<String> = body.lines().filter { line ->
        val l = line.lowercase()
        (l.contains("only the prompt") || l.contains("only 提示词") || l.contains("只输出提示词")) &&
            !l.contains("report") && !l.contains("调整")
    }

    @Test
    fun `lite template never says the prompt alone is the whole answer`() {
        val body = builtIn("prompt_expert_lite.md")
        val offenders = hardStopLines(body)
        assertTrue("lite template contradicts its own report section: $offenders", offenders.isEmpty())
    }

    @Test
    fun `long template never says the prompt alone is the whole answer`() {
        val body = builtIn("prompt_expert.md")
        val offenders = hardStopLines(body)
        assertTrue("long template contradicts its own report section: $offenders", offenders.isEmpty())
        // A8 is the section that used to forbid anything around the body; it has to carry the
        // exception itself, or the report section at the bottom of the file loses.
        val a8 = body.substringAfter("A8)").substringBefore("A9)")
        assertTrue("A8 lost its change-report exception: $a8", a8.contains("调整"))
    }

    @Test
    fun `both templates ask for the report as plain lines, never fenced`() {
        listOf("prompt_expert_lite.md", "prompt_expert.md").forEach { name ->
            val body = builtIn(name)
            assertTrue("$name has no change report section", body.contains("CHANGE REPORT"))
            val reportStart = body.indexOf("CHANGE REPORT")
            val tail = body.substring(reportStart)
            val fenced = Regex("```[\\s\\S]{0,80}?\\[调整\\]").containsMatchIn(tail)
            assertTrue("$name wraps the report in a code fence", !fenced)
        }
    }

    @Test
    fun `both templates tell the model the closing tag does not end the answer`() {
        val lite = builtIn("prompt_expert_lite.md")
        assertTrue(
            "lite template must not leave the model free to stop at </prompt>",
            lite.contains("does not end the answer")
        )
        val long = builtIn("prompt_expert.md")
        assertTrue(
            "long template must say the report follows the body",
            long.contains("[调整]") && long.contains("未新增内容")
        )
    }

    @Test
    fun `the report grammar keeps a conflict line even when nothing conflicted`() {
        listOf("prompt_expert_lite.md", "prompt_expert.md").forEach { name ->
            val body = builtIn(name)
            assertTrue("$name lost the literal none-conflict line", body.contains("冲突：无"))
            assertTrue("$name lost the trailing marker line", body.contains("未新增内容"))
        }
    }
}
