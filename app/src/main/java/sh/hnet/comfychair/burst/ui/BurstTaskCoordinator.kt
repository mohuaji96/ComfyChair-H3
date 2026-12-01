package sh.hnet.comfychair.burst.ui

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sh.hnet.comfychair.ComfyUIClient
import sh.hnet.comfychair.R
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstChainPlan
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.workflow.H3Plan
import sh.hnet.comfychair.workflow.H3RelayClient
import sh.hnet.comfychair.WorkflowManager
import sh.hnet.comfychair.storage.SequenceStore
import sh.hnet.comfychair.workflow.H3SamplingPreview
import sh.hnet.comfychair.ui.components.H3SamplingPreviewState
import sh.hnet.comfychair.queue.H3RelayChain
import java.io.File
import java.util.UUID

/**
 * 连拍任务提交通讯与状态协调器
 */
object BurstTaskCoordinator {

    suspend fun uploadAssetIfNeeded(context: Context, client: ComfyUIClient, asset: BurstAsset): String? =
        withContext(Dispatchers.IO) {
            if (!asset.serverFileName.isNullOrBlank()) return@withContext asset.serverFileName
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
     * @param chainId the id an earlier attempt used, when this is a retry. Reusing it is what
     *   keeps a retry from becoming a second chain: the server already knows the first one,
     *   and answers `duplicate_chain` instead of rendering the same segments again.
     */
    suspend fun buildAndSubmitProject(
        context: Context,
        client: ComfyUIClient,
        project: BurstProject,
        taskStore: BurstTaskStore,
        templateId: String = "",
        chainId: String? = null,
        projectStore: BurstProjectStore? = null
    ): Result<BurstTaskSnapshot> = withContext(Dispatchers.IO) {
        val chainId = chainId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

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
            val serverName = uploadAssetIfNeeded(context, client, asset)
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
            runCatching { store.rememberServerNames(project.id, assetMap) }
        }

        // 2. 逐段渲染整图
        val previewAvailable = ConnectionManager.nodeTypeRegistry.getNodeDefinition(H3SamplingPreview.NODE_TYPE) != null
        val builtSegments = mutableListOf<H3RelayClient.Segment>()
        // 公共素材只按它在名单里的顺序排一次，每段复用同一份名字表。
        val publicNames = project.publicAssetIds.mapNotNull { assetMap[it] }
        project.segments.forEachIndexed { idx, seg ->
            val ownNames = seg.ownAssetIds.mapNotNull { assetMap[it] }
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
            val request = H3Plan.Request(
                mode = mode,
                allowNoReferences = true,
                prompt = seg.prompt,
                ratio = project.defaultParams.aspect,
                megapixels = project.defaultParams.resolution.removeSuffix(" MP").trim().toDoubleOrNull(),
                seconds = seg.durationSeconds.toDouble(),
                steps = project.defaultParams.steps,
                references = distinct,
                extraLoras = BurstChainPlan.mergedLoras(project, seg),
                extras = BurstChainPlan.typedExtras(spec, project.extras)
            )
            val built = H3Plan.build(workflow.jsonContent, spec, request, aspectOptions)
            if (!built.ok) {
                val why = built.errors.joinToString("；") { it.format(context) }
                return@withContext Result.failure(Exception(context.getString(R.string.h3_burst_err_graph_incomplete, idx + 1, why)))
            }

            val segmentGraph = if (previewAvailable) {
                H3SamplingPreview.apply(
                    promptJson = built.json,
                    enabled = true,
                    nodeAvailable = true
                ).json
            } else {
                built.json
            }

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

        if (previewAvailable) {
            H3SamplingPreviewState.begin(true)
        }

        val body = H3RelayClient.chainBody(
            chainId = chainId,
            templateId = templateId,
            project = project.name.ifBlank { context.getString(R.string.h3_burst_untitled_chain) },
            segments = segments,
            // 单段最长等待只有认识这个字段的插件才发；老插件不认识，发过去只是白搭。
            segmentTimeoutSec = if (H3RelayClient.supportsSegmentTimeout(client)) {
                AppSettings.getBurstSegmentTimeoutSeconds(context)
            } else null
        )

        // 发出去之前先落盘：断网、进程被杀、回答丢了，都还要能从任务列表里看见这条链、
        // 拿同一个 chainId 重试。以前只有成功之后才写，于是「不知道有没有交上去」这种
        // 情况没有任何记录，重试就是第二条链。
        val pending = BurstTaskSnapshot(
            id = chainId,
            name = project.name.ifBlank { context.getString(R.string.h3_burst_untitled_chain) },
            status = "submitting",
            progress = 0,
            totalSegments = project.segments.size,
            currentSegment = 1,
            segments = project.segments,
            projectId = project.id,
            snapshot = project
        )
        taskStore.saveSnapshot(pending)

        when (val answer = H3RelayClient.submitChain(client, body)) {
            is H3RelayClient.Answer.Ok -> {
                val accepted = answer.value
                val initialStatus = if (accepted.queuePosition > 0) "queued" else "running"
                val snapshot = pending.copy(
                    id = accepted.chainId.ifBlank { chainId },
                    name = accepted.project.ifBlank { project.name },
                    status = initialStatus
                )
                taskStore.saveSnapshot(snapshot)
                H3RelayChain.begin(context, snapshot.id, snapshot.name, snapshot.totalSegments)
                Result.success(snapshot)
            }
            is H3RelayClient.Answer.Rejected -> {
                if (answer.refused.failure == H3RelayClient.Failure.DUPLICATE_CHAIN) {
                    // 服务器已经有这条链了：上一次其实交上去了，只是回答没回来。认下来。
                    val existing = when (val known = H3RelayClient.chain(client, chainId)) {
                        is H3RelayClient.Answer.Ok -> known.value
                        else -> null
                    }
                    if (existing != null) {
                        val adopted = pending.copy(
                            status = existing.state,
                            progress = if (existing.of > 0) ((existing.done * 100) / existing.of).coerceIn(0, 100) else 0,
                            currentSegment = existing.current,
                            errorMessage = existing.error
                        )
                        taskStore.saveSnapshot(adopted)
                        return@withContext Result.success(adopted)
                    }
                }
                taskStore.saveSnapshot(pending.copy(status = "failed"))
                val msg = answer.refused.message ?: answer.refused.failure.wire
                Result.failure(Exception(context.getString(R.string.h3_burst_err_refused, msg)))
            }
            is H3RelayClient.Answer.Unreachable -> {
                Result.failure(Exception(context.getString(R.string.h3_burst_err_unreachable, answer.message.orEmpty())))
            }
            H3RelayClient.Answer.Gone -> {
                Result.failure(Exception(context.getString(R.string.h3_burst_err_gone)))
            }
        }
    }

    suspend fun controlTask(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String,
        action: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        // Stop means stop now: on a plugin that can cut a running prompt, do not spend another
        // segment's minutes before the queue actually ends.
        val stopNow = action == "stop"
        when (val answer = H3RelayClient.control(client, taskId, action, cancelCurrent = stopNow)) {
            is H3RelayClient.Answer.Ok -> {
                val summary = answer.value
                taskStore.getSnapshot(taskId)?.let { current ->
                    val updated = current.copy(
                        status = summary.state,
                        progress = if (summary.of > 0) ((summary.done * 100) / summary.of).coerceIn(0, 100) else current.progress,
                        currentSegment = summary.current,
                        errorMessage = summary.error
                    )
                    taskStore.saveSnapshot(updated)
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
        val current = taskStore.getSnapshot(summary.chainId) ?: return@withContext null
                val calcProgress = if (summary.of > 0) {
                    ((summary.done * 100) / summary.of).coerceIn(0, 100)
                } else 0
                // 「需人工确认」不是失败，也不该显示成还在跑：服务端说不清那一段的结局，
                // 手机就把这条记录标成待核对，重试按钮对它开放。
                val status = when {
                    summary.needsReview -> "unknown"
                    summary.storageFailed -> "failed"
                    else -> summary.state
                }
                val updated = current.copy(
                    status = status,
                    progress = if (summary.state == "done") 100 else calcProgress,
                    currentSegment = summary.current,
                    totalSegments = if (summary.of > 0) summary.of else current.totalSegments,
                    currentPromptId = summary.promptId ?: current.currentPromptId,
                    errorMessage = summary.error
                        ?: if (summary.needsReview) context.getString(R.string.h3_burst_note_needs_review) else null
                )
                taskStore.saveSnapshot(updated)

                if (recordResults && (summary.state == "done" || summary.done > 0)) {
                    runCatching {
                        val res = H3RelayClient.results(client, summary.chainId)
                        if (res is H3RelayClient.Answer.Ok) {
                            res.value.files.filter { it.kind == "video" }.forEach { file ->
                                file.promptId?.let { pid ->
                                    SequenceStore.record(context, pid, current.name, file.index)
                                }
                            }
                        }
                    }
                }
                updated
    }

    suspend fun syncTaskStatus(
        context: Context,
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String
    ): Result<BurstTaskSnapshot?> = withContext(Dispatchers.IO) {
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
            is H3RelayClient.Answer.Gone -> {
                if (current.status == "submitting" || current.status == "running" || current.status == "queued") {
                    val updated = current.copy(
                        status = "unknown",
                        errorMessage = context.getString(R.string.h3_burst_note_missing_chain)
                    )
                    taskStore.saveSnapshot(updated)
                    Result.success(updated)
                } else {
                    Result.success(current)
                }
            }
        }
    }
}
