package sh.hnet.comfychair.burst.ui

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sh.hnet.comfychair.ComfyUIClient
import sh.hnet.comfychair.R
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstAudio
import sh.hnet.comfychair.burst.model.BurstChainPlan
import sh.hnet.comfychair.burst.model.ContinuationMode
import sh.hnet.comfychair.burst.model.DeclarationState
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskOwnership
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.workflow.H3Continuation
import sh.hnet.comfychair.workflow.H3Plan
import sh.hnet.comfychair.workflow.H3RelayClient
import sh.hnet.comfychair.WorkflowManager
import sh.hnet.comfychair.storage.SequenceStore
import sh.hnet.comfychair.workflow.H3SamplingPreview
import sh.hnet.comfychair.ui.components.H3SamplingPreviewState
import sh.hnet.comfychair.queue.H3RelayChain
import sh.hnet.comfychair.storage.LoraTriggerStore
import sh.hnet.comfychair.util.LoraTriggerAssembly
import sh.hnet.comfychair.util.VideoFrames
import java.io.File
import java.util.UUID

/** Process-wide guard so rapid double taps on Submit only start one submission per project. */
object BurstSubmitGate {
    private val _active = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    val active: kotlinx.coroutines.flow.StateFlow<Set<String>> = _active

    @Synchronized
    fun tryBegin(key: String): Boolean {
        if (key in _active.value) return false
        _active.value = _active.value + key
        return true
    }

    @Synchronized
    fun end(key: String) {
        _active.value = _active.value - key
    }
}

/**
 * 连拍任务提交通讯与状态协调器
 */
object BurstTaskCoordinator {

    /**
     * 这张图在 [serverId] 那台服务器上的文件名；没传过就传一次。
     *
     * 名字按服务器分开记：换一台服务器就是另一套文件系统，拿上一台的名字过去只会让那边找不到图。
     */
    suspend fun uploadAssetIfNeeded(
        context: Context,
        client: ComfyUIClient,
        asset: BurstAsset,
        serverId: String? = null
    ): String? =
        withContext(Dispatchers.IO) {
            asset.serverFileNameOn(serverId)?.let { return@withContext it }
            val file = File(asset.localUri)
            if (!file.exists() || file.length() == 0L) return@withContext null
            val bytes = file.readBytes()
            val uploadName = "burst_${UUID.randomUUID().toString().take(8)}_${file.name.ifBlank { "asset.png" }}"
            var serverName: String? = null
            val deferred = CompletableDeferred<Boolean>()
            client.uploadImage(bytes, uploadName, overwrite = false, returnFullPath = true) { ok, name, _, _ ->
                if (ok && name != null) {
                    serverName = name
                    deferred.complete(true)
                } else {
                    deferred.complete(false)
                }
            }
            deferred.await()
            serverName
        }

    /**
     * 这条音频在 [serverId] 那台服务器上的文件名；没传过就传一次。
     *
     * 音频走的还是同一个 `/upload/image`：ComfyUI 那个口收任何输入文件，靠扩展名和 MIME
     * 判断怎么存。这里必须把 MIME 一起带上，不能沿用默认的 image/png —— 否则服务器那边
     * 会把一条音频登记成一张图，音频加载节点按图片去解就整段失败。
     */
    suspend fun uploadAudioIfNeeded(
        context: Context,
        client: ComfyUIClient,
        audio: BurstAudio,
        serverId: String? = null
    ): String? =
        withContext(Dispatchers.IO) {
            audio.serverFileNameOn(serverId)?.let { return@withContext it }
            val file = File(audio.localUri)
            if (!file.exists() || file.length() == 0L) return@withContext null
            val bytes = file.readBytes()
            // 扩展名沿用原文件；连扩展名都没有的，用 m4a —— H3 那边对这个容器最宽容。
            val ext = file.extension.lowercase().ifBlank { "m4a" }
            val uploadName = "burst_audio_${UUID.randomUUID().toString().take(8)}.${ext}"
            var serverName: String? = null
            val deferred = CompletableDeferred<Boolean>()
            client.uploadImage(
                bytes,
                uploadName,
                overwrite = false,
                returnFullPath = true,
                mimeType = audioMime(ext)
            ) { ok, name, _, _ ->
                if (ok && name != null) {
                    serverName = name
                    deferred.complete(true)
                } else {
                    deferred.complete(false)
                }
            }
            deferred.await()
            serverName
        }

    /** 按扩展名给一个音频 MIME；认不出的按 mp3 报，服务器那边主要看文件名。 */
    private fun audioMime(ext: String): String = when (ext) {
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        else -> "audio/mpeg"
    }

    /**
     * Public entry: one in-flight submission per project at a time. A second tap returns a
     * failure immediately instead of uploading everything and creating another chain.
     */
    suspend fun buildAndSubmitProject(
        context: Context,
        client: ComfyUIClient,
        project: BurstProject,
        taskStore: BurstTaskStore,
        templateId: String = "",
        chainId: String? = null,
        projectStore: BurstProjectStore? = null
    ): Result<BurstTaskSnapshot> {
        val key = project.id
        if (!BurstSubmitGate.tryBegin(key)) {
            return Result.failure(Exception(context.getString(R.string.h3_burst_submitting_toast)))
        }
        return try {
            buildAndSubmitProjectLocked(context, client, project, taskStore, templateId, chainId, projectStore)
        } finally {
            BurstSubmitGate.end(key)
        }
    }

    /**
     * @param chainId the id an earlier attempt used, when this is a retry. Reusing it is what
     *   keeps a retry from becoming a second chain: the server already knows the first one,
     *   and answers `duplicate_chain` instead of rendering the same segments again.
     */
    private suspend fun buildAndSubmitProjectLocked(
        context: Context,
        client: ComfyUIClient,
        sourceProject: BurstProject,
        taskStore: BurstTaskStore,
        templateId: String = "",
        chainId: String? = null,
        projectStore: BurstProjectStore? = null
    ): Result<BurstTaskSnapshot> = withContext(Dispatchers.IO) {
        val chainId = chainId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        // 这一趟交给哪台服务器：素材名与任务记录都按它分开算。
        val serverId = ConnectionManager.currentServerId

        // 上一次要发的东西，可能上一次已经发出去了：回答丢了、进程被杀、切走了页面。
        // 那份正文当时就写进了快照，这里原样再发一遍。
        //
        // 重走一遍提交会重新上传素材（拿到新的随机文件名），并按此刻的设置重画整图；
        // 服务器按计划摘要一比就是另一份计划，于是正确地拒绝，而手机把一条早已受理
        // 的链标成失败。换过服务器则不能复用：那份正文里的图片名在那边不存在。
        taskStore.getSnapshot(chainId)?.let { saved ->
            val reuse = saved.rawChainPayload.takeIf { it.isNotBlank() }
            val sameServer = saved.serverId.isBlank() || serverId.isNullOrBlank() ||
                saved.serverId == serverId
            if (reuse != null && sameServer) {
                runCatching { JSONObject(reuse) }.getOrNull()?.let { savedBody ->
                    return@withContext deliver(context, client, taskStore, saved, savedBody)
                }
            }
        }

        // 跨项目 / 跨章节自动衔接：首段要接上一段成片的末帧，提交前先取出来。
        // 上一段没完成、视频丢了、抽不出尾帧都直接失败，不静默降级成独立生成。
        val prepared = prepareCrossProjectTail(context, client, sourceProject, taskStore)
        if (prepared.isFailure) {
            return@withContext Result.failure(prepared.exceptionOrNull()!!)
        }
        val project = prepared.getOrThrow()

        // 项目挂在剧集章节里时，把三层的名字带上：插件按它决定输出文件夹，快照按它进图库的分层。
        // 独立项目、或剧集/章节已被删掉（对不上编号）时一律留空，插件就按一层项目文件夹走。
        val owner = if (project.chapterId.isNotBlank()) {
            (projectStore ?: BurstProjectStore(context)).loadSeries()
                .firstOrNull { it.id == project.seriesId }
                ?.let { series -> series to series.chapters.firstOrNull { it.id == project.chapterId } }
        } else null
        val ownerSeries = owner?.takeIf { it.second != null }?.first
        val ownerChapter = owner?.second
        val seriesId = ownerSeries?.id.orEmpty()
        val chapterId = ownerChapter?.id.orEmpty()
        val seriesName = ownerSeries?.name.orEmpty()
        val chapterName = ownerChapter?.name.orEmpty()

        // 整图模式：项目选的工作流决定节点结构，每段自己画一份完整图再提交。
        // 模板模式只发数字，模型、LoRA、采样器都改不到；这里改什么都写进图里，插件原样执行。
        val workflow = WorkflowManager.getWorkflowById(templateId)
            ?: return@withContext Result.failure(Exception(context.getString(R.string.h3_burst_err_workflow_missing, templateId)))
        val spec = H3Plan.resolve(workflow.jsonContent)
            ?: return@withContext Result.failure(Exception(context.getString(R.string.h3_burst_err_not_h3)))
        val aspectOptions = ConnectionManager.nodeTypeRegistry
            .getInputDefinition("ResolutionSelector", "aspect_ratio")?.options.orEmpty()

        // 1. 上传这段链真正会用到的素材
        val usedIds = buildSet {
            addAll(project.publicAssetIds)
            project.segments.forEach {
                addAll(it.ownAssetIds)
                it.manualVideoUri?.let { uri -> add(uri) }
            }
        }
        val limit = H3Plan.refLimit(spec)

        // 名单里点得到、素材列表里已经没有了（删图、或别处改过项目）：这一段的参考位会整位
        // 往前挪，画出来的片子跟用户看到的不是同一份。宁可说清楚，也不静默少一张图。
        val known = project.assets.map { it.id }.toSet()
        val orphans = usedIds - known
        if (orphans.isNotEmpty()) {
            return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_orphan_assets, orphans.size))
            )
        }

        // 1.5 装不下就先说，别等上传完十张图再让服务器砍队尾。
        // 名字用素材自己的文件名，用户才知道是哪张图被挤出去了。
        val nameOf = project.assets.associateBy({ it.id }, { it.fileName.ifBlank { it.id } })
        val overflow = project.segments.mapIndexedNotNull { idx, seg ->
            val plan = BurstChainPlan.referencePlan(
                segment = seg,
                index = idx,
                publicNames = project.publicAssetIds,
                ownNames = seg.ownAssetIds,
                limit = limit,
                manualTailName = seg.manualVideoUri
            )
            if (plan.fits) null
            else context.getString(
                R.string.h3_burst_err_refs_overflow_segment,
                idx + 1,
                plan.dropped.joinToString("、") { nameOf[it] ?: it },
                limit
            )
        }
        if (overflow.isNotEmpty()) {
            return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_refs_overflow, overflow.joinToString("\n")))
            )
        }

        val assetMap = mutableMapOf<String, String>()
        val failed = mutableListOf<String>()
        project.assets.filter { it.id in usedIds }.forEach { asset ->
            val serverName = uploadAssetIfNeeded(context, client, asset, serverId)
            if (serverName != null) assetMap[asset.id] = serverName
            else failed.add(asset.fileName.ifBlank { asset.id })
        }
        // 少一张图出来的片子是另一个片子，不能当作"少一点"提交上去。
        if (failed.isNotEmpty()) {
            return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_upload_failed, failed.joinToString("、")))
            )
        }
        // 传上去的名字记进项目：下次提交不必重传同一批图。写盘失败不影响这次提交。
        projectStore?.let { store ->
            runCatching { store.rememberServerNames(project.id, serverId, assetMap) }
        }

        // 1.8 音频：如果当前工作流支持音频，检查装不下并上传。
        // 如果工作流本身没有音频口（audioLimit <= 0），则本链直接不处理音频，避免残留音频阻塞提交。
        val audioLimit = spec.audioSlots.size
        val audioMap = mutableMapOf<String, String>()
        if (audioLimit > 0) {
            val usedAudioIds = buildSet {
                addAll(project.publicAudioIds)
                project.segments.forEach { addAll(it.ownAudioIds) }
            }
            val knownAudios = project.audios.map { it.id }.toSet()
            val orphanAudios = usedAudioIds - knownAudios
            if (orphanAudios.isNotEmpty()) {
                return@withContext Result.failure(
                    Exception(context.getString(R.string.h3_burst_err_orphan_audios, orphanAudios.size))
                )
            }
            val audioNameOf = project.audios.associateBy({ it.id }, { it.fileName.ifBlank { it.id } })
            val audioOverflow = project.segments.mapIndexedNotNull { idx, seg ->
                val plan = BurstChainPlan.audioPlan(
                    segment = seg,
                    publicNames = project.publicAudioIds,
                    ownNames = seg.ownAudioIds,
                    limit = audioLimit
                )
                if (plan.fits) null
                else context.getString(
                    R.string.h3_burst_err_audios_overflow_segment,
                    idx + 1,
                    plan.dropped.joinToString("、") { audioNameOf[it] ?: it },
                    audioLimit
                )
            }
            if (audioOverflow.isNotEmpty()) {
                return@withContext Result.failure(
                    Exception(context.getString(R.string.h3_burst_err_audios_overflow, audioOverflow.joinToString("\n")))
                )
            }

            val failedAudios = mutableListOf<String>()
            project.audios.filter { it.id in usedAudioIds }.forEach { audio ->
                val serverName = uploadAudioIfNeeded(context, client, audio, serverId)
                if (serverName != null) audioMap[audio.id] = serverName
                else failedAudios.add(audio.fileName.ifBlank { audio.id })
            }
            if (failedAudios.isNotEmpty()) {
                return@withContext Result.failure(
                    Exception(context.getString(R.string.h3_burst_err_audio_upload_failed, failedAudios.joinToString("、")))
                )
            }
            projectStore?.let { store ->
                runCatching { store.rememberAudioServerNames(project.id, serverId, audioMap) }
            }
        }

        // 2. 逐段渲染整图
        //
        // 采样预览和 H3 工作区用同一套判定：设置里关了就不带节点，开着就去问节点自己能不能用。
        // 以前这里只问注册表，而且不看设置——弱网下 `/object_info` 还没下完、注册表是空的，
        // 这里就判成「服务器没有这个节点」，整条链跑下来一张预览都没有。
        val previewWanted = AppSettings.isH3PreviewEnabled(context) && AppSettings.isLivePreviewEnabled(context)
        val registry = ConnectionManager.nodeTypeRegistry
        val previewSchema = if (!previewWanted) null else H3SamplingPreview.probeSchema(client)
        val previewAvailable = previewWanted && H3SamplingPreview.available(
            schemaJson = previewSchema,
            registryHasNode = registry.getNodeDefinition(H3SamplingPreview.NODE_TYPE) != null,
            registryPopulated = registry.isPopulated()
        )
        // 帧数与帧率跟页面上那两个设置格走；连拍项目里没填就用默认档。
        val previewExtras = spec.extras.filter { it.nodeClass == H3SamplingPreview.NODE_TYPE }
        fun previewInt(input: String, fallback: Int): Int = previewExtras
            .firstOrNull { it.input == input }
            ?.let { project.extras[it.key] ?: it.value.toString() }
            ?.toDoubleOrNull()?.toInt() ?: fallback
        val previewTinyVae = H3SamplingPreview.pickTinyVae(previewSchema)
        val previewFrames = previewInt("preview_frames", H3SamplingPreview.ANIMATED_FRAMES)
        val previewFps = previewInt("preview_fps", H3SamplingPreview.PREVIEW_FPS)
        // 有没有真的挂上，以第一段画完的结果为准。
        var previewAttached = false
        val builtSegments = mutableListOf<H3RelayClient.Segment>()
        // 公共素材只按它在名单里的顺序排一次，每段复用同一份名字表。
        val publicNames = project.publicAssetIds.mapNotNull { assetMap[it] }
        // 公共音频同理：顺序就是音频位顺序，第一路是 ref_audio_1。
        val publicAudioNames = project.publicAudioIds.mapNotNull { audioMap[it] }
        project.segments.forEachIndexed { idx, seg ->
            val ownNames = seg.ownAssetIds.mapNotNull { assetMap[it] }
            // 这一段挂哪几条音频；没给的位置由 H3Plan 自己断开，不会把工作流自带的那条捎进去。
            val audioNames = BurstChainPlan.audioPlan(
                segment = seg,
                publicNames = publicAudioNames,
                ownNames = seg.ownAudioIds.mapNotNull { audioMap[it] },
                limit = audioLimit
            ).names
            val manualTailName = seg.manualVideoUri?.let { assetMap[it] }
            val distinct = BurstChainPlan.referencePlan(
                segment = seg,
                index = idx,
                publicNames = publicNames,
                ownNames = ownNames,
                limit = limit,
                manualTailName = manualTailName
            ).names
            // 一段一张图都没有，就是纯文字：模板自己认文生就按文生走，只认参考图的模板
            // 把参考节点断空，同样能跑（电脑端一直这么用）。
            val mode = if (distinct.isEmpty() && H3Plan.Mode.T2V in spec.modes) H3Plan.Mode.T2V
            else H3Plan.Mode.R2V
            val mergedLoras = BurstChainPlan.mergedLoras(project, seg)
            val loraNames = mergedLoras.map { it.name }.filter { it.isNotBlank() }
            val triggers = loraNames.map { LoraTriggerStore.of(context, it) }
            val triggered = LoraTriggerAssembly.prepend(
                seg.prompt,
                LoraTriggerAssembly.wordsFor(seg.prompt, triggers)
            )
            // 尾帧声明在提交时装配，不写回分段正文：素材增删会改尾帧图号，正文里写死就得追着改。
            // 这里走主屏同一个入口，落点由稿件形态决定：有人物定义区就插在它末尾、总述之前，
            // 普通正文才顶到最前面；正文里已有尾帧说明时它自己会跳过，不会插第二句。
            val tailPicture = BurstChainPlan.tailPicture(distinct)
            val assembledPrompt = if (
                tailPicture != null &&
                BurstChainPlan.declarationState(seg, idx, distinct) == DeclarationState.WRITES
            ) {
                H3Continuation.apply(
                    triggered,
                    tailPicture,
                    enabled = true,
                    interfaceChinese = java.util.Locale.getDefault().language.startsWith("zh")
                ).prompt
            } else {
                triggered
            }
            val request = H3Plan.Request(
                mode = mode,
                allowNoReferences = true,
                prompt = assembledPrompt,
                ratio = project.defaultParams.aspect,
                megapixels = project.defaultParams.resolution.removeSuffix(" MP").trim().toDoubleOrNull(),
                seconds = seg.durationSeconds.toDouble(),
                steps = project.defaultParams.steps,
                references = distinct,
                refAudios = audioNames,
                extraLoras = mergedLoras,
                extras = BurstChainPlan.typedExtras(spec, project.extras)
            )
            val built = H3Plan.build(workflow.jsonContent, spec, request, aspectOptions)
            if (!built.ok) {
                val why = built.errors.joinToString("；") { it.format(context) }
                return@withContext Result.failure(Exception(context.getString(R.string.h3_burst_err_graph_incomplete, idx + 1, why)))
            }

            // 没有 tiny_vae 时节点只会每步出一张静图，动图与视频那两档就永远出不来，
            // 所以解码器、帧数、帧率一起交给它，跟 H3 工作区提交时一模一样。
            val previewed = H3SamplingPreview.apply(
                promptJson = built.json,
                enabled = previewWanted,
                nodeAvailable = previewAvailable,
                tinyVae = previewTinyVae,
                frames = previewFrames,
                fps = previewFps
            )
            if (previewed.attached) previewAttached = true
            val segmentGraph = previewed.json

            val params = JSONObject().apply {
                put("seconds", seg.durationSeconds)
                put("steps", project.defaultParams.steps)
                put("ratio", project.defaultParams.aspect)
                put("resolution", project.defaultParams.resolution)
                put("transition", seg.continuationMode.wire)
            }
            builtSegments.add(
                H3RelayClient.Segment(
                    prompt = seg.prompt,
                    params = params,
                    references = distinct,
                    graph = JSONObject(segmentGraph)
                )
            )
        }
        val segments = builtSegments

        H3SamplingPreviewState.begin(previewAttached)

        // 提交前先把这条连接捅活。事件是按号发到某一条 WebSocket 上的：号还在、连接断着，
        // 服务器找不到这个号，照样一帧不发。
        ConnectionManager.openWebSocket()

        val body = H3RelayClient.chainBody(
            chainId = chainId,
            templateId = templateId,
            project = project.name.ifBlank { context.getString(R.string.h3_burst_untitled_chain) },
            segments = segments,
            // 单段最长等待只有认识这个字段的插件才发；老插件不认识，发过去只是白搭。
            segmentTimeoutSec = if (H3RelayClient.supportsSegmentTimeout(client)) {
                AppSettings.getBurstSegmentTimeoutSeconds(context)
            } else null,
            // 排队兜底同理：只发给分开计时的插件。0 表示不限制，老插件收到会当成非法值，
            // 所以不认识的插件一律不发。
            queueTimeoutSec = if (H3RelayClient.supportsSplitTimers(client)) {
                AppSettings.getBurstQueueTimeoutSeconds(context)
            } else null,
            // 这一段交给队列时用手机自己的 WebSocket 号登记。ComfyUI 只把执行通知、进度
            // 与预览帧发给这个号的连接，插件用自己那个不存在的号提交，就等于没人看得到：
            // 卡片上只剩一个百分比。老插件不认识这个字段，收到也只是忽略。
            notifyClientId = ConnectionManager.clientId.ifBlank { null },
            seriesId = seriesId,
            seriesName = seriesName,
            chapterId = chapterId,
            chapterName = chapterName
        )

        val pending = BurstTaskSnapshot(
            id = chainId,
            name = project.name.ifBlank { context.getString(R.string.h3_burst_untitled_chain) },
            status = "submitting",
            progress = 0,
            totalSegments = project.segments.size,
            currentSegment = 1,
            segments = project.segments,
            projectId = project.id,
            serverId = serverId.orEmpty(),
            // The body is the request. Keeping it is what lets a retry be the *same*
            // request instead of a new rendering of the same intent.
            rawChainPayload = body.toString(),
            snapshot = project,
            segmentStartNumber = if (project.chapterId.isNotBlank()) {
                (projectStore ?: BurstProjectStore(context)).startNumberFor(project)
            } else 1,
            seriesId = seriesId,
            chapterId = chapterId,
            seriesName = seriesName,
            chapterName = chapterName
        )
        deliver(context, client, taskStore, pending, body)
    }

    /**
     * 首段选了「接上一段」时，把上一段成片的最后一帧取出来存成素材，改成本段的手动尾帧。
     *
     * 连拍插件只会在同一条链里替换尾帧占位符，跨项目接不上；这里在提交前把真实尾帧图
     * 放进素材表，后面走的就是现成的手动尾帧通道，插件不用改。
     */
    private suspend fun prepareCrossProjectTail(
        context: Context,
        client: ComfyUIClient,
        project: BurstProject,
        taskStore: BurstTaskStore
    ): Result<BurstProject> = withContext(Dispatchers.IO) {
        val first = project.segments.firstOrNull() ?: return@withContext Result.success(project)
        if (project.chapterId.isBlank() || first.continuationMode != ContinuationMode.AUTO_TAIL) {
            return@withContext Result.success(project)
        }
        val store = BurstProjectStore(context)
        val prev = store.previousSegmentOf(project)
            ?: return@withContext Result.success(project)
        val (prevProject, prevSegment) = prev
        val prevName = prevProject.name.ifBlank { context.getString(R.string.h3_burst_untitled_chain) }

        val prevTask = taskStore.listSnapshots()
            .filter { it.projectId == prevProject.id && it.status in setOf("completed", "done") }
            .maxByOrNull { it.submittedAt }
            ?: return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_prev_not_ready, prevName))
            )

        val answer = H3RelayClient.results(client, prevTask.id)
        val files = (answer as? H3RelayClient.Answer.Ok)?.value?.files
            ?.filter { it.kind == "video" }
            ?.sortedBy { it.index }
            ?: emptyList()
        val target = files.lastOrNull()
            ?: return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_prev_video_missing, prevName))
            )
        val fileName = target.path.substringAfterLast('/')
        val subfolder = target.path.substringBeforeLast('/', "")
        val bytes = suspendCancellableCoroutine<ByteArray?> { cont ->
            client.fetchVideo(fileName, subfolder, "output") { videoBytes, _ ->
                if (cont.isActive) cont.resume(videoBytes, null)
            }
        } ?: return@withContext Result.failure(
            Exception(context.getString(R.string.h3_burst_err_prev_video_missing, prevName))
        )
        val frame = VideoFrames.lastFrame(bytes)
            ?: return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_prev_tail_failed, prevName))
            )
        val png = java.io.ByteArrayOutputStream().use { out ->
            frame.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        if (png.isEmpty()) {
            return@withContext Result.failure(
                Exception(context.getString(R.string.h3_burst_err_prev_tail_failed, prevName))
            )
        }
        val asset = saveTailPng(context, png, prevSegment.id)
        val updatedSegments = project.segments.mapIndexed { idx, seg ->
            if (idx == 0) {
                seg.copy(continuationMode = ContinuationMode.MANUAL_VIDEO, manualVideoUri = asset.id)
            } else seg
        }
        Result.success(project.copy(assets = project.assets + asset, segments = updatedSegments))
    }

    /**
     * Sends one body and writes down what came back.
     *
     * The first attempt and a resend of a stored body both come through here, so an answer
     * that never arrived is handled the same way whichever path produced the request.
     */
    private suspend fun deliver(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        pending: BurstTaskSnapshot,
        body: JSONObject
    ): Result<BurstTaskSnapshot> {
        val chainId = pending.id
        // 发出去之前先落盘：断网、进程被杀、回答丢了，都还要能从任务列表里看见这条链、
        // 拿同一份正文重试。以前只有成功之后才写，于是「不知道有没有交上去」这种
        // 情况没有任何记录，重试就是第二条链。
        taskStore.saveSnapshot(pending)
        when (val answer = H3RelayClient.submitChain(client, body)) {
            is H3RelayClient.Answer.Ok -> {
                val accepted = answer.value
                // duplicate=true 说的是「这条链早就在了，这一次没有新排任何东西」。
                // queuePosition 是这一次排到第几位，对一条早已结束的链没有意义——
                // 照它推算，服务端早就跑完的链会在列表里显示成正在排队。
                if (accepted.duplicate) {
                    readChain(client, chainId, accepted.chainId)?.let { existing ->
                        return adopt(context, client, taskStore, pending, existing)
                    }
                }
                val initialStatus = if (accepted.queuePosition > 0) "queued" else "running"
                val snapshot = pending.copy(
                    id = accepted.chainId.ifBlank { chainId },
                    name = accepted.project.ifBlank { pending.name },
                    status = initialStatus
                )
                taskStore.saveSnapshot(snapshot)
                H3RelayChain.begin(context, snapshot.id, snapshot.name, snapshot.totalSegments)
                return Result.success(snapshot)
            }
            is H3RelayClient.Answer.Rejected -> {
                when (answer.refused.failure) {
                    // 服务器已经有这条链了：上一次其实交上去了，只是回答没回来。认下来。
                    H3RelayClient.Failure.DUPLICATE_CHAIN -> {
                        readChain(client, chainId)?.let { existing ->
                            return adopt(context, client, taskStore, pending, existing)
                        }
                    }
                    // 编号被另一份计划占着。服务器上那条链不会被这次提交改变，所以把
                    // 它的真实状态留下来；界面要显示成冲突，而不是「失败」——失败会让人
                    // 以为什么都没生成。
                    H3RelayClient.Failure.DUPLICATE_MISMATCH -> {
                        val note = context.getString(R.string.h3_burst_note_conflict)
                        val existing = readChain(client, chainId)
                        if (existing != null) {
                            adopt(context, client, taskStore, pending, existing)
                            taskStore.updateSnapshot(existing.chainId) { it.copy(errorMessage = note) }
                        } else {
                            taskStore.saveSnapshot(pending.copy(status = "unknown", errorMessage = note))
                        }
                        return Result.failure(Exception(note))
                    }
                    else -> Unit
                }
                taskStore.saveSnapshot(pending.copy(status = "failed"))
                val msg = answer.refused.message ?: answer.refused.failure.wire
                return Result.failure(Exception(context.getString(R.string.h3_burst_err_refused, msg)))
            }
            is H3RelayClient.Answer.Unreachable -> {
                // 回答没回来不等于没交上去。先问服务器这条链在不在：在就是交上了，拿它的
                // 真实状态认下来；连服务器都问不到，才轮到人去决定要不要重试。
                readChain(client, chainId)?.let { existing ->
                    return adopt(context, client, taskStore, pending, existing)
                }
                return Result.failure(Exception(context.getString(R.string.h3_burst_err_unreachable, answer.message.orEmpty())))
            }
            H3RelayClient.Answer.Gone -> {
                return Result.failure(Exception(context.getString(R.string.h3_burst_err_gone)))
            }
        }
    }

    /**
     * The server's own record of [ids], first one that answers.
     *
     * Null means the server said no to every candidate — not that the chain was never
     * submitted: an unreachable server answers nothing at all.
     */
    private suspend fun readChain(client: ComfyUIClient, vararg ids: String): H3RelayClient.Summary? {
        ids.filter { it.isNotBlank() }.forEach { id ->
            when (val known = H3RelayClient.chain(client, id)) {
                is H3RelayClient.Answer.Ok -> return known.value
                else -> Unit
            }
        }
        return null
    }

    /** Takes the server's reading as this task's state, and says so in the lists. */
    private suspend fun adopt(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        pending: BurstTaskSnapshot,
        summary: H3RelayClient.Summary
    ): Result<BurstTaskSnapshot> {
        val base = if (summary.chainId.isBlank() || summary.chainId == pending.id) pending
        else pending.copy(id = summary.chainId)
        taskStore.saveSnapshot(base)
        H3RelayChain.begin(context, base.id, base.name,
            summary.of.takeIf { it > 0 } ?: base.totalSegments)
        val adopted = applyChainSummary(context, client, taskStore, summary) ?: base.copy(status = summary.state)
        return Result.success(adopted)
    }

    suspend fun controlTask(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String,
        action: String,
        /**
         * 停止时是否连本段一起掐掉。默认仍旧硬停（队列抽屉那种一键停止），连拍页会先问一句
         * 再决定：本段已经跑了几分钟，留着它就是一段成片。
         */
        cancelCurrent: Boolean = action == "stop"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        refuseOtherServer(context, taskStore, taskId)?.let { return@withContext it }
        when (val answer = H3RelayClient.control(client, taskId, action, cancelCurrent = cancelCurrent)) {
            is H3RelayClient.Answer.Ok -> {
                val summary = answer.value
                taskStore.updateSnapshot(taskId) { current ->
                    current.copy(
                        status = statusOf(summary),
                        progress = if (summary.of > 0) ((summary.done * 100) / summary.of).coerceIn(0, 100) else current.progress,
                        currentSegment = summary.current,
                        errorMessage = summary.error
                    )
                }
                Result.success(Unit)
            }
            is H3RelayClient.Answer.Rejected -> {
                Result.failure(Exception(context.getString(R.string.h3_burst_err_control_refused, answer.refused.message ?: answer.refused.failure.wire)))
            }
            is H3RelayClient.Answer.Unreachable -> {
                Result.failure(Exception(context.getString(R.string.h3_burst_err_unreachable, answer.message.orEmpty())))
            }
            H3RelayClient.Answer.Gone -> {
                Result.failure(Exception(context.getString(R.string.h3_burst_err_control_gone)))
            }
        }
    }

    /**
     * Writes one reading of a chain into the task snapshot the lists read.
     *
     * Shared with the process-wide watcher so the drawer, the task page and the queue row all
     * show the same numbers: whoever got a summary first writes it, and the others read it.
     */
    suspend fun applyChainSummary(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        summary: H3RelayClient.Summary,
        recordResults: Boolean = true
    ): BurstTaskSnapshot? = withContext(Dispatchers.IO) {
        // 读数与写回在同一个锁里完成：轮询、抽屉、前台服务三处同时在读同一条链，各写各的
        // 会互相盖掉，进度条就会来回跳。
        val updated = taskStore.updateSnapshot(summary.chainId) { current ->
            val calcProgress = if (summary.of > 0) {
                ((summary.done * 100) / summary.of).coerceIn(0, 100)
            } else 0
            // 「需人工确认」不是失败，也不该显示成还在跑：服务端说不清那一段的结局，
            // 手机就把这条记录标成待核对，重试按钮对它开放。
            //
            // 请求过停止/暂停、但服务端还没落地的那几秒，不能照抄 state：那时 state 仍是
            // running，界面就毫无变化，按下去像没按。停止有三种在途状态（停了但要等本段、
            // 掐断但队列没确认、正在掐），都算「正在停止」。
            current.copy(
                status = statusOf(summary),
                progress = if (summary.state == "done") 100 else calcProgress,
                currentSegment = summary.current,
                totalSegments = if (summary.of > 0) summary.of else current.totalSegments,
                currentPromptId = summary.promptId ?: current.currentPromptId,
                errorMessage = summary.error
                    ?: if (summary.needsReview) context.getString(R.string.h3_burst_note_needs_review) else null,
                // 这一次读数就是「刚才还对得上号」的证据：列表按它判断快照旧不旧。
                lastSyncAt = System.currentTimeMillis(),
                // 读到了，就说明这条链又在了（插件重装、记录被重新提交都算）：把
                // 「服务器上没有这条链」这句话撤掉，界面不能一直挂着一个过期的结论。
                serverMissing = false,
                spot = summary.spot,
                queuedSec = summary.queuedSec,
                runningSec = summary.runningSec,
                // 有几段接的尾帧已经被换掉了：界面上要说，否则一条「全部完成」的链
                // 看起来像从头到尾都还在同一条线上。
                staleSegments = summary.stale,
                errorCode = summary.errorCode
            )
        } ?: return@withContext null

        if (recordResults && (summary.state == "done" || summary.done > 0)) {
            runCatching { recordSequence(context, client, summary.chainId, updated.name) }
        }
        updated
    }

    /**
     * 重跑本段。
     *
     * [mode] is left to the plugin when it is null: it is the one that knows whether segments
     * behind the target already have results, and re-running them is GPU time to agree to.
     */
    suspend fun retrySegment(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String,
        index: Int,
        mode: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        refuseOtherServer(context, taskStore, taskId)?.let { return@withContext it }
        when (val answer = H3RelayClient.retrySegment(client, taskId, index, mode)) {
            is H3RelayClient.Answer.Ok -> {
                applyChainSummary(context, client, taskStore, answer.value)
                Result.success(Unit)
            }
            is H3RelayClient.Answer.Rejected -> Result.failure(
                Exception(retryRefusal(context, answer.refused))
            )
            is H3RelayClient.Answer.Unreachable -> Result.failure(Exception(answer.message))
            // 服务器上没有这条链：这不是「这次操作失败了」，而是服务端那份记录已经不在。
            // 一句话说明白，并把这件事记在快照上，卡片才不会一条条点过去都是同一句空话。
            H3RelayClient.Answer.Gone -> {
                markServerMissing(taskStore, taskId)
                Result.failure(Exception(context.getString(R.string.h3_burst_err_chain_gone)))
            }
        }
    }

    /**
     * 记下「服务器上已经没有这条链」。
     *
     * 只写这一个字段：状态、进度、结果都是本地的事实，服务端有没有是另一件事。清掉它的地方
     * 只有一处——真的又从服务器读到了这条链。
     */
    suspend fun markServerMissing(taskStore: BurstTaskStore, taskId: String): BurstTaskSnapshot? =
        withContext(Dispatchers.IO) {
            taskStore.updateSnapshot(taskId) { if (it.serverMissing) it else it.copy(serverMissing = true) }
        }

    /**
     * 重跑被拒时该说的话。
     *
     * 这几种拒绝都是界面能听懂的事（还在跑、已归档、等人工确认、段号不对、要先选范围），
     * 以前直接把插件那句英文弹出来，等于让人读错误码。
     */
    private fun retryRefusal(context: Context, refused: H3RelayClient.Refused): String =
        when (refused.failure) {
            H3RelayClient.Failure.NOT_IDLE -> context.getString(R.string.h3_burst_retry_err_busy)
            H3RelayClient.Failure.ARCHIVED -> context.getString(R.string.h3_burst_retry_err_archived)
            H3RelayClient.Failure.PROTECTED -> context.getString(R.string.h3_burst_retry_err_protected)
            H3RelayClient.Failure.BAD_SEGMENT -> context.getString(R.string.h3_burst_retry_err_bad_segment)
            H3RelayClient.Failure.MODE_REQUIRED -> context.getString(R.string.h3_burst_retry_err_mode)
            else -> refused.message ?: refused.failure.wire
        }

    suspend fun setArchived(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String,
        archived: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        refuseOtherServer(context, taskStore, taskId)?.let { return@withContext it }
        when (val answer = H3RelayClient.archive(client, taskId, archived)) {
            is H3RelayClient.Answer.Ok -> {
                // 归档状态存在服务端，但列表读的是本地快照：不写回本地，按了归档界面没变化。
                taskStore.updateSnapshot(taskId) { it.copy(archived = archived) }
                Result.success(Unit)
            }
            is H3RelayClient.Answer.Rejected -> Result.failure(
                Exception(answer.refused.message ?: answer.refused.failure.wire)
            )
            is H3RelayClient.Answer.Unreachable -> Result.failure(Exception(answer.message))
            H3RelayClient.Answer.Gone -> {
                markServerMissing(taskStore, taskId)
                Result.failure(Exception(context.getString(R.string.h3_burst_err_chain_gone)))
            }
        }
    }

    /**
     * Deletes a chain on the server, and the phone's own copy of it with it.
     *
     * The two must move together: a record left behind on the phone points at a chain that no
     * longer exists, and the gallery keeps a folder for videos the user just deleted.
     */
    suspend fun deleteTask(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String,
        withOutputs: Boolean
    ): Result<H3RelayClient.Removed> = withContext(Dispatchers.IO) {
        // 别的服务器上的链不能在这里删：本地记录删了，那边还留着一条谁也看不见的。
        refuseOtherServer(context, taskStore, taskId)?.let {
            return@withContext Result.failure(it.exceptionOrNull()!!)
        }
        when (val answer = H3RelayClient.deleteChain(client, taskId, withOutputs)) {
            is H3RelayClient.Answer.Ok -> {
                SequenceStore.forgetChain(context, taskId)
                taskStore.deleteSnapshot(taskId)
                // The record is gone; whether its videos went with it is a separate answer,
                // and the caller has to say which files stayed behind and why.
                Result.success(answer.value)
            }
            // Already gone on the server: the phone's copy is just as stale, so drop it too.
            H3RelayClient.Answer.Gone -> {
                SequenceStore.forgetChain(context, taskId)
                taskStore.deleteSnapshot(taskId)
                Result.success(H3RelayClient.Removed(0))
            }
            is H3RelayClient.Answer.Rejected -> Result.failure(
                Exception(answer.refused.message ?: answer.refused.failure.wire)
            )
            is H3RelayClient.Answer.Unreachable -> Result.failure(Exception(answer.message))
        }
    }

    /**
     * 这条链在别的服务器上时，返回一句说明；属于当前服务器、或谁都说不太清时返回 null。
     *
     * 不说住的话，换服务器之后按「停止」得到的是「服务器上找不到这条链」，看起来像任务丢了。
     */
    private fun refuseOtherServer(
        context: Context,
        taskStore: BurstTaskStore,
        taskId: String
    ): Result<Unit>? {
        val snapshot = taskStore.getSnapshot(taskId) ?: return null
        val serverId = ConnectionManager.currentServerId
        if (BurstTaskOwnership.belongsToServer(snapshot, serverId)) return null
        return Result.failure(Exception(context.getString(R.string.h3_burst_err_other_server)))
    }

    /**
     * The status the task lists show for one reading of a chain.
     *
     * The in-flight cases come first on purpose. A stop asked for while the GPU is busy keeps
     * `state` at "running" until the server settles it, so copying `state` straight through made
     * the button look like it did nothing for those few seconds.
     */
    private fun statusOf(summary: H3RelayClient.Summary): String = when {
        summary.needsReview -> "unknown"
        summary.storageFailed -> "failed"
        summary.cancelRequested || summary.stopRequested || summary.cancelState != null -> "stopping"
        summary.pauseRequested -> "pausing"
        else -> summary.state
    }

    /**
     * Writes this chain's takes into the gallery's 连拍 index.
     *
     * Only the prompt id ties a video back to its chain, and only the plugin knows it, so this is
     * the one place the tag can come from. Returns how many takes were written.
     */
    private suspend fun recordSequence(
        context: Context,
        client: ComfyUIClient,
        chainId: String,
        name: String
    ): Int {
        val answer = H3RelayClient.results(client, chainId) as? H3RelayClient.Answer.Ok ?: return 0
        // 提交那一刻的剧集与章节随快照存着，图库靠它把这条链放进对应剧集/章节。
        val snapshot = BurstTaskStore(context).getSnapshot(chainId)
        var written = 0
        answer.value.files.filter { it.kind == "video" }.forEach { file ->
            file.promptId?.let { pid ->
                SequenceStore.record(
                    context, pid, chainId, name, file.index,
                    seriesId = snapshot?.seriesId.orEmpty(),
                    chapterId = snapshot?.chapterId.orEmpty(),
                    seriesName = snapshot?.seriesName.orEmpty(),
                    chapterName = snapshot?.chapterName.orEmpty()
                )
                written += 1
            }
        }
        return written
    }

    /**
     * Backfills the gallery's 连拍 index for chains that finished while nobody was watching.
     *
     * The tag used to be written only from the burst workspace: leave it, and a chain that then
     * completed never entered the index, so 图库 -> 连拍 stayed empty with the videos sitting in
     * the 视频 tab. This walks the tasks this phone submitted and asks the plugin for the takes of
     * every chain that has none yet. Cheap by design: a task is skipped as soon as one of its
     * takes is on record, so the walk does real work once.
     */
    suspend fun reconcileSequences(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        limit: Int = 12
    ): Int = withContext(Dispatchers.IO) {
        var written = 0
        var asked = 0
        taskStore.listSnapshots()
            // A chain that never produced anything has nothing to index; asking about it on
            // every visit would be a round trip that can never pay off.
            .filter { it.progress > 0 || it.status == "done" || it.status == "completed" }
            .sortedByDescending { it.submittedAt }
            .forEach { task ->
                if (asked >= limit) return@forEach
                if (SequenceStore.hasChain(context, task.id)) return@forEach
                asked += 1
                written += runCatching {
                    recordSequence(context, client, task.id, task.name)
                }.getOrDefault(0)
            }
        written
    }

    /**
     * 打开任务页时问一遍：这些已经结束的记录，服务器上还认得吗。
     *
     * 插件那边点一次「清理」，服务端的记录就一条不剩，而手机上这二十条还在、看起来完好无损，
     * 于是重跑、归档、明细、查看结果点哪个都是一句 `unknown_chain`。以前只能靠用户一条条试
     * 出来；现在页面一打开就先把结论写在卡片上。
     *
     * 只问还没标记过的记录，最多 [limit] 条。读不回来（断网、还是那台服务器）直接停下，
     * 不把一次弱网变成二十次超时——「读不到」不等于「没有了」。
     */
    suspend fun probeMissingChains(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        limit: Int = 12
    ): Int = withContext(Dispatchers.IO) {
        var marked = 0
        val targets = taskStore.listSnapshots()
            .filter { !it.serverMissing && it.status !in BurstTaskSnapshot.LIVE_STATUSES }
            .sortedByDescending { it.submittedAt }
            .take(limit)
        for (task in targets) {
            when (H3RelayClient.chain(client, task.id)) {
                is H3RelayClient.Answer.Ok -> Unit
                is H3RelayClient.Answer.Gone -> {
                    markServerMissing(taskStore, task.id)
                    marked += 1
                }
                else -> break
            }
        }
        marked
    }

    suspend fun syncTaskStatus(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String
    ): Result<BurstTaskSnapshot?> = withContext(Dispatchers.IO) {
        refuseOtherServer(context, taskStore, taskId)?.let {
            return@withContext Result.failure(it.exceptionOrNull()!!)
        }
        val current = taskStore.getSnapshot(taskId) ?: return@withContext Result.success(null)
        when (val answer = H3RelayClient.chain(client, taskId)) {
            is H3RelayClient.Answer.Ok -> {
                H3RelayChain.report(answer.value)
                Result.success(applyChainSummary(context, client, taskStore, answer.value))
            }
            // 读不回来就说出来。以前这里一声不响地把旧快照原样交回去，界面上就是
            // 一个永远停在 0% 的进度条——看不到是网络、是插件、还是记录本身出了问题。
            is H3RelayClient.Answer.Rejected -> Result.failure(
                Exception(answer.refused.message?.takeIf { it.isNotBlank() } ?: answer.refused.failure.wire)
            )
            is H3RelayClient.Answer.Unreachable -> Result.failure(
                Exception(answer.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.h3_burst_sync_unreachable))
            )
            // 服务器上找不到这条链：提交可能根本没落地。留着「提交中」会永远转下去，
            // 所以标成待核对，让用户可以重试。
            //
            // 「暂停中」「停止中」也一样：服务端既然没有这条链，那个请求就不会再落地，
            // 留着它会让后台监视一直认为还有活要跟，状态栏里的那条通知永远撤不掉。
            is H3RelayClient.Answer.Gone -> {
                if (current.status in BurstTaskSnapshot.LIVE_STATUSES) {
                    val updated = taskStore.updateSnapshot(taskId) {
                        it.copy(
                            status = "unknown",
                            errorMessage = context.getString(R.string.h3_burst_note_missing_chain),
                            serverMissing = true
                        )
                    }
                    Result.success(updated ?: current)
                } else {
                    // 已经结束的记录同样可能被清掉：插件点一次「清理」，服务端一条不剩，
                    // 本地这二十条还在。以前这里什么都不写，卡片看起来完好无损，点哪个
                    // 按钮都只换来一句 unknown_chain。记下来，卡片自己就会说清楚。
                    Result.success(markServerMissing(taskStore, taskId) ?: current)
                }
            }
        }
    }
}
