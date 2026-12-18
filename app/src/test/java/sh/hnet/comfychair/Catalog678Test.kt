package sh.hnet.comfychair

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagLibraryJson
import java.io.File

/** 678：服饰新词、套装表与几条约束修正的契约。 */
class Catalog678Test {

    private fun file(name: String): File? =
        listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name")).firstOrNull { it.exists() }

    private fun library(): TagLibrary? {
        val f = file("tag_catalog.json")
        assumeTrue("tag_catalog.json not found", f != null)
        return TagLibraryJson.parse(f!!.readText(Charsets.UTF_8))
    }

    private fun storyPools(): Map<String, List<JSONObject>>? {
        val f = file("story_catalog.json") ?: return null
        val root = JSONObject(f.readText(Charsets.UTF_8)).getJSONObject("pools")
        val out = mutableMapOf<String, List<JSONObject>>()
        root.keys().forEach { key ->
            val arr = root.getJSONArray(key)
            out[key] = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }
        return out
    }

    /** 套装表里每一格都得指向真实存在的槽和池里的词。 */
    @Test
    fun outfitPresetsOnlyNameWordsThatExist() {
        val lib = library()!!
        assertTrue("套装表是空的", lib.outfits.isNotEmpty())
        val names = mutableSetOf<String>()
        lib.outfits.forEach { outfit ->
            assertTrue("套装名重复：${outfit.name}", names.add(outfit.name))
            assertTrue("套装「${outfit.name}」没有词", outfit.items.isNotEmpty())
            outfit.items.forEach { (key, word) ->
                val parts = key.split('.')
                assertTrue("套装「${outfit.name}」的键 $key 不是 分类.格", parts.size == 2)
                val slot = lib.slot(parts[0], parts[1])
                assertTrue("套装「${outfit.name}」指向不存在的格 $key", slot != null)
                assertTrue("套装「${outfit.name}」的「$word」不在 $key 的池里", word in slot!!.randomPool())
            }
        }
    }

    /** 同一套里的词不能互相打架：互斥、排除、同义、一件式与颜色规则都要过。 */
    @Test
    fun outfitPresetsDoNotConflictWithThemselves() {
        val lib = library()!!
        val c = lib.constraints
        val excludes = c.excludes.map { it.toSet() }.toSet()
        val mutex = lib.mutex.map { it.toSet() }
        val synonyms = c.synonyms.map { it.toSet() }
        val onePiece = c.onePiece.toSet()
        lib.outfits.forEach { outfit ->
            val words = outfit.items.values.toList()
            for (i in words.indices) for (j in i + 1 until words.size) {
                val pair = setOf(words[i], words[j])
                assertTrue("套装「${outfit.name}」里「${words[i]}」与「${words[j]}」互斥", pair !in excludes)
                assertTrue("套装「${outfit.name}」里「${words[i]}」与「${words[j]}」同一互斥组",
                    mutex.none { pair.size == 2 && pair.all { w -> w in it } })
                assertTrue("套装「${outfit.name}」里「${words[i]}」与「${words[j]}」是同义词",
                    synonyms.none { pair.size == 2 && pair.all { w -> w in it } })
            }
            val top = outfit.items["top.type"]
            if (top != null && top in onePiece) {
                assertTrue("套装「${outfit.name}」一件式上衣不该再配下衣", "bottom.type" !in outfit.items)
                assertTrue("套装「${outfit.name}」一件式上衣不该再配内裤", "panties.type" !in outfit.items)
            }
            if (top != null && top in c.selfColoured) {
                assertTrue("套装「${outfit.name}」自带上色的上衣不该再叠颜色", "top.color" !in outfit.items)
            }
        }
    }

    /** 「喉咙收缩」得绑着口部动作；四个新姿态不再要求两人；三样拘束物占手。 */
    @Test
    fun restraintAndReactionGatesAreRegistered() {
        val lib = library()!!
        val c = lib.constraints
        val needs = c.requires["喉咙收缩"]
        assertTrue("喉咙收缩没有成立前提", needs != null && needs.isNotEmpty())
        assertTrue("喉咙收缩的前提应全部指向性行为分类",
            needs!!.all { it.startsWith("sexAct:") })
        listOf("下犬式", "手推车式", "斗牛犬式", "跳蛙式").forEach { pose ->
            assertTrue("$pose 仍被要求两人", lib.peopleNeeded("pose", pose) <= 1)
        }
        // 手铐、束缚绳是道具，跟着自己的动作出场；它们在手部封锁表里，选了就不再出手部动作。
        // 若再记一笔占手，就会和所属动作各算一遍，锁着捆绑时绳子反而永远抽不到。
        listOf("手铐", "束缚绳", "压制住手腕").forEach { word ->
            assertTrue("$word 没挡住手部动作", word in c.handBlock)
        }
        assertEquals("压制住手腕应占一只手", 1, c.handCost["压制住手腕"] ?: 0)
        assertTrue("手铐不该另记占手", "手铐" !in c.handCost)
        assertTrue("束缚绳不该另记占手", "束缚绳" !in c.handCost)
    }

    /** 五条口部细部动作要能进一男两女档；双女档里不再出现「另一人」「另一个人」。 */
    @Test
    fun storyOralDetailsReachTwoWomenCasts() {
        val pools = storyPools() ?: return
        val acts = pools["act"].orEmpty()
        val five = listOf(
            "一只手扶着根部，嘴唇只含住龟头",
            "舌尖绕着龟头打转，抬眼看他",
            "嘴唇贴着根部一路含到最前端",
            "含着用力吮吸，双颊都陷了下去",
            "鼻尖埋进他的毛发里"
        )
        five.forEach { text ->
            val word = acts.firstOrNull { it.optString("text") == text }
            assertTrue("找不到口部细部动作「$text」", word != null)
            val casts = word!!.getJSONArray("casts").let { a -> (0 until a.length()).map { a.getString(it) } }
            assertTrue("「$text」还没放开到一男两女", "mff" in casts)
        }
        pools.forEach { (pool, words) ->
            if (pool == "act" || pool == "escalate") {
                words.forEach { w ->
                    val text = w.optString("text")
                    assertTrue("「$text」里还写着「另一人」", "另一人" !in text)
                    assertTrue("「$text」里还写着「另一个人」", "另一个人" !in text)
                }
            }
        }
    }
}
