package sh.hnet.comfychair.burst.model

import sh.hnet.comfychair.workflow.H3Plan

/**
 * 连拍项目「工作流自带的那套参数」。
 *
 * 两个入口共用这一份口径：新建项目时给初始值，以及项目编辑器里的「恢复默认参数」。
 * 各写一遍的话，改模板时必然有一边走偏。
 */
internal object BurstProjectDefaults {

    /** 读不到工作流结构时的兜底，与 [BurstDefaultParams] 的默认值是同一份。 */
    val fallback = BurstDefaultParams()

    /** 这份工作流自己写着的参数；读不到的项用 [fallback] 兜。 */
    fun of(spec: H3Plan.Spec?): BurstDefaultParams = BurstDefaultParams(
        durationSeconds = spec?.duration?.seconds?.toInt() ?: fallback.durationSeconds,
        steps = spec?.steps?.steps ?: fallback.steps,
        // 比例在模板里常写成「16:9 (Widescreen)」，取括号前那一段
        aspect = spec?.resolution?.aspectRatio?.substringBefore('(')?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallback.aspect,
        resolution = spec?.resolution?.megapixels?.let { "${format(it)} MP" } ?: fallback.resolution
    )

    /**
     * 只把参数恢复成工作流自带值：项目默认的时长、比例、像素量、步数，模型与高级参数
     * （含加速、采样、种子），项目级与各段的附加模型，以及各段时长。
     *
     * 正文、段落顺序与段名、素材及「跟随公共素材」开关、衔接方式、自动代写尾帧、项目名与
     * 所选工作流一概不动 —— 「恢复参数」不该顺手清掉用户写好的稿子和他挑好的图。
     */
    fun restore(project: BurstProject, spec: H3Plan.Spec?): BurstProject {
        val defaults = of(spec)
        return project.copy(
            defaultParams = defaults,
            // extras 只存改过的值，清空就等于全部回落到工作流自带值
            extras = emptyMap(),
            loras = List(BLANK_LORA_SLOTS) { BurstLoRA(modelName = "") },
            segments = project.segments.map { segment ->
                segment.copy(
                    durationSeconds = defaults.durationSeconds,
                    loras = emptyList(),
                    // 段级的步数与尺寸是旧字段，跟着项目默认一起走，免得老数据把旧值又带回来
                    steps = defaults.steps,
                    aspect = defaults.aspect,
                    resolution = defaults.resolution
                )
            }
        )
    }

    private fun format(value: Double): String =
        if (value == Math.floor(value)) value.toInt().toString() else value.toString()
}
