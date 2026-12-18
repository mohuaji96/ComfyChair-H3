package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagLibraryJson
import sh.hnet.comfychair.workflow.TagComposerEngine
import java.io.File

/** 677：新增词与分类的基本契约。 */
class Catalog677Test {

    private fun library(): TagLibrary? {
        val file = listOf(File("src/main/assets/tag_catalog.json"), File("app/src/main/assets/tag_catalog.json"))
            .firstOrNull { it.exists() }
        assumeTrue("tag_catalog.json not found", file != null)
        return TagLibraryJson.parse(file!!.readText(Charsets.UTF_8))
    }

    @Test
    fun breastDynamicWordsSitAfterTheSize() {
        val lib = library()!!
        val engine = TagComposerEngine(lib)
        val breasts = lib.category("breasts")!!
        listOf("随动作轻微晃动", "随动作剧烈晃动", "随呼吸起伏", "随动作弹动").forEach { word ->
            assertEquals(
                "罩杯 + 动态应读成两小节",
                "巨乳，$word",
                engine.phrase(breasts, mapOf("size" to "巨乳", "shape" to word))
            )
        }
    }

    @Test
    fun bodyReactionIsItsOwnCategoryWithGates() {
        val lib = library()!!
        val category = lib.category("bodyReaction")
        assertTrue("身体反应分类应存在", category != null)
        assertEquals(11, category!!.slots.first().pool.size)
        assertTrue("指甲陷入他的背部须有男方", "指甲陷入他的背部" in lib.constraints.maleOnly)
        assertTrue("喉咙收缩须有男方", "喉咙收缩" in lib.constraints.maleOnly)
        assertEquals(listOf("legs"), lib.constraints.regions["双腿颤抖"])
        assertTrue("界面顺序登记", "bodyReaction" in lib.uiOrder)
    }

    @Test
    fun newScenesCarrySupports() {
        val lib = library()!!
        val places = lib.category("scene")!!.slots.first().pool
        listOf("酒窖", "天文台", "房车", "摩天轮车厢", "瀑布洞穴", "树屋", "灯塔", "屋顶按摩浴缸").forEach {
            assertTrue("场景缺「$it」", it in places)
            assertTrue("「$it」没填场地支撑", lib.constraints.placeSupports[it]?.isNotEmpty() == true)
        }
        assertEquals(listOf("glass"), lib.constraints.sceneProps["房车"])
        assertEquals(listOf("water"), lib.constraints.sceneProps["屋顶按摩浴缸"])
    }

    /** 四份库的版本串统一跟随 App 版本，否则内置词库不会被判成新版。 */
    @Test
    fun fourCatalogsShareTheAppVersion() {
        val expected = BuildConfig.VERSION_NAME.removePrefix("v").substringBefore("-h3")
        listOf("tag_catalog.json", "tag_catalog_sfw.json", "story_catalog.json", "story_catalog_sfw.json").forEach { name ->
            val file = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name"))
                .firstOrNull { it.exists() }
            assumeTrue("$name not found", file != null)
            val root = org.json.JSONObject(file!!.readText(Charsets.UTF_8))
            assertEquals("$name 版本串", expected, root.optString("version"))
            val metaVersion = root.optJSONObject("meta")?.optString("version").orEmpty()
            if (metaVersion.isNotEmpty()) assertEquals("$name meta 版本串", expected, metaVersion)
        }
    }

    /** 新姿态与新口交细部动作不能同句。 */
    @Test
    fun newPosesDoNotShareASentenceWithOralDetailActs() {
        val lib = library()!!
        val pairs = lib.constraints.excludes.map { it.toSet() }.toSet()
        listOf("下犬式", "手推车式", "斗牛犬式", "跳蛙式").forEach { pose ->
            listOf(
                "一只手扶着阴茎根部", "舌尖绕着龟头打转", "嘴唇轻触龟头",
                "吮吸时双颊凹陷", "鼻尖埋进耻毛", "含着龟头抬眼看他"
            ).forEach { act ->
                assertTrue("$pose 与 $act 需互斥", setOf(pose, act) in pairs)
            }
        }
    }

    /** 「水下摄影」不在任何词池里，互斥表里留着它只会是永远不会命中的死规则。 */
    @Test
    fun deadUnderwaterExcludesStayGone() {
        val lib = library()!!
        val pools = lib.categories.flatMap { it.slots }.flatMap { it.pool }
        assertTrue("词池里又出现了「水下摄影」", "水下摄影" !in pools)
        assertTrue(
            "互斥表里又出现了「水下摄影」",
            lib.constraints.excludes.none { "水下摄影" in it }
        )
    }
}
