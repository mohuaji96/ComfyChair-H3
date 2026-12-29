package sh.hnet.comfychair.burst.model

import sh.hnet.comfychair.workflow.H3Continuation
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

    /** 一段的参考音频名单，加上装不下而被挤出去的那几条。 */
    data class Audios(val names: List<String>, val dropped: List<String>) {
        val fits: Boolean get() = dropped.isEmpty()
    }

    /**
     * 这一段最终提交的参考音频名单，顺序就是音频位顺序。
     *
     * 跟随公共音频时公共的排在前面，本段自己的接在后面；音色是全链同一个人，所以绝大多数
     * 段只会用到公共那一条，段级留空就自动只带公共的。
     *
     * 音频口比图少得多（官方参考生视频满配也只有三路），所以装不下是常事，必须把被挤掉的
     * 报出来。这里不裁不补：一个口都没开的工作流，名单直接全进 dropped，由提交那边决定
     * 是拦下来还是提示。
     */
    fun audioPlan(
        segment: BurstSegment,
        publicNames: List<String>,
        ownNames: List<String>,
        limit: Int
    ): Audios {
        val merged = LinkedHashSet<String>()
        if (segment.usePublicAudios) merged.addAll(publicNames)
        merged.addAll(ownNames)
        val names = merged.toList()
        if (limit <= 0) return Audios(emptyList(), names)
        if (names.size <= limit) return Audios(names, emptyList())
        return Audios(names.take(limit), names.drop(limit))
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
        manualTailName: String? = null,
        /** 跨项目/跨章节自动接上一段时，已提取好的上一段末帧图片名；为空则用链内占位符。 */
        externalTailName: String? = null
    ): Refs {
        val merged = LinkedHashSet<String>()
        if (segment.usePublicAssets) merged.addAll(publicNames)
        merged.addAll(ownNames)
        val names = merged.toMutableList()

        val isAutoTail = segment.continuationMode == ContinuationMode.AUTO_TAIL &&
            (index > 0 || !externalTailName.isNullOrBlank())
        val isManualTail = segment.continuationMode == ContinuationMode.MANUAL_VIDEO && !manualTailName.isNullOrBlank()
        if (!isAutoTail && !isManualTail) return Refs(names, emptyList())
        if (limit <= 0) return Refs(emptyList(), names)
        val room = limit - 1
        val kept = names.take(room)
        val dropped = names.drop(room)
        val out = kept.toMutableList()
        out.add(
            when {
                isAutoTail -> externalTailName ?: TAIL_PLACEHOLDER
                else -> manualTailName!!
            }
        )
        return Refs(out, dropped)
    }

    /** 名单（`referenceNames` 的旧名字，只给装得下的情况用）。 */
    fun referenceNames(
        segment: BurstSegment,
        index: Int,
        publicNames: List<String>,
        ownNames: List<String>,
        limit: Int,
        manualTailName: String? = null,
        externalTailName: String? = null
    ): List<String> = referencePlan(segment, index, publicNames, ownNames, limit, manualTailName, externalTailName).names

    /**
     * 这一段该写哪张图的尾帧声明；不该写就返回 null。
     *
     * 三条同时成立才写：自动尾帧、不是首段、除尾帧外还有别的素材图。首段没有上一段；而只挂
     * 一张尾帧的段等于文生视频，指着它说「这是上一段结尾」只会让模型把唯一那张图当参考图重画。
     */
    fun declarationPicture(segment: BurstSegment, index: Int, names: List<String>): Int? =
        // 只管图号落在第几格，不管开关：开关单独由 declarationState 回答。
        if (segment.continuationMode != ContinuationMode.AUTO_TAIL || index <= 0) null
        else tailPicture(names)

    /** 尾帧落在第几个参考位（1 起算）；没有尾帧就是 null。 */
    fun tailPicture(names: List<String>): Int? =
        names.indexOf(TAIL_PLACEHOLDER).takeIf { it >= 1 }?.plus(1)

    /**
     * 这一段会不会代写尾帧声明，以及不写的原因。
     *
     * 单独列出来，是因为同一个判断有三处要用：界面上决定开关能不能点、点开关时再确认一次、
     * 提交时最后确认一次。三处各写一遍迟早会走岔，一处改了就只改到一处。
     */
    fun declarationState(
        segment: BurstSegment,
        index: Int,
        names: List<String>
    ): DeclarationState {
        if (segment.continuationMode != ContinuationMode.AUTO_TAIL) return DeclarationState.NOT_AUTO
        if (index <= 0) return DeclarationState.FIRST
        if (tailPicture(names) == null) return DeclarationState.TAIL_ONLY
        // 关着就不打扰：用户主动关掉的段，不必再解释为什么没写。
        if (!segment.declarationAuto) return DeclarationState.OFF
        if (H3Continuation.declaredPicture(segment.prompt) != null) return DeclarationState.ALREADY
        return DeclarationState.WRITES
    }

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

/** 尾帧声明这一段会怎么处理。 */
enum class DeclarationState {
    /** 会写。 */
    WRITES,

    /** 用户把开关关了。 */
    OFF,

    /** 正文里已经写了尾帧说明，不再插第二句。 */
    ALREADY,

    /** 第一段没有上一段，无从接起。 */
    FIRST,

    /** 只挂了尾帧、没有别的素材图，这一段等于文生视频。 */
    TAIL_ONLY,

    /** 衔接方式不是自动尾帧。 */
    NOT_AUTO
}
