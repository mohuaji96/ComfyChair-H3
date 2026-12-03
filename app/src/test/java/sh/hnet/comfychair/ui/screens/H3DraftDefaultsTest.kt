package sh.hnet.comfychair.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.workflow.H3Plan
import java.io.File

/**
 * 「恢复内置工作流默认参数」的口径：只恢复参数，提示词与素材一概不动。
 *
 * 一条条核对每个字段，是因为这类「整体恢复」最容易漏：漏掉的那一格会留着上次的值，
 * 用户以为已经回到出厂设置，实际还在按旧参数跑。
 */
class H3DraftDefaultsTest {

    private val frames = File("src/main/res/raw/itv_h3_mobile_eros_frames.json").readText()
    private val r2v = File("src/main/res/raw/itv_h3_mobile_r2v.json").readText()

    private val edited = H3Draft(
        prompt = "一个写在提示词框里的句子",
        ratio = "9:16",
        mp = "0.9",
        seconds = "12",
        steps = "30",
        customW = "720",
        customH = "1280",
        refs = listOf("a.png", "", "c.png"),
        first = "start.png",
        last = "end.png",
        audios = listOf("ref.wav"),
        audioSeconds = listOf("3.5"),
        videos = listOf("clip.mp4"),
        unet = "some_other_unet.safetensors",
        loras = mapOf("211" to H3LoraDraft("picked.safetensors", 0.6, true)),
        extras = mapOf("23:value" to "0.9", "174:value" to "0.4"),
        mpOutOfRange = true,
        multiple = "16",
        extraLoras = listOf(H3LoraAdd("mine.safetensors", "0.7"), H3LoraAdd()),
        disabledRefs = listOf(1),
        continuation = "tail.png",
        continuationInject = false,
        continuationOwner = 1,
        continuationFlag = true
    )

    @Test
    fun everyParameterGoesBackToTheTemplateValue() {
        val spec = H3Plan.resolve(frames)!!
        val defaults = H3DraftDefaults.of(spec)
        val out = H3DraftDefaults.restoreParams(spec, edited)

        assertEquals(defaults.ratio, out.ratio)
        assertEquals(defaults.mp, out.mp)
        assertEquals(defaults.seconds, out.seconds)
        assertEquals(defaults.steps, out.steps)
        assertEquals(defaults.multiple, out.multiple)
        // 高级设置整块回到模板自带值：模型、LoRA、加速参数、种子都在 extras 里。
        assertEquals(emptyMap<String, String>(), out.extras)
        assertEquals(emptyMap<String, H3LoraDraft>(), out.loras)
        assertEquals("", out.unet)
        // 精确尺寸与超限提示都要清掉，否则恢复完还按手填宽高提交。
        assertEquals("", out.customW)
        assertEquals("", out.customH)
        assertEquals(false, out.mpOutOfRange)
        // 额外 LoRA 槽回到模板该有的那几条空槽。
        assertEquals(defaults.extraLoras, out.extraLoras)
        assertTrue("额外 LoRA 槽应当是空的", out.extraLoras.all { it.name.isBlank() })
    }

    @Test
    fun thePromptAndTheMediaStayExactlyAsTheyWere() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3DraftDefaults.restoreParams(spec, edited)

        assertEquals("提示词不能被恢复默认清掉", "一个写在提示词框里的句子", out.prompt)
        assertEquals(listOf("a.png", "", "c.png"), out.refs)
        assertEquals("start.png", out.first)
        assertEquals("end.png", out.last)
        assertEquals(listOf("ref.wav"), out.audios)
        assertEquals(listOf("3.5"), out.audioSeconds)
        assertEquals(listOf("clip.mp4"), out.videos)
        assertEquals(listOf(1), out.disabledRefs)
        assertEquals("tail.png", out.continuation)
        assertEquals(false, out.continuationInject)
        assertEquals(1, out.continuationOwner)
        assertEquals(true, out.continuationFlag)
    }

    @Test
    fun theDefaultsAreTheOnesTheTemplateShips() {
        val spec = H3Plan.resolve(frames)!!
        val defaults = H3DraftDefaults.of(spec)
        assertEquals(spec.resolution?.aspectRatio?.substringBefore('(')?.trim(), defaults.ratio)
        assertEquals((spec.resolution?.megapixels ?: 0.5).toString(), defaults.mp)
        assertEquals(spec.steps?.steps?.toString(), defaults.steps)
        assertEquals(spec.duration?.seconds?.let { H3DraftDefaults.fmt(it) }, defaults.seconds)
        // 空草稿不留任何覆盖值：提交时全部回落到模板。
        assertTrue(defaults.extras.isEmpty())
        assertTrue(defaults.loras.isEmpty())
    }

    @Test
    fun theExtraLoraSlotsStillTotalTwoAtLeast() {
        // 模板自带 1 条 LoRA 时补 1 条空槽，自带 2 条时不补 —— 与首次进入页面同一口径。
        val one = H3Plan.resolve(r2v)!!
        val two = H3Plan.resolve(frames)!!
        assertEquals(2 - one.loras.size, H3DraftDefaults.of(one).extraLoras.size)
        assertEquals(2 - two.loras.size, H3DraftDefaults.of(two).extraLoras.size)
    }
}
