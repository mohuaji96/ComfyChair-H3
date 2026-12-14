package sh.hnet.comfychair.workflow

/**
 * 稀疏注意力的方法决定用哪个参数：sol-attn 用阈值 τ，sla 与 vsa 用保留比例。
 *
 * 模板里只有当前方法那一个参数，另一个是界面按服务器默认值补出来的。两格都留着，
 * 由这里按当前方法只放出对的那一格 —— 不对的那格节点读不到，摆在那里等于让人白填。
 * 切换方法不改已经填过的值：面板只决定显示哪一格，写回仍然由用户按键触发。
 */
object H3SparseParams {
    const val NODE = "BlockSparseAttention"
    const val METHOD_INPUT = "selection"
    const val TAU_INPUT = "selection.tau"
    const val KEEP_INPUT = "selection.keep_percent"

    /** 自适应阈值那条：按分数分布选块，没有保留比例这一说。 */
    const val SOL_ATTN = "sol-attn"

    /** 服务器给这两个参数声明的默认值，模板缺项时用它们填出来。 */
    const val TAU_DEFAULT = 1.3
    const val KEEP_DEFAULT = 10.0

    /** 当前选中的方法；模板里没有这一格时空串，按「不是 sol-attn」处理。 */
    fun method(extras: List<H3Plan.Extra>, values: Map<String, String>): String =
        extras.firstOrNull { it.nodeClass == NODE && it.input == METHOD_INPUT }
            ?.let { values[it.key] ?: it.value.toString() }
            .orEmpty()

    /** 去掉当前方法用不上的那一格，其余原样保留。 */
    fun visible(extras: List<H3Plan.Extra>, values: Map<String, String>): List<H3Plan.Extra> {
        val solAttn = method(extras, values) == SOL_ATTN
        return extras.filter { extra ->
            if (extra.nodeClass != NODE) true
            else when (extra.input) {
                TAU_INPUT -> solAttn
                KEEP_INPUT -> !solAttn
                else -> true
            }
        }
    }
}

/**
 * RTX 超分节点里有两组模式按原分辨率处理：降噪与去模糊。这两种时候倍率那格不起作用，
 * 面板照样显示它，但得说一句，否则用户会以为放大倍数没生效。
 */
object H3RtxParams {
    const val NODE = "RTXVideoSuperResolution"
    private const val QUALITY_INPUT = "quality"

    fun keepsInputSize(extras: List<H3Plan.Extra>, values: Map<String, String>): Boolean {
        val extra = extras.firstOrNull { it.nodeClass == NODE && it.input == QUALITY_INPUT } ?: return false
        val quality = values[extra.key] ?: extra.value.toString()
        return quality.startsWith("DENOISE_") || quality.startsWith("DEBLUR_")
    }
}
