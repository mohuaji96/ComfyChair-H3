package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.workflow.TagComposerEngine
import sh.hnet.comfychair.workflow.TagPick

/**
 * 男方第一人称机位。
 *
 * 词条本身只是一个名词，模型会当标签忽略掉，机位仍由它自己补一个正常角度。所以取景段在
 * 命中第一人称时要改写成一句话：镜头就是他的眼睛，外加一句画框声明。男方那一段整段让位，
 * 只留贴着镜头那一截小臂。
 */
class FirstPersonPovTest {

    private val library by lazy { TestCatalog.tag() }

    private fun picks(people: String, angle: String): MutableMap<String, TagPick> = mutableMapOf(
        "people.count" to TagPick(people),
        "camera.angle" to TagPick(angle),
        "camera.shot" to TagPick("中近景"),
        "maleBody.body" to TagPick("高个子"),
        "maleBody.age" to TagPick("年长些"),
        "maleBody.feature" to TagPick("小臂上的纹身"),
        "maleBody.outfit" to TagPick("衬衫"),
        "maleBody.state" to TagPick("敞开"),
        "maleHand.chest" to TagPick("托着她的胸"),
        "maleHand.below" to TagPick("压在她的小腹上"),
        "sexAct.act" to TagPick("骑乘位插入")
    )

    private fun compose(people: String, angle: String): String =
        TagComposerEngine(library).compose(picks(people, angle))

    @Test
    fun firstPersonPutsTheLensAtHisEyesAndKeepsHisBodyOutOfFrame() {
        val prompt = compose("一男一女", "第一人称视角")
        assertTrue(prompt, prompt.contains("镜头就是他的眼睛"))
        assertTrue(prompt, prompt.contains("画面下缘只露出他自己的一小段身体"))
        // 词本身留着：它是模型的锚点，删了只剩几何描述反而更弱。
        assertTrue(prompt, prompt.contains("第一人称视角"))
    }

    @Test
    fun hisSentenceYieldsTheFrameStatementAndKeepsOnlyWhatCanBeSeen() {
        val prompt = compose("一男一女", "第一人称视角")
        // 方位与手部动作都是第三人称的写法，写出来就把他整个人拉进画面。
        assertFalse(prompt, prompt.contains("紧贴在她身侧"))
        assertFalse(prompt, prompt.contains("仰躺在她身下"))
        assertFalse(prompt, prompt.contains("托着她的胸"))
        assertFalse(prompt, prompt.contains("压在她的小腹上"))
        // 贴着镜头那一截小臂仍然看得见，不能跟着一起删。
        assertTrue(prompt, prompt.contains("小臂上的纹身"))
    }

    @Test
    fun theCameraSentenceLeadsSoTheModelCannotDropItIntoTheTail() {
        val prompt = compose("一男一女", "第一人称视角")
        assertTrue(prompt, prompt.indexOf("镜头就是他的眼睛") < prompt.indexOf("她是"))
    }

    @Test
    fun lookingDownKeepsTheLensAtHisEyesAndTiltsIt() {
        val prompt = compose("一男一女", "第一人称低头俯视")
        assertTrue(prompt, prompt.contains("向下俯看"))
        assertTrue(prompt, prompt.contains("镜头就是他的眼睛"))
    }

    @Test
    fun aFlatAngleStillGetsTheOldMaleSentence() {
        val prompt = compose("一男一女", "平视")
        assertFalse(prompt, prompt.contains("镜头就是他的眼睛"))
        assertTrue(prompt, prompt.contains("他是一名"))
        assertTrue(prompt, prompt.contains("托着她的胸"))
    }

    @Test
    fun withNoManInFrameTheWordNeverReachesThePrompt() {
        val prompt = compose("单人女性", "第一人称视角")
        assertFalse(prompt, prompt.contains("第一人称视角"))
        assertFalse(prompt, prompt.contains("镜头就是他的眼睛"))
    }

    @Test
    fun theDrawNeverOffersItToAnAllFemaleCast() {
        val engine = TagComposerEngine(library)
        repeat(30) {
            val state = mutableMapOf("people.count" to TagPick("单人女性", locked = true))
            engine.randomize(state)
            val drawn = state["camera.angle"]?.value.orEmpty()
            assertFalse(drawn, drawn == "第一人称视角" || drawn == "第一人称低头俯视")
        }
    }

    @Test
    fun theWordIsInTheLibraryAndFollowsTheMan() {
        val angle = library.category("camera")?.slots?.first { it.id == "angle" }?.pool.orEmpty()
        assertTrue(angle.joinToString("，"), angle.contains("第一人称视角"))
        assertTrue(angle.joinToString("，"), angle.contains("第一人称低头俯视"))
        // 半句话的两个词条已经收掉：它们没有主谓结构，模型读不出机位。
        assertFalse(angle.joinToString("，"), angle.contains("主观近距离视角"))
        assertFalse(angle.joinToString("，"), angle.contains("男方视角俯视"))
        assertTrue(library.constraints.maleOnly.contains("第一人称视角"))
    }
}
