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
 * 穿着段分四段：穿 / 状态 / 戴 / 拿，段间用分号，段内仍用逗号。
 *
 * 全用逗号时「解开扣子」排在毛衣后面像第二件衣服，「戴着」前面那个逗号也容易被读成
 * 戴着毛衣。这几条用的是真实词库里的词。
 */
class WearSegmentTest {

    private fun library(): TagLibrary {
        val file = File("src/main/assets/tag_catalog.json")
        assumeTrue(file.exists())
        return TagLibraryJson.parse(file.readText(Charsets.UTF_8))
    }

    private fun compose(vararg pairs: Pair<String, String>): String {
        val picks = mutableMapOf<String, TagPick>()
        pairs.forEach { (key, value) -> picks[key] = TagPick(value) }
        return TagComposerEngine(library()).compose(picks)
    }

    /** 配饰自己一段，不再挂在「穿」后面。 */
    @Test
    fun accessoriesStartTheirOwnSegment() {
        val text = compose("top.type" to "毛衣", "jewelry.item" to "细项链")
        assertTrue("配饰没另起一段：$text", text.contains("；戴着细项链"))
        assertFalse("配饰还挂在穿后面：$text", text.contains("毛衣，戴着细项链"))
    }

    /** 道具只能「拿」，与配饰也分开。 */
    @Test
    fun propsStartTheirOwnSegment() {
        val text = compose("top.type" to "毛衣", "jewelry.item" to "细项链", "toys.item" to "跳蛋")
        assertTrue("道具没另起一段：$text", text.contains("；拿着跳蛋"))
        assertTrue("配饰与道具挤在同一段：$text", text.contains("戴着细项链；拿着跳蛋"))
    }

    /** 穿脱状态自带谓词，不能粘在衣物后面当第二件衣服。 */
    @Test
    fun aWearStateGetsItsOwnSegment() {
        val text = compose("top.type" to "毛衣", "garment.detail" to "解开扣子")
        assertTrue("状态没另起一段：$text", text.contains("穿毛衣；解开扣子"))
        assertFalse("状态粘成了第二件衣服：$text", text.contains("毛衣，解开扣子"))
    }

    /** 四类齐全时顺序是 穿 → 状态 → 戴 → 拿。 */
    @Test
    fun theFourSegmentsKeepTheirOrder() {
        val text = compose(
            "top.type" to "毛衣",
            "garment.detail" to "解开扣子",
            "jewelry.item" to "细项链",
            "toys.item" to "跳蛋"
        )
        assertTrue("顺序不对：$text", text.contains("穿毛衣；解开扣子；戴着细项链；拿着跳蛋"))
    }

    /** 单人场景也要一句主语，碎片不能裸列。 */
    @Test
    fun theSoloWomanStillGetsASubject() {
        val text = compose("top.type" to "毛衣")
        assertTrue("整段没有主语：$text", text.contains("她是"))
    }
}
