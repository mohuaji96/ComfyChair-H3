package sh.hnet.comfychair.viewmodel.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.connection.ModelCache
import sh.hnet.comfychair.model.LoraSelection
import sh.hnet.comfychair.model.WorkflowDefaults

/**
 * 「恢复工作流默认参数」走的是把存档摘掉、只让模板与软件兜底参与的那一条路。
 *
 * 这里盯住四件事：数值真的回模板、模型保持用户所选、附加模型被清空、没有模板时回软件默认。
 */
class WorkflowRestoreDefaultsTest {

    private val cache = ModelCache(
        checkpoints = listOf("sdxl.safetensors"),
        unets = listOf("flux.gguf", "wan_high.safetensors"),
        vaes = listOf("ae.safetensors"),
        loras = listOf("style_a.safetensors"),
        isLoaded = true
    )

    private fun restored(start: GenerationParams, defaults: WorkflowDefaults?) = start.withWorkflow(
        workflowId = "wf",
        workflowName = "Workflow",
        placeholders = setOf("unet_name", "positive_prompt"),
        saved = null,
        defaults = defaults,
        options = { null },
        fallback = GenerationParams()
    )

    @Test
    fun numbersGoBackToWhatTheTemplateCarries() {
        val start = GenerationParams(
            models = cache,
            steps = "8",
            cfg = "3.5",
            width = "1024",
            height = "1024",
            sampler = "euler_ancestral"
        )
        val params = restored(
            start,
            WorkflowDefaults(width = 832, height = 1216, steps = 30, cfg = 1.0f, samplerName = "dpmpp_2m")
        )

        assertEquals("832", params.width)
        assertEquals("1216", params.height)
        assertEquals("30", params.steps)
        assertEquals("1.0", params.cfg)
        assertEquals("dpmpp_2m", params.sampler)
    }

    @Test
    fun theModelTheUserPickedStaysPicked() {
        // 模板对模型没有主张，恢复参数不该把用户挑的模型换掉
        val start = GenerationParams(models = cache).withSelection(ModelSlot.UNET, "wan_high.safetensors")
        val params = restored(start, WorkflowDefaults(steps = 30))

        assertEquals("wan_high.safetensors", params.selectedUnet)
    }

    @Test
    fun attachedModelsAreCleared() {
        val start = GenerationParams(
            models = cache,
            loraChain = listOf(LoraSelection("style_a.safetensors", 0.8f))
        )
        val params = restored(start, WorkflowDefaults(steps = 30))

        assertTrue(params.loraChain.isEmpty())
        assertTrue(params.highnoiseLoraChain.isEmpty())
        assertTrue(params.lownoiseLoraChain.isEmpty())
    }

    @Test
    fun withoutATemplateTheAppDefaultsApply() {
        val appDefaults = GenerationParams()
        val params = restored(GenerationParams(models = cache, steps = "8", cfg = "3.5"), null)

        assertEquals(appDefaults.steps, params.steps)
        assertEquals(appDefaults.cfg, params.cfg)
        assertEquals(appDefaults.sampler, params.sampler)
    }
}
