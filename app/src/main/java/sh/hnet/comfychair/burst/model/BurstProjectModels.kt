package sh.hnet.comfychair.burst.model

import java.util.UUID

/**
 * 项目级 LoRA 预置的空槽数，与 H3 主屏一致。
 *
 * 新建项目与恢复默认参数共用这一个数：名字留空的条目在提交前就被滤掉，空槽只是给一个
 * 能直接填的位置，不会变成一次空加载。
 */
const val BLANK_LORA_SLOTS = 2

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
    // 参考音频与参考图分开存：音频要带上真实长度，混在图片表里每一处遍历都得先过滤。
    val audios: List<BurstAudio> = emptyList(),
    // 公共音频：整条链共用的音色参考，顺序即音频位编号。
    val publicAudioIds: List<String> = emptyList(),
    // 模型文件与高级参数，键是工作流里的「节点:输入」，只存改过的值，没改的留空沿用工作流。
    val extras: Map<String, String> = emptyMap(),
    // 项目级追加 LoRA，排在分段自己的 LoRA 前面。
    val loras: List<BurstLoRA> = emptyList(),
    /**
     * 提交时替各段代写尾帧声明，默认开。
     *
     * 写成提交时装配、不写进分段正文：素材增删会让尾帧的图号变化，写死进正文就得追着改号；
     * 而正文是用户自己写的东西，软件不该往里面留字。
     */
    val declarationAuto: Boolean = true,
    // 旧项目的槽位表；新项目只用 publicAssetIds，保留字段只为读得动老数据。
    val slots: List<BurstSlot> = emptyList(),
    val segments: List<BurstSegment> = emptyList(),
    // P1 预留
    val coverAssetId: String? = null,
    val archived: Boolean = false,
    // ---- 剧集 / 章节归属：旧独立项目都为空，行为与以前完全一样 ----
    val seriesId: String = "",
    val chapterId: String = "",
    /** 在本章里的排列顺序，越小越靠前。 */
    val chapterOrder: Int = 0,
    /** 手动指定的起始段号；null 表示按上一项目自动接续。 */
    val manualStartNumber: Int? = null,
    /** 覆盖标记：为 true 时用本项目自己的值，否则跟随章节 → 剧集。 */
    val ownWorkflow: Boolean = true,
    val ownParamFields: Set<String> = emptySet(),
    val ownLoras: Boolean = true,
    val ownExtras: Boolean = true,
    val inheritAssets: Boolean = false,
    val inheritAudios: Boolean = false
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
    /**
     * 已经传到服务器上的文件名，按服务器 ID 分开记。
     *
     * 换一台服务器就是另一套文件系统，同一个名字在那边根本不存在；只记一个名字的话，
     * 换过去就会拿着旧名字去渲染，出来的片子缺一张图还看不出来。
     */
    val serverFileNames: Map<String, String> = emptyMap(),
    val addedAt: Long = System.currentTimeMillis()
) {
    /** 这张图在 [serverId] 那台服务器上的文件名，没传过就是 null。 */
    fun serverFileNameOn(serverId: String?): String? =
        serverId?.takeIf { it.isNotBlank() }?.let { serverFileNames[it] }

    /** 记下这张图在 [serverId] 上的文件名；服务器说不清时不记，免得下次照着一句空话跳过上传。 */
    fun withServerFileName(serverId: String?, name: String?): BurstAsset =
        if (serverId.isNullOrBlank() || name.isNullOrBlank()) this
        else copy(serverFileNames = serverFileNames + (serverId to name))
}

/**
 * 项目参考音频：给工作流的独立音频参考口喂音色。
 *
 * 与 [BurstAsset] 分开一套，理由有两条：音频必须带上真实长度（界面上要显示，也要提醒
 * 「这条不会被裁，整条都当参考」），而图片表在十几处被当作参考图直接遍历，混进来就得
 * 每一处都记得过滤，漏一处就是一张图变成一条音频去渲染。
 */
data class BurstAudio(
    val id: String = UUID.randomUUID().toString(),
    val localUri: String,
    val fileName: String,
    /**
     * 这条音频有多长（秒），读不出来是 0。
     *
     * 只用来给人看和提示，绝不参与分段时长计算：成片多长由分段的秒数决定，音频只是被编码
     * 成参考条件送进去，不会被裁剪，也不会把片子拉长。
     */
    val durationSeconds: Double = 0.0,
    // 与图片素材同一套：换一台服务器就是另一个文件系统，只记一个名字会拿旧名字去渲染。
    val serverFileNames: Map<String, String> = emptyMap(),
    val addedAt: Long = System.currentTimeMillis()
) {
    /** 这条音频在 [serverId] 那台服务器上的文件名，没传过就是 null。 */
    fun serverFileNameOn(serverId: String?): String? =
        serverId?.takeIf { it.isNotBlank() }?.let { serverFileNames[it] }

    fun withServerFileName(serverId: String?, name: String?): BurstAudio =
        if (serverId.isNullOrBlank() || name.isNullOrBlank()) this
        else copy(serverFileNames = serverFileNames + (serverId to name))

    /** 界面上那一行「3.2 秒」；读不出来时不写假数字。 */
    fun lengthLabel(): String =
        if (durationSeconds > 0) String.format(java.util.Locale.US, "%.1fs", durationSeconds) else ""
}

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
    /**
     * 提交时替这一段代写尾帧声明。默认关：各段的稿子情况不一样，默认开着会在用户已经写好
     * 声明、而软件又没认出来的稿子上多写一句，两个声明互相打架比少一句更糟。
     */
    val declarationAuto: Boolean = false,
    // 是否跟随公共素材。关掉后只用本段自己加的图；改任意一格会自动关掉。
    val usePublicAssets: Boolean = true,
    // 本段自己加的图，排在公共素材之后、尾帧之前。
    val ownAssetIds: List<String> = emptyList(),
    /**
     * 这一段是否沿用公共音频。
     *
     * 与图片那个开关分开：图片关掉是「这一段不用公共图」，音频关掉是「这一段换个人说话」。
     * 两件事经常不同时发生 —— 人物照旧用公共图，只是这一句换了个声音。
     */
    val usePublicAudios: Boolean = true,
    // 本段自己加的音频，排在公共音频之后。
    val ownAudioIds: List<String> = emptyList(),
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
    val archived: Boolean = false,
    /**
     * 最后一次与服务端对上号的时刻。
     *
     * 快照是本地文件，服务端那边已经停了、这边没人再去读，文件就永远停在最后那一屏。
     * 有了这个时间戳，列表才敢说「这条是 12 分钟前读到的」，而不是把一个上一小时的
     * 进度当成正在跑。0 表示从来没读到过（老记录或刚提交）。
     */
    val lastSyncAt: Long = 0L,
    /** 当前这一段在服务端的位置：on_card 正在生成 / in_line 排队中 / null 还没读到。 */
    val spot: String? = null,
    /** 这一段排队等了多久、真正在卡上跑了多久（秒），由服务端分开计时。 */
    val queuedSec: Int = 0,
    val runningSec: Int = 0,
    /**
     * 有几段是从一个已经变了的起点出来的。
     *
     * 只重跑中间某一段时，它后面已完成的段被保留、文件也留着，但接的尾帧已经不是现在这个
     * 了。默认值 0 是升级前的老记录与老插件：那时没有这个说法。
     */
    val staleSegments: Int = 0,
    /** 停下来的原因代号，目前只有 queue_timeout：排队等到上限，一段都没生成。 */
    val errorCode: String? = null,
    /**
     * 这条链交给哪台服务器跑的。
     *
     * 链是存在某一台服务器上的，控制、轮询、归档、删除都只能问那一台。换服务器之后若照旧
     * 拿本地记录去问，得到的回答是「没有这条链」，而界面会把它显示成任务丢了。空串是升级
     * 前的老记录，那时没有这个概念，按「不确定」处理，不做拦截。
     */
    val serverId: String = "",
    /**
     * 服务器上已经没有这条链了。
     *
     * 最常见的一种情况是插件侧点了「清理」：本地这二十条记录还在，服务端一条都不剩，
     * 于是重跑、归档、明细、查看结果全都没得可读。以前每次点击只换来一句
     * `unknown_chain`，用户只能一条条试过去。记下来是为了让卡片自己说清楚，
     * 并把还能用的路（复制、重新提交快照）摆到明面上。
     */
    val serverMissing: Boolean = false,
    /** 提交时这条链第一段在全章里的段号；老记录没有，按 1 算。 */
    val segmentStartNumber: Int = 1,
    /**
     * 提交那一刻所属的剧集与章节。图库按它分层、插件按它决定输出文件夹；
     * 之后改名或移动项目都不改这几项，老记录是空串，留在第一层。
     */
    val seriesId: String = "",
    val chapterId: String = "",
    val seriesName: String = "",
    val chapterName: String = ""
) {
    val taskId: String get() = id
    val projectName: String get() = name

    /** 排队中：进度条不该动，用时显示的是等待时间而不是生成时间。 */
    val queued: Boolean get() = status == "queued" || spot == "in_line"

    /**
     * 从来没有从服务器读到过这条链（[lastSyncAt] 还是 0）。
     *
     * 和「读到过、但已经很久」是两件事：一个从没对上号的任务，任何「N 分钟前」都是拿 1970 年
     * 减出来的，说它有「最后一次」更是假话。这两种情况必须分开说。
     */
    fun neverSynced(): Boolean = lastSyncAt <= 0L

    /**
     * 还在「进行中」但已经久没对上号。
     *
     * 只在读过服务器（[lastSyncAt] > 0）之后才谈得上「久」：没读过的一律交给 [neverSynced]。
     */
    fun isStale(now: Long = System.currentTimeMillis()): Boolean =
        status in LIVE_STATUSES && lastSyncAt > 0L && now - lastSyncAt > STALE_AFTER_MS

    companion object {
        /** 这些状态会自己变；其余都是终态，读一次就不再变。 */
        val LIVE_STATUSES = setOf("running", "queued", "submitting", "pausing", "stopping")

        /**
         * 多久没对上号就算「说不清」。
         *
         * 读数有两处来源：后台服务 5 秒一轮，队列抽屉 5 秒一轮。原来设 20 秒（两轮），一次
         * 超时加上一次慢读就会跳到「状态未知」——那时屏幕上其实只是差了一拍。四十秒是八轮，
         * 足够跨过断网重连与服务器忙的时候，又不至于把一条真的停了十分钟的链当成在跑。
         */
        const val STALE_AFTER_MS = 40_000L
    }
}
