package sh.hnet.comfychair.burst

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.burst.model.BurstChainPlan
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstLoRA
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstSegment
import sh.hnet.comfychair.burst.model.ContinuationMode
import sh.hnet.comfychair.workflow.H3Plan
import java.io.File

/**
 * 连拍整图提交前的装配契约：每段带哪几张图、尾帧占哪一格、LoRA 怎么叠、参数写回什么类型。
 *
 * 这些都是纯函数，配上真实内置模板一起验 —— 提交链路本身要连服务器才跑得动，但错在这里
 * 的话服务器一定整份拒收，所以必须先在这一层钉死。
 */
class BurstChainPlanTest {

    private fun raw(name: String) = File("src/main/res/raw/$name").readText()

    private val r2v = raw("itv_h3_mobile_r2v.json")

    private fun segment(
        usePublic: Boolean = true,
        own: List<String> = emptyList(),
        mode: ContinuationMode = ContinuationMode.AUTO_TAIL
    ) = BurstSegment(
        id = "s",
        prompt = "镜头推进",
        durationSeconds = 10,
        continuationMode = mode,
        usePublicAssets = usePublic,
        ownAssetIds = own
    )

    @Test
    fun followingThePublicRowPutsThoseImagesFirstInTheirOwnOrder() {
        val names = BurstChainPlan.referenceNames(
            segment = segment(usePublic = true, own = listOf("own1.png")),
            index = 0,
            publicNames = listOf("p1.png", "p2.png"),
            ownNames = listOf("own1.png"),
            limit = 9
        )
        assertEquals(listOf("p1.png", "p2.png", "own1.png"), names)
    }

    @Test
    fun aDetachedSegmentIgnoresThePublicRowEntirely() {
        val names = BurstChainPlan.referenceNames(
            segment = segment(usePublic = false, own = listOf("own1.png")),
            index = 0,
            publicNames = listOf("p1.png"),
            ownNames = listOf("own1.png"),
            limit = 9
        )
        assertEquals(listOf("own1.png"), names)
    }

    @Test
    fun theSameFileNeverTakesTwoSlots() {
        val names = BurstChainPlan.referenceNames(
            segment = segment(usePublic = true, own = listOf("p1.png")),
            index = 0,
            publicNames = listOf("p1.png"),
            ownNames = listOf("p1.png"),
            limit = 9
        )
        assertEquals(listOf("p1.png"), names)
    }

    @Test
    fun theFirstSegmentHasNoTailBecauseThereIsNothingBeforeIt() {
        val names = BurstChainPlan.referenceNames(
            segment = segment(),
            index = 0,
            publicNames = listOf("p1.png"),
            ownNames = emptyList(),
            limit = 9
        )
        assertEquals(listOf("p1.png"), names)
    }

    @Test
    fun fromTheSecondSegmentTheTailTakesTheLastSlotAndOneImageStepsOut() {
        // 九张图 + 尾帧 = 十格，模板只有九格；让掉最后一张，不能把图挤到没槽位。
        val public = (1..9).map { "p$it.png" }
        val names = BurstChainPlan.referenceNames(
            segment = segment(usePublic = true),
            index = 1,
            publicNames = public,
            ownNames = emptyList(),
            limit = 9
        )
        assertEquals(9, names.size)
        assertEquals(BurstChainPlan.TAIL_PLACEHOLDER, names.last())
        assertEquals("p8.png", names[7])
    }

    @Test
    fun manualVideoTailTakesTheLastSlotWhenSpecified() {
        val public = listOf("p1.png", "p2.png")
        val names = BurstChainPlan.referenceNames(
            segment = segment(usePublic = true).copy(continuationMode = ContinuationMode.MANUAL_VIDEO),
            index = 1,
            publicNames = public,
            ownNames = emptyList(),
            limit = 9,
            manualTailName = "tail_extracted.png"
        )
        assertEquals(3, names.size)
        assertEquals("tail_extracted.png", names.last())
    }

    @Test
    fun aWorkflowWithoutSlotsNeverGetsAReference() {
        val names = BurstChainPlan.referenceNames(
            segment = segment(),
            index = 1,
            publicNames = listOf("p1.png"),
            ownNames = listOf("own.png"),
            limit = 0
        )
        assertTrue(names.isEmpty())
    }

    @Test
    fun projectLorasComeFirstAndTheSegmentOverridesTheSameFile() {
        val project = BurstProject(
            id = "p",
            name = "项目",
            loras = listOf(
                BurstLoRA(id = "l1", modelName = "a.safetensors", weight = 0.6f),
                BurstLoRA(id = "l2", modelName = "b.safetensors", weight = 0.8f)
            )
        )
        val seg = segment().copy(
            loras = listOf(
                BurstLoRA(id = "l3", modelName = "b.safetensors", weight = 1.4f),
                BurstLoRA(id = "l4", modelName = "c.safetensors", weight = 9.9f)
            )
        )
        val merged = BurstChainPlan.mergedLoras(project, seg)
        assertEquals(listOf("a.safetensors", "b.safetensors", "c.safetensors"), merged.map { it.name })
        assertEquals(0.6, merged[0].strength, 0.001)
        assertEquals("同一个文件以本段为准", 1.4, merged[1].strength, 0.001)
        assertEquals("超出范围的权重夹到上限", 2.0, merged[2].strength, 0.001)
    }

    @Test
    fun loraChainStopsAtTheEntryLimit() {
        val project = BurstProject(
            id = "p",
            name = "项目",
            loras = (1..9).map { BurstLoRA(id = "l$it", modelName = "l$it.safetensors") }
        )
        val merged = BurstChainPlan.mergedLoras(project, segment())
        assertEquals(H3Plan.LoraAdd.MAX_ENTRIES, merged.size)
    }

    /** 只用来验类型还原：工作流里声明成什么，写回去就得是什么。 */
    private fun specWithExtras(extras: List<H3Plan.Extra>) = H3Plan.Spec(
        coreId = "1",
        coreClass = "MiniMaxH3ReferenceToVideo",
        modes = listOf(H3Plan.Mode.R2V),
        prompt = null,
        resolution = null,
        duration = null,
        steps = null,
        unet = null,
        clip = null,
        videoVae = null,
        audioVae = null,
        loras = emptyList(),
        refIndices = emptyList(),
        maxRefSlots = 0,
        audioSlots = emptyList(),
        fps = 24,
        outputNodeId = null,
        format = "api",
        extras = extras,
        warnings = emptyList()
    )

    @Test
    fun advancedParametersKeepTheTypeTheWorkflowDeclares() {
        val spec = specWithExtras(
            listOf(
                H3Plan.Extra("7", "steps", "步数", 8, combo = false),
                H3Plan.Extra("7", "denoise", "重绘幅度", 0.5, combo = false),
                H3Plan.Extra("7", "enabled", "启用", true, combo = false)
            )
        )
        val out = BurstChainPlan.typedExtras(
            spec,
            mapOf(
                "7:steps" to "12",
                "7:denoise" to "2.5",
                "7:enabled" to "false",
                "9999:gone" to "1"
            )
        )
        assertTrue("整数必须还是整数", out["7:steps"] is Int)
        assertEquals(12, out["7:steps"])
        assertEquals(2.5, out["7:denoise"] as Double, 0.0001)
        assertEquals(false, out["7:enabled"])
        assertTrue("换了工作流留下的旧键要丢掉", out["9999:gone"] == null)
    }

    @Test
    fun aTextThatIsNotTheDeclaredTypeIsDroppedInsteadOfGuessed() {
        val spec = specWithExtras(listOf(H3Plan.Extra("7", "steps", "步数", 8, combo = false)))
        val out = BurstChainPlan.typedExtras(spec, mapOf("7:steps" to "不是数字"))
        assertTrue(out.isEmpty())
    }

    @Test
    fun theWholeSegmentGraphIsRenderedBeforeSubmission() {
        val spec = H3Plan.resolve(r2v)!!
        val project = BurstProject(
            id = "p",
            name = "项目",
            defaultParams = BurstDefaultParams(steps = 8, aspect = "9:16", resolution = "0.4 MP"),
            loras = listOf(BurstLoRA(id = "pl", modelName = "project.safetensors", weight = 0.9f))
        )
        val seg = segment().copy(prompt = "第二段提示词", durationSeconds = 6)
        val refs = (1..9).map { "p$it.png" }.let { it.dropLast(1) } + BurstChainPlan.TAIL_PLACEHOLDER

        val built = H3Plan.build(
            r2v, spec,
            H3Plan.Request(
                mode = H3Plan.Mode.R2V,
                prompt = seg.prompt,
                ratio = project.defaultParams.aspect,
                megapixels = 0.4,
                seconds = seg.durationSeconds.toDouble(),
                steps = project.defaultParams.steps,
                references = refs,
                extraLoras = BurstChainPlan.mergedLoras(project, seg)
            )
        )
        assertTrue(built.errors.joinToString(), built.ok)

        val doc = JSONObject(built.json)
        // 提示词、时长、步数都要落进图里 —— 模板模式改不到这些，整图模式必须看到。
        val promptNode = doc.getJSONObject(spec.prompt!!.nodeId).getJSONObject("inputs")
        assertEquals("第二段提示词", promptNode.getString(spec.prompt!!.input))
        val stepsNode = doc.getJSONObject(spec.steps!!.nodeId).getJSONObject("inputs")
        assertEquals(8, stepsNode.getInt(spec.steps!!.input))
        val durationNode = doc.getJSONObject(spec.duration!!.nodeId).getJSONObject("inputs")
        assertEquals(6.0, durationNode.getDouble(spec.duration!!.input), 0.0001)

        // 项目 LoRA 以追加节点进图，模板自带的加载器保留。
        val loraNames = doc.keys().asSequence().mapNotNull { id ->
            val node = doc.optJSONObject(id) ?: return@mapNotNull null
            node.getJSONObject("inputs").optString("lora_name").takeIf { it.isNotBlank() }
        }.toList()
        assertTrue("项目 LoRA 必须真的进图", loraNames.contains("project.safetensors"))

        // 尾帧占位符落在最后一格对应的加载器上，且整张图只有一个。
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        val lastLink = core.getJSONArray("ref_images.ref_image_8")
        val tailLoader = doc.getJSONObject(lastLink.getString(0)).getJSONObject("inputs")
        assertEquals(BurstChainPlan.TAIL_PLACEHOLDER, tailLoader.getString("image"))
        val tailLoaders = doc.keys().asSequence().count { id ->
            doc.optJSONObject(id)?.getJSONObject("inputs")?.optString("image") == BurstChainPlan.TAIL_PLACEHOLDER
        }
        assertEquals("占位符只能出现一次", 1, tailLoaders)
    }

    @Test
    fun theDeclarationNamesTheSlotTheTailFrameLandsIn() {
        val seg = segment(usePublic = true, own = emptyList())
        val names = BurstChainPlan.referenceNames(seg, 1, listOf("p1.png", "p2.png"), emptyList(), 9)
        // 两张公共图在前，尾帧落在第 3 格：声明的图号必须跟实际槽位一致，差一格就指错了画面。
        assertEquals(listOf("p1.png", "p2.png", BurstChainPlan.TAIL_PLACEHOLDER), names)
        assertEquals(3, BurstChainPlan.declarationPicture(seg, 1, names))
        // 自己带一张图的段：图 1 是它，尾帧排第 2。
        val ownOnly = segment(usePublic = false, own = listOf("own.png"))
        val ownNames = BurstChainPlan.referenceNames(ownOnly, 2, emptyList(), listOf("own.png"), 9)
        assertEquals(2, BurstChainPlan.declarationPicture(ownOnly, 2, ownNames))
    }

    @Test
    fun theFirstSegmentNeverClaimsAPreviousFrame() {
        val seg = segment()
        val names = BurstChainPlan.referenceNames(seg, 0, listOf("p1.png"), emptyList(), 9)
        assertNull(BurstChainPlan.declarationPicture(seg, 0, names))
    }

    @Test
    fun aTailOnlySegmentIsTreatedAsTextToVideo() {
        // 没有任何素材图时尾帧就是第 1 张，这一段等于文生视频：指着唯一的图说「上一段结尾」只会被当参考图重画。
        val seg = segment(usePublic = false, own = emptyList())
        val names = BurstChainPlan.referenceNames(seg, 1, emptyList(), emptyList(), 9)
        assertEquals(listOf(BurstChainPlan.TAIL_PLACEHOLDER), names)
        assertNull(BurstChainPlan.declarationPicture(seg, 1, names))
    }

    // ---- 参考音频 ---------------------------------------------------------------

    @Test
    fun publicAudioComesFirstAndSegmentAudioFollowsIt() {
        val seg = BurstSegment(id = "s", prompt = "说话", usePublicAudios = true, ownAudioIds = listOf("a2"))
        val plan = BurstChainPlan.audioPlan(
            segment = seg,
            publicNames = listOf("p1.m4a"),
            ownNames = listOf("a2.wav"),
            limit = 3
        )
        assertEquals(listOf("p1.m4a", "a2.wav"), plan.names)
        assertTrue(plan.fits)
    }

    @Test
    fun turningOffPublicAudioLeavesOnlyTheSegmentsOwn() {
        // 「这一段换个人说话」：公共那条不再进名单，只留自己的。
        val seg = BurstSegment(id = "s", usePublicAudios = false, ownAudioIds = listOf("a2"))
        val plan = BurstChainPlan.audioPlan(
            segment = seg,
            publicNames = listOf("p1.m4a"),
            ownNames = listOf("a2.wav"),
            limit = 3
        )
        assertEquals(listOf("a2.wav"), plan.names)
    }

    @Test
    fun theSameRecordingNeverTakesTwoAudioSlots() {
        val seg = BurstSegment(id = "s", usePublicAudios = true, ownAudioIds = listOf("a1"))
        val plan = BurstChainPlan.audioPlan(seg, listOf("same.m4a"), listOf("same.m4a"), 3)
        assertEquals(listOf("same.m4a"), plan.names)
    }

    @Test
    fun audioBeyondTheSlotsIsReportedByNameInsteadOfTrimmedSilently() {
        // 音频口比图少得多，装不下是常事：必须说清是哪一条被挤出去。
        val seg = BurstSegment(id = "s", usePublicAudios = true, ownAudioIds = listOf("a2", "a3"))
        val plan = BurstChainPlan.audioPlan(
            segment = seg,
            publicNames = listOf("p1.m4a"),
            ownNames = listOf("a2.wav", "a3.wav"),
            limit = 2
        )
        assertEquals(listOf("p1.m4a", "a2.wav"), plan.names)
        assertEquals(listOf("a3.wav"), plan.dropped)
        assertTrue(!plan.fits)
    }

    @Test
    fun aWorkflowWithNoAudioSocketGetsNothingAndSaysSo() {
        val seg = BurstSegment(id = "s", usePublicAudios = true)
        val plan = BurstChainPlan.audioPlan(seg, listOf("p1.m4a"), emptyList(), 0)
        assertTrue(plan.names.isEmpty())
        assertEquals(listOf("p1.m4a"), plan.dropped)
        // 一条都没挂的段：没有音频口也不算错，不该报「被挤掉」。
        val blank = BurstChainPlan.audioPlan(BurstSegment(id = "s2"), emptyList(), emptyList(), 0)
        assertTrue(blank.fits)
    }

    @Test
    fun onlyAutoTailClaimsAFrameAndOnlyWhenItIsThere() {
        val noTail = segment(mode = ContinuationMode.NO_TAIL, own = listOf("own.png"))
        assertNull(BurstChainPlan.declarationPicture(noTail, 2, listOf("own.png")))
        // 手动抽帧那条路暂不代写：抽出来的帧与提示词里的「模板」不对应，用户要自己说清是哪一张。
        val manual = segment(mode = ContinuationMode.MANUAL_VIDEO, own = listOf("own.png"))
        assertNull(BurstChainPlan.declarationPicture(manual, 2, listOf("own.png", "tail.png")))
        val auto = segment(mode = ContinuationMode.AUTO_TAIL, own = listOf("own.png"))
        assertEquals(2, BurstChainPlan.declarationPicture(auto, 2, listOf("own.png", BurstChainPlan.TAIL_PLACEHOLDER)))
    }
}