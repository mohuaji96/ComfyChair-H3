package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class H3ContinuationTest {

    private val structured = """
        subject_definitions:
        <Subject 1> is the woman from <Picture 1>
        <Subject 2> is the room from <Picture 3>

        summary:
        she walks in

        [Shot 1] she stops
    """.trimIndent()

    private val freeform = "A four second scene in a living room, the man stays silent."

    private val handWritten = structured.replace(
        "<Subject 2> is the room from <Picture 3>",
        "<Subject 2> is the room from <Picture 3>\n" +
            "<Picture 4> is the final frame of the previous segment, " +
            "providing the starting composition, lighting, and pose."
    )

    @Test
    fun addsOneDeclarationToTheDefinitionsSection() {
        val applied = H3Continuation.apply(structured, 4, true)
        assertTrue(applied.prompt.contains(H3Continuation.declaration(4, "[Shot 1]")))
        assertEquals(4, applied.declared)
        // 摘要首行不再挂「视频续接」：一张尾帧静态图不构成续接，那半句话比没有更误导。
        assertFalse(applied.flagged)
        assertFalse(applied.prompt.contains("[video continuation]"))
        assertTrue(applied.prompt.contains("summary:\nshe walks in"))
        assertEquals(1, Regex("is the final frame").findAll(applied.prompt).count())
        assertTrue(applied.prompt.indexOf("<Picture 4>") > applied.prompt.indexOf("subject_definitions:"))
        assertTrue(applied.prompt.indexOf("<Picture 4>") < applied.prompt.indexOf("summary:"))
    }

    @Test
    fun skipsAHandWrittenClaimAndOwnsNothing() {
        val applied = H3Continuation.apply(handWritten, 4, true)
        assertEquals(handWritten, applied.prompt)
        assertEquals(H3Continuation.NONE, applied.declared)
        assertFalse(applied.flagged)
        assertFalse(applied.wrote)
    }

    @Test
    fun revertKeepsAHandWrittenClaim() {
        assertEquals(
            handWritten,
            H3Continuation.revert(handWritten, H3Continuation.NONE, false)
        )
    }

    @Test
    fun revertRemovesOurOwnClaim() {
        val applied = H3Continuation.apply(structured, 4, true)
        val back = H3Continuation.revert(applied.prompt, applied.declared, applied.flagged)
        assertFalse(back.contains("<Picture 4>"))
        assertTrue(back.contains("<Subject 1> is the woman from <Picture 1>"))
        assertTrue(back.contains("[Shot 1] she stops"))
    }

    @Test
    fun anOldSummaryMarkerIsClearedWhenTheClaimGoes() {
        // 上一版在摘要首行写过 [video continuation]。现在不再写，但老稿子上那一行还得能清掉。
        val old = structured.replace("summary:\nshe walks in", "summary:\n[video continuation] she walks in")
        val applied = H3Continuation.apply(old, 4, true)
        val back = H3Continuation.revert(applied.prompt, applied.declared, applied.flagged)
        assertFalse(back.contains("[video continuation]"))
        assertTrue(back.contains("summary:\nshe walks in"))
    }

    @Test
    fun revertTouchesOnlyTheNumberItOwns() {
        val applied = H3Continuation.apply(structured, 6, true)
        // The user then adds a claim of their own for another picture.
        val edited = applied.prompt.replace(
            "<Subject 1> is the woman from <Picture 1>",
            "<Picture 3> is the final frame of the previous segment.\n" +
                "<Subject 1> is the woman from <Picture 1>"
        )
        val back = H3Continuation.revert(edited, 6, true)
        assertTrue(back.contains("<Picture 3> is the final frame"))
        assertFalse(back.contains("<Picture 6> is the final frame"))
    }

    @Test
    fun renameFollowsTheReferenceCount() {
        val applied = H3Continuation.apply(structured, 4, true)
        val renamed = H3Continuation.renumber(applied.prompt, 4, 6)
        assertTrue(renamed.contains("<Picture 6> is the final frame"))
        assertFalse(renamed.contains("<Picture 4> is the final frame"))
        assertEquals(1, Regex("is the final frame").findAll(renamed).count())
    }

    @Test
    fun freeformPromptGetsALeadingLineInItsOwnLanguage() {
        val en = H3Continuation.apply(freeform, 4, true)
        // Free text now names the frame too, so the model can tell which picture is the anchor.
        assertTrue(en.prompt.startsWith("<Picture 4> is the final frame of the previous segment"))
        assertTrue(en.prompt.contains("Continue from that frame"))
        assertEquals(4, en.declared)

        val zh = H3Continuation.apply("她推开门，走进昏暗的走廊，镜头跟随。", 4, true)
        assertTrue(zh.prompt.startsWith("<Picture 4> 是上一段结尾的画面"))
        val back = H3Continuation.revert(zh.prompt, zh.declared, zh.flagged)
        assertTrue(back.startsWith("她推开门"))
    }

    @Test
    fun disabledLeavesThePromptByteForByte() {
        val applied = H3Continuation.apply(structured, 4, false)
        assertEquals(structured, applied.prompt)
        assertFalse(applied.wrote)
    }

    @Test
    fun declaredPictureReportsWhoeverWroteIt() {
        assertEquals(4, H3Continuation.declaredPicture(handWritten))
        assertNull(H3Continuation.declaredPicture(structured))
    }

    @Test
    fun aStaleClaimForAnotherPictureIsNotAppendedTo() {
        val stale = handWritten
        val applied = H3Continuation.apply(stale, 6, true)
        assertEquals(stale, applied.prompt)
        assertFalse(applied.wrote)
    }

    @Test
    fun theClaimSaysItIsTheFirstFrameNotJustWhatItShows() {
        // 「提供开头的构图、光线与姿势」说的是这张图有什么；模型就把它当参考图用。
        // 要它当首帧，句子得说它「就是」第一帧。
        val applied = H3Continuation.apply(structured, 4, true)
        assertTrue(applied.prompt.contains("serves as the exact first frame"))
        assertFalse(applied.prompt.contains("providing the starting composition"))
    }

    @Test
    fun aPromptWithoutShotOneIsNotToldAboutShotOne() {
        // 稿子里没有那个镜头编号，声明却指着它说话，指向的就是空气。
        val noShot = structured.replace("[Shot 1] she stops", "")
        val applied = H3Continuation.apply(noShot, 4, true)
        assertTrue(applied.prompt.contains("the opening shot"))
        assertFalse(applied.prompt.contains("[Shot 1]"))
    }

    @Test
    fun aFreeformEnglishClaimCanBeTakenBack() {
        // 写入用的是 final frame，撤销却一直找 last frame，两个字对不上，英文那句撤不掉。
        val en = H3Continuation.apply(freeform, 4, true)
        val back = H3Continuation.revert(en.prompt, en.declared, en.flagged)
        assertEquals(freeform, back)
        assertFalse(back.contains("final frame"))
    }

    @Test
    fun aPromptThatAlreadyClaimsTheFrameIsNotWrittenTwice() {
        // 连拍提交前走的是 apply：正文里已经有一句尾帧说明，就原样交回去，不插第二句。
        assertEquals(handWritten, H3Continuation.apply(handWritten, 4, true).prompt)

        val once = H3Continuation.apply(freeform, 2, true).prompt
        assertEquals(once, H3Continuation.apply(once, 2, true).prompt)
        assertEquals(1, Regex("final frame of the previous segment").findAll(once).count())
    }

    @Test
    fun aChinesePromptIsNotDoubledInTheOtherLanguage() {
        val zh = "她推开门，走进走廊。"
        val once = H3Continuation.apply(zh, 2, true, interfaceChinese = true).prompt
        assertTrue(once.contains("<Picture 2> 是上一段结尾的画面"))
        assertEquals(once, H3Continuation.apply(once, 2, true, interfaceChinese = true).prompt)
    }

    @Test
    fun anEmptyPromptFollowsTheInterfaceLanguage() {
        // 空稿没有自己的语言，以前一律判成非中文，于是中文界面先给一句英文。
        val zh = H3Continuation.apply("", 1, true, interfaceChinese = true)
        assertTrue(zh.prompt.startsWith("<Picture 1> 是上一段结尾的画面"))
        val en = H3Continuation.apply("", 1, true, interfaceChinese = false)
        assertTrue(en.prompt.startsWith("<Picture 1> is the final frame of the previous segment"))
    }
}
