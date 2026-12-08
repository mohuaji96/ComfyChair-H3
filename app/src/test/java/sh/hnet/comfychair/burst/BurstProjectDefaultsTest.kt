package sh.hnet.comfychair.burst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.burst.model.BLANK_LORA_SLOTS
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstLoRA
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstProjectDefaults
import sh.hnet.comfychair.burst.model.BurstSegment
import sh.hnet.comfychair.burst.model.ContinuationMode
import sh.hnet.comfychair.workflow.H3Plan

/**
 * 连拍项目的「恢复默认参数」。
 *
 * 两条底线：参数真的回模板；用户写好的正文、挑好的素材、起好的名字一样不动。
 */
class BurstProjectDefaultsTest {

    private fun spec(
        seconds: Double = 6.0,
        steps: Int = 8,
        ratio: String = "9:16 (Portrait)",
        megapixels: Double = 0.5
    ) = H3Plan.Spec(
        coreId = "1",
        coreClass = "MiniMaxH3Core",
        modes = listOf(H3Plan.Mode.R2V),
        prompt = null,
        resolution = H3Plan.ResolutionTarget("2", ratio, megapixels, 32),
        duration = H3Plan.DurationTarget("3", "seconds", seconds, null),
        steps = H3Plan.StepsTarget("4", "steps", steps),
        unet = null,
        clip = null,
        videoVae = null,
        audioVae = null,
        loras = emptyList(),
        refIndices = emptyList(),
        maxRefSlots = 4,
        audioSlots = emptyList(),
        fps = 16,
        outputNodeId = null,
        format = "api",
        extras = emptyList(),
        warnings = emptyList()
    )

    private val asset = BurstAsset(localUri = "content://a", fileName = "a.png")

    private fun project() = BurstProject(
        name = "My chain",
        workflowId = "wf-1",
        defaultParams = BurstDefaultParams(durationSeconds = 12, steps = 30, aspect = "1:1", resolution = "1 MP"),
        assets = listOf(asset),
        publicAssetIds = listOf(asset.id),
        extras = mapOf("5:seed" to "123", "6:model_name" to "upscaler.pth"),
        loras = listOf(BurstLoRA(modelName = "style.safetensors"), BurstLoRA(modelName = "")),
        declarationAuto = false,
        segments = listOf(
            BurstSegment(
                name = "开篇",
                prompt = "第一段正文",
                durationSeconds = 8,
                continuationMode = ContinuationMode.NO_TAIL,
                declarationAuto = true,
                usePublicAssets = false,
                ownAssetIds = listOf(asset.id),
                loras = listOf(BurstLoRA(modelName = "seg.safetensors")),
                steps = 40,
                aspect = "4:3",
                resolution = "2 MP"
            ),
            BurstSegment(name = "续写", prompt = "第二段正文", durationSeconds = 14)
        )
    )

    @Test
    fun withoutATemplateTheAppDefaultsApply() {
        assertEquals(BurstDefaultParams(), BurstProjectDefaults.of(null))
        assertEquals(10, BurstProjectDefaults.of(null).durationSeconds)
        assertEquals(20, BurstProjectDefaults.of(null).steps)
        assertEquals("16:9", BurstProjectDefaults.of(null).aspect)
        assertEquals("0.4 MP", BurstProjectDefaults.of(null).resolution)
    }

    @Test
    fun theTemplatesOwnNumbersAreRead() {
        val defaults = BurstProjectDefaults.of(spec())

        assertEquals(6, defaults.durationSeconds)
        assertEquals(8, defaults.steps)
        // 模板常写成「9:16 (Portrait)」，只取括号前那一段
        assertEquals("9:16", defaults.aspect)
        assertEquals("0.5 MP", defaults.resolution)
    }

    @Test
    fun parametersGoBackToTheTemplate() {
        val restored = BurstProjectDefaults.restore(project(), spec())

        assertEquals(BurstProjectDefaults.of(spec()), restored.defaultParams)
        assertTrue(restored.extras.isEmpty())
        assertEquals(BLANK_LORA_SLOTS, restored.loras.size)
        assertTrue(restored.loras.all { it.modelName.isEmpty() })
        // 每段时长与段级附加模型一起回到项目默认
        restored.segments.forEach { segment ->
            assertEquals(6, segment.durationSeconds)
            assertTrue(segment.loras.isEmpty())
            assertEquals(8, segment.steps)
        }
    }

    @Test
    fun textMediaAndOrderAreLeftAlone() {
        val before = project()
        val restored = BurstProjectDefaults.restore(before, spec())

        assertEquals(before.segments.map { it.id }, restored.segments.map { it.id })
        assertEquals(listOf("开篇", "续写"), restored.segments.map { it.name })
        assertEquals(listOf("第一段正文", "第二段正文"), restored.segments.map { it.prompt })
        assertEquals(before.segments.map { it.continuationMode }, restored.segments.map { it.continuationMode })
        assertEquals(before.segments.map { it.declarationAuto }, restored.segments.map { it.declarationAuto })
        assertEquals(before.segments.map { it.usePublicAssets }, restored.segments.map { it.usePublicAssets })
        assertEquals(before.segments.map { it.ownAssetIds }, restored.segments.map { it.ownAssetIds })
        assertEquals(before.assets, restored.assets)
        assertEquals(before.publicAssetIds, restored.publicAssetIds)
        assertEquals(before.declarationAuto, restored.declarationAuto)
        assertEquals(before.name, restored.name)
        assertEquals(before.workflowId, restored.workflowId)
    }
}
