package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagCategory
import sh.hnet.comfychair.model.TagConstraints
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagSlot
import sh.hnet.comfychair.workflow.TagComposerEngine
import sh.hnet.comfychair.workflow.TagPick

/**
 * 道具格不再被两件「通用」道具占满。
 *
 * 三十二件里只有听诊器和润滑瓶标了通用，其余绑在具体玩法上。主戏只有一个，不匹配的全被
 * 挡掉，整格长年只剩那两件——实测两百次里占九成七，另外三十件一次都抽不到。
 */
class ToyDrawShareTest {

    private val generic = listOf("听诊器", "润滑瓶")
    private val specific = listOf("束缚绳", "口塞球", "肛塞")

    private fun engine(): TagComposerEngine {
        val library = TagLibrary(
            categories = listOf(
                TagCategory("people", "人数", "", listOf(TagSlot("count", "人数", listOf("单人女孩")))),
                TagCategory(
                    "sexAct", "性行为", "list",
                    slots = listOf(TagSlot("act", "动作", listOf("后入", "捆绑", "自慰")))
                ),
                TagCategory("toys", "性玩具", "", listOf(TagSlot("item", "道具", generic + specific))),
            ),
            constraints = TagConstraints(
                people = mapOf("单人女孩" to 1),
                toyActs = mapOf(
                    "听诊器" to listOf("通用"),
                    "润滑瓶" to listOf("通用"),
                    "束缚绳" to listOf("捆绑"),
                    "口塞球" to listOf("捆绑"),
                    "肛塞" to listOf("自慰")
                )
            ),
            sectionMode = true
        )
        return TagComposerEngine(library)
    }

    @Test
    fun anActWithoutItsOwnToyLeavesTheSlotEmptyMostOfTheTime() {
        val engine = engine()
        var blank = 0
        val seen = mutableMapOf<String, Int>()
        repeat(200) {
            val picks = mutableMapOf(
                "people.count" to TagPick("单人女孩", locked = true),
                "sexAct.act" to TagPick("后入", locked = true)
            )
            engine.randomize(picks)
            val toy = picks["toys.item"]?.value.orEmpty()
            if (toy.isEmpty()) blank++ else seen[toy] = (seen[toy] ?: 0) + 1
            assertTrue("空着以外只能是通用道具：$toy", toy.isEmpty() || toy in generic)
        }
        assertTrue("两百次里只有 $blank 次留空，通用道具还在占满整格", blank >= 120)
        seen.forEach { (toy, count) ->
            assertTrue("「$toy」出现 $count 次，通用道具仍然过密", count <= 60)
        }
    }

    @Test
    fun anActThatNamesAToyGetsExactlyThatToy() {
        val engine = engine()
        var matched = 0
        repeat(60) {
            val picks = mutableMapOf(
                "people.count" to TagPick("单人女孩", locked = true),
                "sexAct.act" to TagPick("捆绑", locked = true)
            )
            engine.randomize(picks)
            val toy = picks["toys.item"]?.value.orEmpty()
            if (toy in listOf("束缚绳", "口塞球")) matched++
            assertTrue("玩法点名道具时不该再塞通用道具：$toy", toy in listOf("束缚绳", "口塞球"))
        }
        assertTrue("点名的那两件要都抽得到，实际只命中 $matched", matched >= 55)
    }

    @Test
    fun noActAtAllKeepsTheOldBehaviour() {
        val engine = engine()
        var filled = 0
        repeat(60) {
            val picks = mutableMapOf(
                "people.count" to TagPick("单人女孩", locked = true),
                // 性行为关掉：没有主戏，道具格退回纯装饰。
                "sexAct.act" to TagPick("", ignored = true)
            )
            engine.randomize(picks)
            if (picks["toys.item"]?.value.orEmpty().isNotEmpty()) filled++
        }
        assertEquals("没有主戏时道具格仍是纯装饰，照旧每张都有", 60, filled)
    }

    @Test
    fun aHandPickedToyIsNeverCleared() {
        val engine = engine()
        repeat(40) {
            val picks = mutableMapOf(
                "people.count" to TagPick("单人女孩", locked = true),
                "sexAct.act" to TagPick("后入", locked = true),
                "toys.item" to TagPick("听诊器", locked = true)
            )
            engine.randomize(picks)
            assertEquals("听诊器", picks["toys.item"]?.value)
        }
    }

    /** 换玩法后走的是 repair 那条路：闸门漏在这里，道具就会从后门被塞回来。 */
    @Test
    fun changingTheActDoesNotRefillAGenericToyThroughRepair() {
        val engine = engine()
        var blank = 0
        repeat(120) {
            val picks = mutableMapOf(
                "people.count" to TagPick("单人女孩", locked = true),
                "sexAct.act" to TagPick("后入", locked = true),
                "toys.item" to TagPick("束缚绳", locked = true)
            )
            // 手工把锁摘掉，改玩法后交给 repair 重判。
            picks["toys.item"] = TagPick("束缚绳")
            engine.repair(picks)
            val toy = picks["toys.item"]?.value.orEmpty()
            if (toy.isEmpty()) blank++
            assertTrue("repair 又把道具塞回来了：$toy", toy.isEmpty() || toy in generic)
        }
        assertTrue("repair 每次都填一件通用道具，闸门没走进这条路：$blank", blank >= 70)
    }
}
