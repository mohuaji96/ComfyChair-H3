package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagLibraryJson
import sh.hnet.comfychair.workflow.RequirementFiller
import java.io.File

/**
 * 词库里的每一条规则都得指得着东西。
 *
 * 改词条时最容易漏的是「周边表」：把「腰部以上特写」改成「腰部特写」，互斥组里写的还是旧名，
 * 规则不报错、只是从此不生效；把分类删了，`promptTiers` 里还挂着它的 id，也没有人会发现。
 * 这些都属于静默失效，只有机器扫一遍才能拦住，所以把它们做成断言。
 *
 * 判据都对着引擎里的实际用法写，不是照着字段名猜的：
 * - 互斥组由 conflicts() 比对选中值，所以组里必须是词；
 * - 跳过规则的 skip / from 既可以是分类 id，也可以写成 `分类.槽`（slotGates 收带点的那部分），
 *   whenAny 与 skipWords 必须是词；
 * - requires 的值由 RequirementFiller 解析，`分类:词` 锁分类、`分类:` 只要该类有款式、
 *   裸词按后缀匹配（names 用的是 endsWith），所以「有词以它结尾」才算成立；
 * - wordAliases 是旧词到新词的迁移表，键本来就不在库里，只有值必须落在库里。
 */
class CatalogReferenceTest {

    private fun lib(name: String): TagLibrary {
        val file = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name"))
            .firstOrNull { it.exists() }
        assumeTrue("$name not found", file != null)
        return TagLibraryJson.parse(file!!.readText(Charsets.UTF_8))
    }

    private val libraries get() = listOf("tag_catalog.json", "tag_catalog_sfw.json")

    private fun words(library: TagLibrary): Set<String> =
        library.categories.flatMap { category -> category.slots.flatMap { it.pool } }.toSet()

    private fun slotKeys(library: TagLibrary): Set<String> =
        library.categories.flatMap { category ->
            category.slots.map { "${category.id}.${it.id}" }
        }.toSet()

    /** 「分类」与「分类.槽」两种写法都合法，返回值里非法的那几个。 */
    private fun badTargets(library: TagLibrary, targets: List<String>): List<String> {
        val cats = library.categories.map { it.id }.toSet()
        val slots = slotKeys(library)
        return targets.filter { it !in cats && it !in slots }
    }

    @Test
    fun categoriesAndSlotsAreWellFormed() {
        for (name in libraries) {
            val library = lib(name)
            val seen = mutableSetOf<String>()
            library.categories.forEach { category ->
                assertTrue("$name：分类 ${category.id} 重复", seen.add(category.id))
                assertTrue("$name：${category.id} 没有槽", category.slots.isNotEmpty())
                val slotIds = mutableSetOf<String>()
                category.slots.forEach { slot ->
                    assertTrue("$name：${category.id} 的槽 ${slot.id} 重复", slotIds.add(slot.id))
                    assertTrue("$name：${category.id}.${slot.id} 是空池", slot.pool.isNotEmpty())
                    assertEquals(
                        "$name：${category.id}.${slot.id} 有重复词",
                        slot.pool.size,
                        slot.pool.toSet().size
                    )
                }
            }
        }
    }

    @Test
    fun everyMutexMemberIsARealWord() {
        for (name in libraries) {
            val library = lib(name)
            val all = words(library)
            library.mutex.forEachIndexed { index, group ->
                assertTrue("$name：互斥组 $index 少于两个词，抽取时会被丢掉", group.size >= 2)
                assertEquals("$name：互斥组 $index 有重复项", group.size, group.toSet().size)
                val dead = group.filter { it !in all }
                assertTrue("$name：互斥组 $index 里有词库里已经没有的词 $dead", dead.isEmpty())
            }
        }
    }

    @Test
    fun everySkipRulePointsAtSomething() {
        for (name in libraries) {
            val library = lib(name)
            val all = words(library)
            library.skipRules.forEachIndexed { index, rule ->
                val deadTrigger = rule.whenAny.filter { it !in all }
                assertTrue("$name：跳过规则 $index 的触发词不在库里 $deadTrigger", deadTrigger.isEmpty())
                val deadWord = rule.skipWords.filter { it !in all }
                assertTrue("$name：跳过规则 $index 要压的词不在库里 $deadWord", deadWord.isEmpty())
                assertTrue(
                    "$name：跳过规则 $index 的目标无效 ${badTargets(library, rule.skip)}",
                    badTargets(library, rule.skip).isEmpty()
                )
                assertTrue(
                    "$name：跳过规则 $index 的来源无效 ${badTargets(library, rule.from)}",
                    badTargets(library, rule.from).isEmpty()
                )
            }
        }
    }

    @Test
    fun perWordTablesOnlyNameWordsThatExist() {
        for (name in libraries) {
            val library = lib(name)
            val all = words(library)
            val constraints = library.constraints
            val tables = mapOf(
                "posture" to constraints.posture.keys,
                "place" to constraints.place.keys,
                "gaze" to constraints.gaze.keys,
                "people" to constraints.people.keys,
                "peopleCount" to constraints.peopleCount.keys,
                "frameHides" to constraints.frameHides.keys,
                "frameHidesCategories" to constraints.frameHidesCategories.keys,
                "requires" to constraints.requires.keys,
                "regions" to constraints.regions.keys
            )
            tables.forEach { (table, keys) ->
                val dead = keys.filter { it !in all }
                assertTrue("$name：$table 里挂着已删的词 $dead", dead.isEmpty())
            }
            val lists = mapOf(
                "maleOnly" to constraints.maleOnly,
                "exactPeople" to constraints.exactPeople,
                "soloPose" to constraints.soloPose,
                "scenePoses" to constraints.scenePoses,
                "hairState" to constraints.hairState,
                "onePiece" to constraints.onePiece,
                "onePieceBottom" to constraints.onePieceBottom,
                "malePeople" to constraints.malePeople
            )
            lists.forEach { (table, value) ->
                val dead = value.filter { it !in all }
                assertTrue("$name：$table 里挂着已删的词 $dead", dead.isEmpty())
            }
            // soloOnlySlots 存的是「分类.槽」，不是词。
            assertTrue(
                "$name：soloOnlySlots 指向不存在的槽 ${badTargets(library, constraints.soloOnlySlots)}",
                badTargets(library, constraints.soloOnlySlots).isEmpty()
            )
        }
    }

    @Test
    fun everyPrerequisiteCanBeMetBySomeWord() {
        for (name in libraries) {
            val library = lib(name)
            library.constraints.requires.forEach { (word, needs) ->
                assertTrue("$name：「$word」一条前提都没有", needs.isNotEmpty())
                needs.forEach { entry ->
                    val scope = RequirementFiller.needCategory(entry)
                    val need = RequirementFiller.needWord(entry)
                    if (scope != null) {
                        assertTrue(
                            "$name：「$word」要求 $entry，但没有 $scope 这个分类",
                            library.category(scope) != null
                        )
                    }
                    // `分类:` 只要求这一类有款式，不点名具体词，属于合法写法。
                    if (need.isEmpty()) return@forEach
                    val pool = library.categories
                        .filter { scope == null || it.id == scope }
                        .flatMap { category -> category.slots.flatMap { it.pool } }
                    val met = pool.any { RequirementFiller.names(it, need) }
                    assertTrue("$name：「$word」要求 $entry，词库里没有任何词能满足", met)
                }
            }
        }
    }

    @Test
    fun framingHidesOnlyDeclaresKnownRegions() {
        for (name in libraries) {
            val library = lib(name)
            val constraints = library.constraints
            // 区域名的两个来源都要算：regions 是逐词声明，categoryRegions 是整类默认，
            // 渲染时的 regionsOf 把两者一起当合法区域。
            val regions = (
                constraints.regions.values.flatten() + constraints.categoryRegions.values.flatten()
                ).toSet()
            constraints.frameHides.forEach { (word, hidden) ->
                val unknown = hidden.filter { it !in regions }
                assertTrue("$name：「$word」声明的区域名不认识 $unknown", unknown.isEmpty())
            }
            constraints.frameHidesCategories.forEach { (word, cats) ->
                val unknown = cats.filter { library.category(it) == null }
                assertTrue("$name：「$word」要整类挡掉，但分类不存在 $unknown", unknown.isEmpty())
            }
        }
    }

    @Test
    fun tablesKeyedByCategoryOnlyNameRealCategories() {
        for (name in libraries) {
            val library = lib(name)
            val cats = library.categories.map { it.id }.toSet()
            val constraints = library.constraints
            val tables = mapOf(
                "categoryRegions" to constraints.categoryRegions.keys,
                "peopleByCategory" to constraints.peopleByCategory.keys
            )
            tables.forEach { (table, keys) ->
                val dead = keys.filter { it !in cats }
                assertTrue("$name：$table 指向不存在的分类 $dead", dead.isEmpty())
            }
            // skinByRegion 的键是地域词（fitsRegionSkin 拿 race.ethnicity 那一格的值来查），不是分类。
            val regions = library.category("race")?.slots.orEmpty().flatMap { it.pool }.toSet()
            val deadRegion = constraints.skinByRegion.keys.filter { it !in regions }
            assertTrue("$name：skinByRegion 挂着地域格抽不到的词 $deadRegion", deadRegion.isEmpty())
            library.promptTiers.forEachIndexed { tier, ids ->
                val dead = ids.filter { it !in cats }
                assertTrue("$name：输出顺序第 $tier 层含不存在的分类 $dead", dead.isEmpty())
            }
            listOf("uiOrder" to library.uiOrder, "defaultIgnored" to library.defaultIgnored,
                "defaultLocked" to library.defaultLocked).forEach { (table, ids) ->
                val dead = ids.filter { it !in cats }
                assertTrue("$name：$table 含不存在的分类 $dead", dead.isEmpty())
            }
            val all = words(library)
            val slots = slotKeys(library)
            library.commonFirst.forEach { (slot, pinned) ->
                assertTrue("$name：常用词表指向不存在的槽 $slot", slot in slots)
                val dead = pinned.filter { it !in all }
                assertTrue("$name：常用词表 $slot 里挂着已删的词 $dead", dead.isEmpty())
            }
        }
    }

    @Test
    fun aliasTableOnlyRewritesToWordsThatStillExist() {
        for (name in libraries) {
            val library = lib(name)
            val all = words(library)
            library.constraints.wordAliases.forEach { (old, new) ->
                assertTrue(
                    "$name：旧词「$old」迁向的「$new」不在库里，迁移后等于丢词",
                    new in all
                )
            }
        }
    }

    @Test
    fun theAdultLibraryDoesNotPairAFullBodyShotWithACrop() {
        // 取景词彼此之间原来没有任何互斥：全身照只声明「什么都在画面里」，
        // 「只露出眼睛以上的偷看」声明「藏掉胸以下」，两个都能被抽到，一句话里自相矛盾。
        val library = lib("tag_catalog.json")
        assumeTrue("全身照 没有进任何互斥组", library.mutex.any { "全身照" in it })
        listOf("只露出眼睛以上的偷看", "从衣柜缝里看", "隔着床帷", "隔着浴帘的剪影", "从窗口往里看")
            .forEach { crop ->
                assertTrue(
                    "全身照 与「$crop」应当同在一个互斥组",
                    library.mutex.any { "全身照" in it && crop in it }
                )
            }
    }

    @Test
    fun theDailyLibraryKeepsFullBodyShotsApartFromCloseups() {
        // 日常档原来一组互斥都没有，而取景与构图是两格：能同时抽到「全身正面平视」和「特写填满画面」。
        val library = lib("tag_catalog_sfw.json")
        val frame = library.category("camera")!!.slots.first().pool
        val comp = library.category("composition")!!.slots.first().pool
        val wide = frame.filter { "全身" in it }
        val tight = comp.filter { it == "特写填满画面" || it == "紧密裁切" }
        assertTrue("日常档取景格里的全身词应有 6 条，实际 ${wide.size}", wide.size == 6)
        assertTrue("日常档构图格里的特写词应有 2 条，实际 ${tight.size}", tight.size == 2)
        wide.forEach { shot ->
            val group = library.mutex.firstOrNull { shot in it }
            assertTrue("「$shot」没有进互斥组", group != null)
            tight.forEach { crop ->
                assertTrue("「$shot」与「$crop」应当互斥", crop in group!!)
            }
        }
    }
}
