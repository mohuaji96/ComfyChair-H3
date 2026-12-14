package sh.hnet.comfychair.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import sh.hnet.comfychair.R

/**
 * 服务器把可选项的值当标识发下来（ULTRA、sla…），直接摆在界面上等于让人猜。
 *
 * 这张表只负责「怎么说」：收起状态与菜单里显示软件自己的说法，写回工作流的
 * 仍是服务器给的原值 —— 换了说法不能把提交改坏。表里没有的值原样显示，绝不猜。
 */
@Composable
fun h3OptionName(value: String): String? {
    val id = H3_OPTION_NAMES[value] ?: return null
    return stringResource(id)
}

/** 选项值与中文说法的对照。只收软件有把握的那几组：超分质量、图像编码、稀疏方法、块缓存档位。 */
val H3_OPTION_NAMES: Map<String, Int> = mapOf(
    // RTX 超分质量：五档基础 + 降噪、去模糊、高码率、串流四组
    "BICUBIC" to R.string.h3_opt_rtx_bicubic,
    "LOW" to R.string.h3_opt_rtx_low,
    "MEDIUM" to R.string.h3_opt_rtx_medium,
    "HIGH" to R.string.h3_opt_rtx_high,
    "ULTRA" to R.string.h3_opt_rtx_ultra,
    "DENOISE_LOW" to R.string.h3_opt_rtx_denoise_low,
    "DENOISE_MEDIUM" to R.string.h3_opt_rtx_denoise_medium,
    "DENOISE_HIGH" to R.string.h3_opt_rtx_denoise_high,
    "DENOISE_ULTRA" to R.string.h3_opt_rtx_denoise_ultra,
    "DEBLUR_LOW" to R.string.h3_opt_rtx_deblur_low,
    "DEBLUR_MEDIUM" to R.string.h3_opt_rtx_deblur_medium,
    "DEBLUR_HIGH" to R.string.h3_opt_rtx_deblur_high,
    "DEBLUR_ULTRA" to R.string.h3_opt_rtx_deblur_ultra,
    "HIGHBITRATE_LOW" to R.string.h3_opt_rtx_highbitrate_low,
    "HIGHBITRATE_MEDIUM" to R.string.h3_opt_rtx_highbitrate_medium,
    "HIGHBITRATE_HIGH" to R.string.h3_opt_rtx_highbitrate_high,
    "HIGHBITRATE_ULTRA" to R.string.h3_opt_rtx_highbitrate_ultra,
    "STREAMING_MEDIUM" to R.string.h3_opt_rtx_streaming_medium,
    "STREAMING_ULTRA" to R.string.h3_opt_rtx_streaming_ultra,

    // RTX 图像编码
    "8-bit RGB" to R.string.h3_opt_enc_8bit,
    "10-bit RGB (RGB10A2)" to R.string.h3_opt_enc_10bit,

    // 稀疏注意力的三种方法
    "sol-attn" to R.string.h3_opt_sparse_sol_attn,
    "sla" to R.string.h3_opt_sparse_sla,
    "vsa" to R.string.h3_opt_sparse_vsa,

    // 块缓存档位
    "H3 Safe — 0.08 / max 2" to R.string.h3_opt_cache_safe,
    "H3 Fast — 0.10 / max 2" to R.string.h3_opt_cache_fast,
    "H3 Aggressive — 0.12 / max 2" to R.string.h3_opt_cache_aggressive,
    "Custom — manual values" to R.string.h3_opt_cache_custom,
    "Off" to R.string.h3_opt_cache_off
)
