package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagCategory
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagSkipRule
import sh.hnet.comfychair.model.TagSlot
import sh.hnet.comfychair.workflow.TagComposerEngine
import sh.hnet.comfychair.workflow.TagDefaults
import sh.hnet.comfychair.workflow.TagPick

/**
 * 词库组合审计修复的回归用例：
 * - 被眼睛关掉（excluded）的词不再出现在提示词正文；
 * - 整段重抽时其他锁住的段在冲突修复里保持原样；
 * - 切档后新档的 defaultIgnored / defaultLocked 与默认版本判断立即生效。
 */
class TagComposerAuditFixTest {

    @Test
    fun `excluded words never reach the composed prompt`() {
        val library = TagLibrary(
            categories = listOf(
                TagCategory(
                    "top", "上衣", "",
                    listOf(TagSlot("type", "类型", listOf("衬衫", "卫衣"), excluded = listOf("衬衫")))
                ),
                TagCategory(
                    "pose", "姿势", "",
                    listOf(TagSlot("body", "姿势", listOf("站立")))
                )
            )
        )
        val engine = TagComposerEngine(library)
        val state = mutableMapOf(
            "top.type" to TagPick("衬衫", locked = true),
            "pose.body" to TagPick("站立", locked = true)
        )

        val prompt = engine.compose(state)

        assertFalse("被排除的词不能出现在正文里", prompt.contains("衬衫"))
        assertTrue(prompt.contains("站立"))
        assertTrue(engine.activeValues(state, library.category("top")!!).isEmpty())
    }

    @Test
    fun `a non excluded value in the same slot still reaches the prompt`() {
        val library = TagLibrary(
            categories = listOf(
                TagCategory(
                    "top", "上衣", "",
                    listOf(TagSlot("type", "类型", listOf("衬衫", "卫衣"), excluded = listOf("衬衫")))
                )
            )
        )
        val engine = TagComposerEngine(library)
        val state = mutableMapOf("top.type" to TagPick("卫衣", locked = true))

        assertTrue(engine.compose(state).contains("卫衣"))
    }

    @Test
    fun `rerolling one category with holdGroups leaves the locked section untouched by repair`() {
        val library = TagLibrary(
            categories = listOf(
                TagCategory(
                    "weather", "天气", "",
                    listOf(TagSlot("kind", "天气", listOf("暴雨")))
                ),
                TagCategory(
                    "prop", "道具", "",
                    slots = listOf(TagSlot("item", "道具", listOf("阳伞"))),
                    group = "wear"
                )
            ),
            skipRules = listOf(TagSkipRule(whenAny = listOf("暴雨"), skip = listOf("prop")))
        )
        val engine = TagComposerEngine(library)

        // 锁住的段（wear）在这一步冲突修复里不能被清掉
        val held = mutableMapOf(
            "weather.kind" to TagPick(""),
            "prop.item" to TagPick("阳伞")
        )
        engine.randomize(held, "weather", holdGroups = setOf("wear"))
        assertEquals("暴雨", held["weather.kind"]?.value)
        assertEquals("锁住的段必须原样保留", "阳伞", held["prop.item"]?.value)

        // 对照：不传 holdGroups 时旧行为会把冲突的段清掉
        val unheld = mutableMapOf(
            "weather.kind" to TagPick(""),
            "prop.item" to TagPick("阳伞")
        )
        engine.randomize(unheld, "weather")
        assertEquals("暴雨", unheld["weather.kind"]?.value)
        assertTrue(unheld["prop.item"]?.value.isNullOrEmpty())
    }

    @Test
    fun `a fresh profile applies its own defaults and records its defaults version`() {
        val sfw = TagLibrary(
            categories = listOf(
                TagCategory(
                    "toys", "玩具", "",
                    listOf(TagSlot("item", "玩具", listOf("束带口塞", "肛塞")))
                ),
                TagCategory(
                    "mood", "风格", "",
                    listOf(TagSlot("medium", "媒介", listOf("厚涂", "水彩")))
                )
            ),
            defaultIgnored = listOf("toys"),
            defaultLocked = listOf("mood"),
            version = "sfw-v1"
        )

        // 切进新档时该档还没有记录过 defaults 版本，必须重下一遍默认项。
        assertTrue(TagDefaults.needsReseed(sfw, ""))
        val seeded = TagDefaults.ignored(sfw, emptyMap())
        assertTrue(seeded.getValue("toys.item").ignored)
        assertEquals("", seeded.getValue("toys.item").value)
        assertEquals(listOf("mood"), TagDefaults.lockedToSeed(sfw, emptyMap()))

        // 同一份词库已经记过版本后不再重下。
        assertFalse(TagDefaults.needsReseed(sfw, "sfw-v1"))
    }
}
