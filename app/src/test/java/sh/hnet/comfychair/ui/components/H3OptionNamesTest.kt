package sh.hnet.comfychair.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.model.SamplerOptions

/**
 * 服务器发下来的可选值有多少个，界面就得有多少种说法。少一个，那一项在菜单里
 * 就退回英文标识；多一个，说明表里还留着服务器已经删掉的老值。
 *
 * 下面这几份名单是照服务器 /object_info 的声明抄的，改动要跟着服务器走。
 */
class H3OptionNamesTest {

    private val rtxQuality = listOf(
        "BICUBIC", "LOW", "MEDIUM", "HIGH", "ULTRA",
        "DENOISE_LOW", "DENOISE_MEDIUM", "DENOISE_HIGH", "DENOISE_ULTRA",
        "DEBLUR_LOW", "DEBLUR_MEDIUM", "DEBLUR_HIGH", "DEBLUR_ULTRA",
        "HIGHBITRATE_LOW", "HIGHBITRATE_MEDIUM", "HIGHBITRATE_HIGH", "HIGHBITRATE_ULTRA",
        "STREAMING_MEDIUM", "STREAMING_ULTRA"
    )
    private val imageEncoding = listOf("8-bit RGB", "10-bit RGB (RGB10A2)")
    private val sparseMethods = listOf("sol-attn", "sla", "vsa")
    private val blockCacheModes = listOf(
        "H3 Safe — 0.08 / max 2", "H3 Fast — 0.10 / max 2", "H3 Aggressive — 0.12 / max 2",
        "Custom — manual values", "Off"
    )

    @Test
    fun `every option the server declares has a name of its own`() {
        val missing = (rtxQuality + imageEncoding + sparseMethods + blockCacheModes)
            .filterNot { H3_OPTION_NAMES.containsKey(it) }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `the table holds nothing the server no longer offers`() {
        val known = (rtxQuality + imageEncoding + sparseMethods + blockCacheModes).toSet()
        val stale = H3_OPTION_NAMES.keys.filterNot { it in known }
        assertEquals(emptyList<String>(), stale)
    }

    @Test
    fun `samples are offered in the order the server declares them`() {
        assertEquals(45, SamplerOptions.SAMPLERS.size)
        assertEquals("euler", SamplerOptions.SAMPLERS.first())
        assertEquals("uni_pc_bh2", SamplerOptions.SAMPLERS.last())
        // 三处曾经漏掉的取值：漏了就没有这一项，换工作流时会被静默退回默认
        assertTrue(SamplerOptions.SAMPLERS.containsAll(listOf("exp_heun_2_x0", "cfgpp_ud10_ab", "ddim")))
    }

    @Test
    fun `the sampler list has no duplicates`() {
        assertEquals(SamplerOptions.SAMPLERS.size, SamplerOptions.SAMPLERS.distinct().size)
    }
}
