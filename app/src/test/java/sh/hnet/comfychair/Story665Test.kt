package sh.hnet.comfychair

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.StoryLibraryJson
import sh.hnet.comfychair.model.TagCategory
import sh.hnet.comfychair.model.TagConstraints
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagSlot
import sh.hnet.comfychair.workflow.StoryGenerator
import sh.hnet.comfychair.workflow.StoryPick
import sh.hnet.comfychair.workflow.TagComposerEngine
import sh.hnet.comfychair.workflow.TagPick
import java.io.File
import kotlin.random.Random

/**
 * 665：五官细节词进句尾名单；穿着三项不受题材年代过滤；
 * 场景组拆分后设施词不再乱入（乡村 + 网吧包间 + 正在等电梯）。
 */
class Story665Test {

    private fun storyFile(): File {
        val file = File("src/main/assets/story_catalog.json")
        assumeTrue(file.exists())
        return file
    }

    private fun generator(seed: Int = 7): StoryGenerator =
        StoryGenerator(StoryLibraryJson.parse(storyFile().readText(Charsets.UTF_8)), Random(seed))

    // ---------- 甲：五官细节词 ----------

    private val FACE_DETAIL_INPUT = listOf(
        "苍白美人黑眼圈", "湿漉漉的眼睛配着微张的唇", "立体轮廓", "精致五官",
        "圆脸配着冷淡的眼神", "素净冷白皮", "笑起来有个浅浅的酒窝", "娃娃脸",
        "苍白肤色浅青黑眼圈", "冷白皮薄唇", "小麦色肌肤健康感", "深眼窝高鼻梁",
        "鹅蛋脸柔美轮廓", "素颜圆脸", "混血感立体五官", "微肉脸颊", "窄脸尖下巴"
    )

    /** 五官细节词不进气质修饰语，整词落在人物句尾。 */
    @Test
    fun faceDetailLooksRenderAtClauseTail() {
        for (look in FACE_DETAIL_INPUT) {
            val library = TagLibrary(
                categories = listOf(
                    TagCategory("people", "人数", "", listOf(TagSlot("count", "人数", listOf("单人女孩")))),
                    TagCategory("race", "种族", "list", who = "female",
                        slots = listOf(TagSlot("kind", "种类", listOf("人类")))),
                    TagCategory("person", "形象", "person", who = "female",
                        slots = listOf(
                            TagSlot("look", "气质", listOf("清纯") + FACE_DETAIL_INPUT),
                            TagSlot("age", "年龄感", listOf("二十五岁"))
                        )),
                    TagCategory("top", "上衣", "list", slots = listOf(TagSlot("type", "款式", listOf("衬衫")))),
                ),
                constraints = TagConstraints(people = mapOf("单人女孩" to 1)),
                sectionMode = true
            )
            val picks = mapOf(
                "people.count" to TagPick("单人女孩", locked = true),
                "race.kind" to TagPick("人类", locked = true),
                "person.age" to TagPick("二十五岁", locked = true),
                "person.look" to TagPick(look, locked = true)
            )
            val text = TagComposerEngine(library).compose(picks)
            assertTrue("$look 没落到句尾：$text", text.endsWith("，$look") || text.contains("，$look。"))
            assertFalse("$look 混进了名词前：$text", text.contains("${look}女孩") || text.contains("${look}女性"))
        }
    }

    // ---------- 穿着年代豁免 ----------

    /** 古代/宫廷/武侠题材下穿着、袜子、鞋子仍有得选，且古风新词在场。 */
    @Test
    fun clothingIgnoresWorldEra() {
        val gen = generator()
        for (world in listOf("古代", "宫廷", "武侠", "民国", "修仙世界观")) {
            val picks = gen.emptyPicks() + (StoryGenerator.WORLD to StoryPick(world, locked = true))
            val outfits = gen.allowed(StoryGenerator.OUTFIT, picks)
            val socks = gen.allowed(StoryGenerator.SOCKS, picks)
            val shoes = gen.allowed(StoryGenerator.SHOES, picks)
            assertTrue("$world 穿着空了", outfits.size > 20)
            assertTrue("$world 袜子空了", socks.isNotEmpty())
            assertTrue("$world 鞋子空了", shoes.isNotEmpty())
        }
        val ancient = gen.emptyPicks() + (StoryGenerator.WORLD to StoryPick("宫廷", locked = true))
        val socks = gen.allowed(StoryGenerator.SOCKS, ancient)
        val shoes = gen.allowed(StoryGenerator.SHOES, ancient)
        listOf("白绫薄袜", "素白棉袜", "绣花香云袜", "云纹轻纱袜", "月白锦袜", "半透明薄纱袜", "流光云袜").forEach {
            assertTrue("宫廷缺袜 $it", it in socks)
        }
        listOf("踩着翘头履", "踩着珠履", "踩着锦缎短靴", "踩着黑色皂靴", "踩着鹿皮短靴", "踩着芒鞋", "踩着云头履", "踩着流光云履").forEach {
            assertTrue("宫廷缺鞋 $it", it in shoes)
        }
    }

    // ---------- 场景组拆分 ----------

    /** 「正在等电梯」已从日常池删除。 */
    @Test
    fun elevatorWordIsGone() {
        val lib = StoryLibraryJson.parse(storyFile().readText(Charsets.UTF_8))
        val chores = lib.pools["chore"].orEmpty().map { it.text }
        assertFalse("等电梯还在", "正在等电梯" in chores)
    }

    /** 网吧包间里不再出现电梯/储物间类日常；排队等位这类场所词仍在。 */
    @Test
    fun venueSceneNoLongerLeaksElevatorChores() {
        val gen = generator()
        val picks = gen.emptyPicks() + (StoryGenerator.PLACE to StoryPick("网吧包间", locked = true))
        val chores = gen.allowed(StoryGenerator.CHORE, picks)
        assertFalse("网吧里不该锁门", "正在锁门" in chores)
        assertFalse("网吧里不该搬东西", "正在搬东西" in chores)
        assertTrue("网吧里可以排队", "正在排队" in chores)
    }

    /** 全库词引用的组必须真实存在于场景池。 */
    @Test
    fun everyGroupReferenceResolves() {
        val lib = StoryLibraryJson.parse(storyFile().readText(Charsets.UTF_8))
        val valid = lib.pools["place"].orEmpty().flatMap { it.groups }.toSet()
        val bad = lib.pools.entries.flatMap { (pool, words) ->
            if (pool == "place") emptyList()
            else words.flatMap { w -> w.groups.filter { it != "*" && it !in valid } }
                .map { "${pool}:$it" }
        }
        assertTrue("无效组引用：$bad", bad.isEmpty())
    }
}
