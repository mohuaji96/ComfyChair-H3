package sh.hnet.comfychair.burst.model

import java.util.UUID

/**
 * 连拍项目完整实体。
 *
 * 每个项目拥有独立的公共素材库、工作流参考图槽位映射、视频分段列表与默认参数。
 * 多个项目在本地完全隔离，草稿编辑与已提交给 Relay 的任务快照彻底解耦。
 */
data class BurstProject(
    val id: String = UUID.randomUUID().toString(),
    // 名字留空，显示时再取本地化的默认名：写死的中文会被英文界面原样带出去。
    val name: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    // 这条链交给哪个工作流跑。进项目时继承主屏当前选择，之后跟着项目走，换项目不换工作流。
    val workflowId: String = "",
    val defaultParams: BurstDefaultParams = BurstDefaultParams(),
    val assets: List<BurstAsset> = emptyList(),
    // 公共素材：整条链共用的参考图，顺序即参考位编号。旧项目的槽位映射在读取时折算到这里。
    val publicAssetIds: List<String> = emptyList(),
    // 模型文件与高级参数，键是工作流里的「节点:输入」，只存改过的值，没改的留空沿用工作流。
    val extras: Map<String, String> = emptyMap(),
    // 项目级追加 LoRA，排在分段自己的 LoRA 前面。
    val loras: List<BurstLoRA> = emptyList(),
    // 旧项目的槽位表；新项目只用 publicAssetIds，保留字段只为读得动老数据。
    val slots: List<BurstSlot> = emptyList(),
    val segments: List<BurstSegment> = emptyList(),
    // P1 预留
    val coverAssetId: String? = null,
    val archived: Boolean = false
)

/**
 * 项目中心列表秒开摘要。
 */
data class BurstProjectSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val segmentCount: Int,
    val assetCount: Int,
    val slotCount: Int
)

/**
 * 项目默认参数：新建分段时的初始配置。
 */
data class BurstDefaultParams(
    val durationSeconds: Int = 10,
    val steps: Int = 20,
    val aspect: String = "16:9",
    val resolution: String = "0.4 MP"
)

/**
 * 项目公共素材：在当前项目内部共享，对应工作流参考图输入。
 */
data class BurstAsset(
    val id: String = UUID.randomUUID().toString(),
    val localUri: String,
    val fileName: String,
    val serverFileName: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

/**
 * 参考图槽位映射：slotIndex 对应工作流 Picture 1..N。
 */
data class BurstSlot(
    val slotIndex: Int,
    val assetId: String? = null,
    val isAutoTailSlot: Boolean = false
)

/**
 * 视频分段实体：纵向折叠卡片核心数据。
 */
data class BurstSegment(
    val id: String = UUID.randomUUID().toString(),
    // 默认名由界面按序号生成，存盘里不放中文。
    val name: String = "",
    val prompt: String = "",
    // 只有时长按段算：长视频各段的节拍本来就不一样。步数、比例、像素量统一走项目默认参数。
    val durationSeconds: Int = 10,
    val continuationMode: ContinuationMode = ContinuationMode.AUTO_TAIL,
    val manualVideoUri: String? = null,
    // 是否跟随公共素材。关掉后只用本段自己加的图；改任意一格会自动关掉。
    val usePublicAssets: Boolean = true,
    // 本段自己加的图，排在公共素材之后、尾帧之前。
    val ownAssetIds: List<String> = emptyList(),
    val loras: List<BurstLoRA> = emptyList(),
    // 旧字段：段级步数与尺寸已并入项目默认参数，保留只为读得动老项目。
    val steps: Int = 20,
    val aspect: String = "16:9",
    val resolution: String = "0.4 MP",
    val referencedAssetIds: Set<String> = emptySet()
)

/**
 * 衔接方式。
 */
enum class ContinuationMode(val wire: String) {
    AUTO_TAIL("auto_tail"),        // 自动尾帧（使用最后一个参考图槽位）
    NO_TAIL("no_tail"),            // 不使用尾帧衔接
    MANUAL_VIDEO("manual_video");  // 手动上传上一段视频

    companion object {
        fun fromWire(value: String?): ContinuationMode =
            entries.firstOrNull { it.wire == value } ?: AUTO_TAIL
    }
}

/**
 * 分段独立 LoRA 配置。
 */
data class BurstLoRA(
    val id: String = UUID.randomUUID().toString(),
    val modelName: String,
    val weight: Float = 1.0f
)

/**
 * 素材引用检查结果。
 */
data class AssetReferences(
    val assetId: String,
    val referencingSlots: List<BurstSlot>,
    val referencingSegments: List<BurstSegment>
) {
    val isReferenced: Boolean get() = referencingSlots.isNotEmpty() || referencingSegments.isNotEmpty()
}

/**
 * 提交给 Relay 的不可变任务快照。
 */
data class BurstTaskSnapshot(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val projectId: String,
    val createdAt: Long = System.currentTimeMillis(),
    val submittedAt: Long = System.currentTimeMillis(),
    val templateId: String = "",
    val totalSegments: Int = 0,
    val currentSegment: Int = 1,
    val progress: Int = 0,
    val status: String = "running",
    val errorMessage: String? = null,
    val segments: List<BurstSegment> = emptyList(),
    val snapshot: BurstProject? = null,
    val rawChainPayload: String = "",
    val currentPromptId: String? = null,
    val currentStep: Int? = null,
    val totalSteps: Int? = null,
    // 插件侧是否已归档。旧记录没有这个字段，读出来是 false，跟以前一样可见。
    val archived: Boolean = false
) {
    val taskId: String get() = id
    val projectName: String get() = name
}
