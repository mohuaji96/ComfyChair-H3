package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagLibraryJson
import sh.hnet.comfychair.workflow.TagComposerEngine
import sh.hnet.comfychair.workflow.TagPick
import java.io.File

/**
 * 一男两女只能画出两位女性：动作词自己点到的同伴改用「其中一位是…」接上，
 * 不再另起一个「另一位女性是…」，文字里的人数必须刚好等于人数档。
 */
class MultiWomanHeadcountTest {

    private fun library(): TagLibrary {
        val file = File("src/main/assets/tag_catalog.json")
        assumeTrue(file.exists())
        return TagLibraryJson.parse(file.readText(Charsets.UTF_8))
    }

    private fun prompts(library: TagLibrary, people: String, rounds: Int): List<String> {
        val engine = TagComposerEngine(library)
        return (1..rounds).map {
            val picks = mutableMapOf<String, TagPick>("people.count" to TagPick(people, locked = true))
            engine.randomize(picks)
            engine.compose(picks)
        }
    }

    private fun occurrences(text: String, word: String): Int = Regex(Regex.escape(word)).findAll(text).count()

    // 同伴句可能被同一行的「另一位女性是…」串在一起，按出现次数数而不是按行数。
    private fun companionsIn(text: String): Int =
        occurrences(text, "其中一位是") + occurrences(text, "另一位女性是") + occurrences(text, "另一位是")

    private fun newCompanionsIn(text: String): Int = occurrences(text, "另一位女性是")

    @Test
    fun womenInTheTextMatchTheCast() {
        val library = library()
        val constraints = library.constraints
        for (people in listOf(
            "单人女孩", "两个女孩", "三个女孩", "四个女孩", "五个女孩",
            "一男一女", "一男两女", "一男三女", "一男多女"
        )) {
            val crowd = constraints.peopleCount[people] ?: continue
            val women = crowd - if (people in constraints.malePeople) 1 else 0
            prompts(library, people, 60).forEach { text ->
                val actWomen = constraints.actWomen.entries.firstOrNull { text.contains(it.key) }?.value ?: 0
                val companions = companionsIn(text)
                val fresh = newCompanionsIn(text)
                // 动作词自带几位就把这几位先算上，其余靠「另一位女性是…」一个个点名。
                val written = 1 + (actWomen - 1).coerceAtLeast(0) + fresh
                assertEquals(
                    "$people 文字里写了 $written 位女性（动作词 $actWomen 位、同伴 $companions 句、其中新起 $fresh 句），应为 $women：\n$text",
                    women, written
                )
                // 动作词点到的同伴都被「其中一位是 / 另一位是」接住，不会被新起人物。
                assertEquals("$people 新起的同伴数不对：\n$text", fresh, companions - (actWomen - 1).coerceAtLeast(0))
            }
        }
    }

    @Test
    fun aTwoWomanCastNeverGetsTheThreeWomanAct() {
        prompts(library(), "一男两女", 120).forEach { text ->
            assertFalse("一男两女出现了三位女性的动作词：\n$text", text.contains("三名女性围站在他身前"))
        }
    }

    @Test
    fun aOneWomanCastNeverGetsTheTwoFaceAct() {
        prompts(library(), "一男一女", 150).forEach { text ->
            assertFalse("一男一女出现了两张脸的动作词：\n$text", text.contains("两张脸同时凑近他的胯间"))
        }
    }

    @Test
    fun aTwoWomanActTakesTheDirectCompanion() {
        val library = library()
        val prompts = prompts(library, "一男两女", 120)
        val hit = prompts.firstOrNull { text ->
            library.constraints.actWomen.any { (word, n) -> n == 2 && text.contains(word) }
        }
        assumeTrue("这一批没抽到自带两位女性的动作词", hit != null)
        val text = hit!!
        assertEquals("动作词自带两位女性时同伴要用「其中一位是」接：\n$text", 1, companionsIn(text))
        assertFalse("不该再新起一位女性：\n$text", text.contains("另一位女性是"))
    }
}
