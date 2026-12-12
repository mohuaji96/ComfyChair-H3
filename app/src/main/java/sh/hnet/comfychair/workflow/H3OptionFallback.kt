package sh.hnet.comfychair.workflow

import sh.hnet.comfychair.model.SamplerOptions

/**
 * 服务器清单没到手时，这几个输入名拿 App 自带的列表兜底。
 *
 * 高级设置里一格是下拉还是输入框，全看服务器有没有回答「这一格允许填什么」。请求超时、
 * 服务器刚重启、改过连接设置后那次刷新失败，清单就是空的，整块界面会一律退回输入框——
 * 看着像选项被改掉了，其实只是这次没问到。采样器、采样调度、放大算法这三样是 ComfyUI
 * 自己的固定取值，App 里本来就带着这份名单（别的页面一直这么兜底），这一页没有理由例外。
 *
 * 自定义节点的那几格（超分质量、稀疏模式、注意力后端、块缓存档位）没有本地名单，只能等
 * 服务器回答，那边靠的是读上次存下的整份清单，不是这张表。
 */
object H3OptionFallback {
    fun forInput(input: String): List<String> = when (input) {
        "sampler_name" -> SamplerOptions.SAMPLERS
        "scheduler" -> SamplerOptions.SCHEDULERS
        "upscale_method" -> SamplerOptions.UPSCALE_METHODS
        else -> emptyList()
    }
}
