package sh.hnet.comfychair.burst.model

import sh.hnet.comfychair.workflow.H3Plan

/**
 * 整图提交前的纯装配逻辑：每段带哪几张参考图、LoRA 怎么叠、高级参数写回什么类型。
 *
 * 抽成独立对象是为了能单测 —— [sh.hnet.comfychair.burst.ui.BurstTaskCoordinator] 带 Android
 * 依赖，测不动，而这些算错一处就会整条链在服务器上被拒。
 */
object BurstChainPlan {

    /** 插件认的尾帧占位符：整图里写它，服务器接手时换成上一段的末帧。 */
    const val TAIL_PLACEHOLDER = "h3relay_tail"

    /** 一段的参考图名单，加上装不下而被挤出去的那几张。 */
    data class Refs(val names: List<String>, val dropped: List<String>) {
        val fits: Boolean get() = dropped.isEmpty()
    }

    /**
     * 一段最终提交的参考图名单，顺序就是槽位顺序。
     *
     * 跟随公共素材时公共图排在最前，本段自己加的图接在后面；第二段起尾帧占最后一格，
     * 所以要先让掉超出的一张 —— 否则最后一张图会被挤到没有槽位，提交直接报错。
     *
     * 让掉的那几张会一起报出来。以前是悄悄砍掉队尾，用户以为自己选的图都在里面，
     * 出来的片子只有画面没有别的解释。
     */
    fun referencePlan(
        segment: BurstSegment,
        index: Int,
        publicNames: List<String>,
        ownNames: List<String>,
        limit: Int,
        manualTailName: String? = null
    ): Refs {
        val merged = LinkedHashSet<String>()
        if (segment.usePublicAssets) merged.addAll(publicNames)
        merged.addAll(ownNames)
        val names = merged.toMutableList()

        val isAutoTail = segment.continuationMode == ContinuationMode.AUTO_TAIL && index > 0
        val isManualTail = segment.continuationMode == ContinuationMode.MANUAL_VIDEO && !manualTailName.isNullOrBlank()
        if (!isAutoTail && !isManualTail) return Refs(names, emptyList())
        if (limit <= 0) return Refs(emptyList(), names)
        val room = limit - 1
        val kept = names.take(room)
        val dropped = names.drop(room)
        val out = kept.toMutableList()
        out.add(if (isAutoTail) TAIL_PLACEHOLDER else manualTailName!!)
        return Refs(out, dropped)
    }

    /** 名单（`referenceNames` 的旧名字，只给装得下的情况用）。 */
    fun referenceNames(
        segment: BurstSegment,
        index: Int,
        publicNames: List<String>,
        ownNames: List<String>,
        limit: Int,
        manualTailName: String? = null
    ): List<String> = referencePlan(segment, index, publicNames, ownNames, limit, manualTailName).names

    /**
     * 项目级 LoRA 在前、本段在后，同一个文件重复时以本段权重为准。
     *
     * 走的是追加链，不动工作流自己那几个 LoRA 加载器，所以换工作流也不会打架。
     */
    fun mergedLoras(project: BurstProject, segment: BurstSegment): List<H3Plan.LoraAdd> {
        val ordered = LinkedHashMap<String, Double>()
        project.loras.forEach { if (it.modelName.isNotBlank()) ordered[it.modelName] = it.weight.toDouble() }
        segment.loras.forEach { if (it.modelName.isNotBlank()) ordered[it.modelName] = it.weight.toDouble() }
        return ordered.entries.take(H3Plan.LoraAdd.MAX_ENTRIES).map {
            H3Plan.LoraAdd(
                it.key,
                it.value.coerceIn(H3Plan.LoraAdd.MIN_STRENGTH, H3Plan.LoraAdd.MAX_STRENGTH)
            )
        }
    }

    /**
     * 项目里存的是输入框里的文本，写回图里要拿回原来的类型。
     *
     * 类型以工作流自己声明的为准：整数还是整数，开关还是布尔，不然服务端会因为类型不对整份
     * 拒收。认不出的键（换了工作流留下的旧键）直接丢掉。
     */
    fun typedExtras(spec: H3Plan.Spec, raw: Map<String, String>): Map<String, Any> {
        if (raw.isEmpty()) return emptyMap()
        val types = LinkedHashMap<String, Any>()
        spec.extras.forEach { types[it.key] = it.value }
        listOfNotNull(spec.unet, spec.clip, spec.videoVae, spec.audioVae).forEach { types[it.key] = it.value }
        val out = LinkedHashMap<String, Any>()
        raw.forEach { (key, text) ->
            val original = types[key] ?: return@forEach
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return@forEach
            val value: Any = when (original) {
                is Boolean -> trimmed.toBooleanStrictOrNull() ?: return@forEach
                is Int -> trimmed.toIntOrNull() ?: trimmed.toDoubleOrNull() ?: return@forEach
                is Long -> trimmed.toLongOrNull() ?: return@forEach
                is Number -> trimmed.toDoubleOrNull() ?: return@forEach
                else -> trimmed
            }
            out[key] = value
        }
        return out
    }
}
