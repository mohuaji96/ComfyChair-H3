package sh.hnet.comfychair.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.storage.OptimizeReport

/**
 * Chain-level cases for the whole way out of a chat model: raw answer → body + report.
 *
 * The inputs are the shapes models actually returned, not tidy ones. Every case here failed at
 * some point in a shipped build, so this file is the guard, not decoration.
 */
class PromptAnswerTest {

    private val body = "A wide interior 2D anime background of a dormitory bedroom, morning light."

    @Test
    fun `lite answer keeps the report that comes after the closing prompt tag`() {
        // The shipped bug: unwrapping first returned only what sat inside `<prompt>`, so the
        // report the template asked for never reached the box.
        val answer = """
            <prompt>$body</prompt>

            [调整]
            - 冲突：湿衣服 | 已完全赤裸 | 两者不能同时成立
            - 合并：晨光 / 暖光 → 清晨侧光
            - 未新增内容
        """.trimIndent()
        val split = PromptAnswer.split(answer)
        assertEquals(body, split.body)
        assertTrue(split.body.contains("<prompt>").not())
        val report = OptimizeReport.parse(split.report)
        assertEquals(1, report.conflictCount)
        assertEquals(1, report.mergeCount)
        assertEquals("冲突 1 处 · 合并 1 处", report.summary)
    }

    @Test
    fun `fenced prompt plus fenced report neither leaks the fence nor loses the report`() {
        val answer = """
            Here is the optimized prompt:

            ```
            $body
            ```

            ```
            [调整]
            - 未新增内容
            ```
        """.trimIndent()
        val split = PromptAnswer.split(answer)
        assertEquals(body, split.body)
        assertTrue(split.body.startsWith("```").not())
        assertEquals("- 未新增内容", split.report)
    }

    @Test
    fun `long template answer without tags keeps body and report apart`() {
        val answer = "$body\n\n[调整]\n- 冲突：多余的第三人 | 两人构图 | 人数不符\n- 未新增内容"
        val split = PromptAnswer.split(answer)
        assertEquals(body, split.body)
        assertEquals(1, OptimizeReport.parse(split.report).conflictCount)
    }

    @Test
    fun `preamble before a bare body is still stripped`() {
        val split = PromptAnswer.split("optimized prompt:\n$body")
        assertEquals(body, split.body)
        assertEquals("", split.report)
    }

    @Test
    fun `answer with no report yields an empty report and an untouched body`() {
        val split = PromptAnswer.split("<prompt>$body</prompt>")
        assertEquals(body, split.body)
        assertEquals("", split.report)
    }

    @Test
    fun `report written before the body is not cut away`() {
        // A model that puts the report first must not cost the user the prompt.
        val answer = "[调整]\n- 未新增内容\n\n$body"
        val split = PromptAnswer.split(answer)
        assertTrue(split.body.contains(body))
    }

    @Test
    fun `chatter after the report is dropped with it`() {
        val answer = "$body\n\n[调整]\n- 未新增内容\n\nHope this helps."
        val split = PromptAnswer.split(answer)
        assertEquals(body, split.body)
        assertTrue(split.report.contains("Hope this helps."))
    }

    @Test
    fun `empty answer stays empty instead of throwing`() {
        val split = PromptAnswer.split("")
        assertEquals("", split.body)
        assertEquals("", split.report)
    }
}
