package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.StoryLibraryJson
import sh.hnet.comfychair.workflow.StoryGenerator
import sh.hnet.comfychair.workflow.StoryPick
import java.io.File
import kotlin.random.Random

/**
 * 剧情组合的第一人称只是尾巴上一句交代，正文一个字不动。
 *
 * 这里守住四件事：关着的时候一个多余的字都没有；开了只多这一项，别处逐字相同；
 * 场上没有男的时这句不成立；交代排在最后，跟台词并列而不是各占一行。
 */
class StoryPovTest {

    private val marker = "可按男方第一人称视角改写"

    private fun storyFile(): File {
        val file = File("src/main/assets/story_catalog.json")
        assumeTrue(file.exists())
        return file
    }

    private fun generator(seed: Int = 11): StoryGenerator =
        StoryGenerator(StoryLibraryJson.parse(storyFile().readText(Charsets.UTF_8)), Random(seed))

    /** 一条完整的、有男方的选择；同一份选择反复渲染结果必须一样。 */
    private fun picks(cast: String = "mf"): Map<String, StoryPick> {
        val gen = generator()
        // 人数必须锁住：不锁的话重抽会顺手换一档，单人档跑着跑着就变成有一男一女了。
        val base = gen.emptyPicks() + (StoryGenerator.CAST to StoryPick(cast, locked = true))
        return gen.randomize(base).first
    }

    /** 正文（去掉最后那行交代）与交代项。 */
    private fun split(text: String): Pair<String, List<String>> {
        val cut = text.lastIndexOf("\n\n")
        if (cut < 0) return text to emptyList()
        val head = text.substring(0, cut)
        val tailLine = text.substring(cut + 2).trim().trimEnd('。')
        return head to tailLine.split("，").filter { it.isNotBlank() }
    }

    @Test
    fun offByDefaultAndAddsNothing() {
        val gen = generator()
        repeat(12) {
            val state = picks()
            val text = gen.compose(state, detail = true, dialogue = false)
            assertFalse(text, text.contains(marker))
        }
    }

    @Test
    fun onAddsOneNoteAndLeavesTheScriptUntouched() {
        val gen = generator()
        repeat(12) {
            val state = picks()
            val plain = gen.compose(state, detail = true, dialogue = false)
            val withPov = gen.compose(state, detail = true, dialogue = false, pov = true)
            assertTrue(withPov, withPov.contains(marker))
            // 正文逐字相同：开关只碰交代那一行。
            assertEquals(split(plain).first, split(withPov).first)
            val notes = split(withPov).second
            assertTrue(withPov, notes.contains(marker))
            assertFalse(withPov, notes.count { it == marker } > 1)
        }
    }

    @Test
    fun theNoteSitsLastAfterTheDialogueMark() {
        val gen = generator()
        repeat(8) {
            val text = gen.compose(picks(), detail = true, dialogue = true, pov = true)
            val notes = split(text).second
            assertTrue(text, notes.isNotEmpty())
            assertEquals(text, marker, notes.last())
            // 台词那个标记要在它前面，两项在同一行同一句里。
            assertTrue(text, notes.contains("有中文台词"))
        }
    }

    @Test
    fun noManOnStageMeansNoNote() {
        val gen = generator()
        for (cast in listOf("solo", "ff")) {
            repeat(6) {
                val text = gen.compose(picks(cast), detail = true, dialogue = false, pov = true)
                assertFalse("$cast: $text", text.contains(marker))
            }
        }
    }

    @Test
    fun theCatalogueSaysWhichCastsHaveAMan() {
        // 界面靠这一列判断开关能不能点，改词库时别把它弄丢。
        val library = StoryLibraryJson.parse(storyFile().readText(Charsets.UTF_8))
        assertTrue(library.casts.getValue("mf").male.isNotEmpty())
        assertTrue(library.casts.getValue("mff").male.isNotEmpty())
        assertTrue(library.casts.getValue("solo").male.isEmpty())
        assertTrue(library.casts.getValue("ff").male.isEmpty())
    }
}
