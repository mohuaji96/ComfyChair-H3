package sh.hnet.comfychair

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagLibraryJson
import sh.hnet.comfychair.workflow.TagComposerEngine
import sh.hnet.comfychair.workflow.TagPick
import java.io.File

/**
 * 人物句的两处返工。
 *
 * 一、气质词原样贴名词：「御姐女孩」「妩媚勾人女孩」「风情万种女孩」。上一轮只处理了五官细节
 * 那一小撮，其余名词型气质一个没动。
 * 二、异族没有跟着人类一起改成「她是一位…」：种族特征排在句首，量词被挤到句子中间，成了
 * 「她是修长尖耳，银白长发，清冷出尘的一位二十五岁清纯女精灵」。
 *
 * 这一层是穷举式的：气质池、种族池整池逐词渲染，不再只挑几条样例。
 */
class TagClauseFixTest {

    private fun library(name: String = "tag_catalog.json"): TagLibrary {
        val file = File("src/main/assets/$name")
        assumeTrue(file.exists())
        return TagLibraryJson.parse(file.readText(Charsets.UTF_8))
    }

    private fun solo(picks: Map<String, TagPick>, name: String = "tag_catalog.json"): String {
        val lib = library(name)
        val pool = lib.constraints.peopleCount.filterValues { it <= 1 }.keys
        return TagComposerEngine(lib, pool).compose(picks.toMutableMap())
    }

    private fun pool(lib: TagLibrary, category: String, slot: String): List<String> =
        lib.category(category)?.slots?.firstOrNull { it.id == slot }?.pool.orEmpty()

    // ---------- 一、气质词 ----------

    /** 名词型与后缀型气质：光补「的」或补介词才成话，直接贴名词就是「御姐女孩」。 */
    private val NEEDS_CONNECTOR = listOf(
        "御姐", "狐狸精", "冷美人", "妩媚勾人", "风情万种", "熟女感", "少妇感",
        "勾人", "撩人", "风骚", "风情", "媚态", "贵族气质", "欲女", "熟女"
    )

    /**
     * 整池气质词逐词过一遍：每条都得真进句子，且不许裸贴在名词前。
     *
     * 日常档没有气质这一格（形象只有年龄与地域），只在成人档扫。
     */
    @Test
    fun everyLookWordReachesTheSentence() {
        listOf("tag_catalog.json", "tag_catalog_sfw.json").forEach { name ->
            val lib = library(name)
            val looks = pool(lib, "person", "look")
            if (looks.isEmpty()) return@forEach
            looks.forEach { look ->
                val text = solo(
                    mapOf(
                        "race.kind" to TagPick("人类", locked = true),
                        "person.age" to TagPick("二十五岁", locked = true),
                        "person.look" to TagPick(look, locked = true)
                    ),
                    name
                )
                assertTrue("$name 里「$look」没进句子：$text", text.contains(look))
                // 人物句收在名词上。以「女」收尾的气质自己就是名词（欲女、熟女），不必再要一个。
                if (!look.endsWith("女")) {
                    assertTrue(
                        "$name 里「$look」那句没有收在名词上：$text",
                        text.contains("女孩") || text.contains("女性") || text.contains(look + "的")
                    )
                }
                if (look in NEEDS_CONNECTOR) {
                    listOf("女孩", "女性").forEach { tail ->
                        assertFalse(
                            "$name 里「$look」直接贴了「$tail」：$text",
                            text.contains(look + tail)
                        )
                    }
                }
            }
        }
    }

    /** 三种接法各自挑一条，锁住具体写法，免得以后改回原样也能过。 */
    @Test
    fun eachLookFamilyKeepsItsOwnCollocation() {
        fun render(look: String) = solo(
            mapOf(
                "race.kind" to TagPick("人类", locked = true),
                "person.age" to TagPick("二十五岁", locked = true),
                "person.look" to TagPick(look, locked = true)
            )
        )
        assertTrue("御姐没接「范儿的」：${render("御姐")}", render("御姐").contains("御姐范儿的女孩"))
        assertTrue("狐狸精没接「似的」：${render("狐狸精")}", render("狐狸精").contains("狐狸精似的女孩"))
        assertTrue("冷美人没接「型的」：${render("冷美人")}", render("冷美人").contains("冷美人型的女孩"))
        assertTrue("风情万种没补「的」：${render("风情万种")}", render("风情万种").contains("风情万种的女孩"))
        assertTrue("风情没接「带着…的」：${render("风情")}", render("风情").contains("带着风情的女孩"))
        assertTrue("欲女叠成了「欲女女」：${render("欲女")}", render("欲女").contains("二十五岁的欲女"))
    }

    // ---------- 二、异族同句式 ----------

    /**
     * 整池种族逐词渲染：每个人物句都以「她是一位」起头，量词不许被种族特征挤到句中。
     */
    @Test
    fun everyRaceStartsWithTheClassifier() {
        val lib = library()
        val kinds = pool(lib, "race", "kind")
        assertTrue("种族池太小：$kinds", kinds.size >= 20)
        kinds.forEach { kind ->
            val text = solo(
                mapOf(
                    "race.kind" to TagPick(kind, locked = true),
                    "person.age" to TagPick("二十五岁", locked = true),
                    "person.look" to TagPick("清纯", locked = true)
                )
            )
            // 人类不写进句子，用「女孩 / 女性」收尾，这一条另算。
            if (kind == "人类") {
                assertTrue("人类那句没起对：$text", text.trimStart().startsWith("她是一位"))
                return@forEach
            }
            val line = text.lines().firstOrNull { it.contains(kind) }.orEmpty()
            assertTrue("「$kind」没进句子：$text", line.isNotEmpty())
            assertTrue("「$kind」这句没以「她是一位」起头：$line", line.trimStart().startsWith("她是一位"))
            assertFalse("「$kind」的量词被挤到句中：$line", line.contains("的一位"))
        }
    }

    /** 种族前置已经带「的」时，年龄不再补第二个。 */
    @Test
    fun thePossessiveIsNotDoubledAfterARaceLead() {
        listOf("精灵", "吸血鬼", "美人鱼", "亡灵").forEach { kind ->
            val text = solo(
                mapOf(
                    "race.kind" to TagPick(kind, locked = true),
                    "person.age" to TagPick("二十五岁", locked = true)
                )
            )
            assertFalse("「$kind」叠了两个「的」：$text", Regex("的的").containsMatchIn(text))
            assertFalse("「$kind」年龄前多了一个「的」：$text", text.contains("的二十五岁的"))
        }
    }

    // ---------- 三、同批次扫出来的两处 ----------

    /** 日常档的种族格是地域词（韩系面孔），同伴句不能写成「另一位女性是一位韩系面孔」。 */
    @Test
    fun aRegionalFaceCompanionStillTakesANoun() {
        val lib = library("tag_catalog_sfw.json")
        val pair = lib.constraints.peopleCount.filterValues { it == 2 }.keys
        assumeTrue("日常档没有两人档", pair.isNotEmpty())
        val text = TagComposerEngine(lib, pair).compose(
            mutableMapOf(
                "people.count" to TagPick(pair.first(), locked = true),
                "race.kind" to TagPick("韩系面孔", locked = true),
                "person.age" to TagPick("二十五岁", locked = true)
            )
        )
        assertFalse("同伴句把「面孔」当成了名词：$text", text.contains("孔，") || text.contains("面孔。"))
        assertTrue("同伴句没换成「韩系女性」：$text", text.contains("韩系女性"))
    }

    /** 句子里已经写着「戴着」，引擎再补一个就成了「戴着戴着时尚墨镜」。 */
    @Test
    fun noWornWordCarriesItsOwnVerb() {
        listOf("tag_catalog.json", "tag_catalog_sfw.json").forEach { name ->
            val lib = library(name)
            listOf("headwear", "jewelry", "toys", "propObject", "handProp").forEach { category ->
                lib.category(category)?.slots?.forEach { slot ->
                    slot.pool.forEach { word ->
                        listOf("戴着", "拿着", "穿着").forEach { verb ->
                            assertFalse(
                                "$name 的 $category.${slot.id}「$word」自带了「$verb」",
                                word.startsWith(verb)
                            )
                        }
                    }
                }
            }
        }
    }
}
