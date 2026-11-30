package sh.hnet.comfychair.burst.ui

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sh.hnet.comfychair.ComfyUIClient
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstChainPlan
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.workflow.H3Plan
import sh.hnet.comfychair.workflow.H3RelayClient
import sh.hnet.comfychair.WorkflowManager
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

    suspend fun buildAndSubmitProject(
        context: Context,
        client: ComfyUIClient,
        project: BurstProject,
        taskStore: BurstTaskStore,
        templateId: String = ""
    ): Result<BurstTaskSnapshot> = withContext(Dispatchers.IO) {
        val chainId = UUID.randomUUID().toString()

        // 整图模式：项目选的工作流决定节点结构，每段自己画一份完整图再提交。
        // 模板模式只发数字，模型、LoRA、采样器都改不到；这里改什么都写进图里，插件原样执行。
        val workflow = WorkflowManager.getWorkflowById(templateId)
            ?: return@withContext Result.failure(Exception("找不到工作流：$templateId"))
        val spec = H3Plan.resolve(workflow.jsonContent)
            ?: return@withContext Result.failure(Exception("该工作流不是 H3 视频结构"))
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
        val assetMap = mutableMapOf<String, String>()
        project.assets.filter { it.id in usedIds }.forEach { asset ->
            val serverName = uploadAssetIfNeeded(context, client, asset)
            if (serverName != null) assetMap[asset.id] = serverName
        }

        // 2. 逐段渲染整图
        val builtSegments = mutableListOf<H3RelayClient.Segment>()
        // 公共素材只按它在名单里的顺序排一次，每段复用同一份名字表。
        val publicNames = project.publicAssetIds.mapNotNull { assetMap[it] }
        project.segments.forEachIndexed { idx, seg ->
            val ownNames = seg.ownAssetIds.mapNotNull { assetMap[it] }
            val manualTailName = seg.manualVideoUri?.let { assetMap[it] }
            val distinct = BurstChainPlan.referenceNames(
                segment = seg,
                index = idx,
                publicNames = publicNames,
                ownNames = ownNames,
                limit = H3Plan.refLimit(spec),
                manualTailName = manualTailName
            )

            val mode = if (distinct.isEmpty() && H3Plan.Mode.T2V in spec.modes) H3Plan.Mode.T2V
            else H3Plan.Mode.R2V
            val request = H3Plan.Request(
                mode = mode,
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
                return@withContext Result.failure(Exception("第 ${idx + 1} 段工作流不完整：$why"))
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
                    graph = JSONObject(built.json)
                )
            )
        }
        val segments = builtSegments

        val body = H3RelayClient.chainBody(
            chainId = chainId,
            templateId = templateId,
            project = project.name.ifBlank { "连拍项目" },
            segments = segments
        )

        when (val answer = H3RelayClient.submitChain(client, body)) {
            is H3RelayClient.Answer.Ok -> {
                val accepted = answer.value
                val snapshot = BurstTaskSnapshot(
                    id = accepted.chainId.ifBlank { chainId },
                    name = accepted.project.ifBlank { project.name },
                    status = "running",
                    progress = 0,
                    totalSegments = project.segments.size,
                    currentSegment = 1,
                    segments = project.segments,
                    projectId = project.id,
                    snapshot = project
                )
                taskStore.saveSnapshot(snapshot)
                Result.success(snapshot)
            }
            is H3RelayClient.Answer.Rejected -> {
                val msg = answer.refused.message ?: answer.refused.failure.wire
                Result.failure(Exception("服务器拒绝连拍任务: $msg"))
            }
            is H3RelayClient.Answer.Unreachable -> {
                Result.failure(Exception("无法连接服务器: ${answer.message}"))
            }
            H3RelayClient.Answer.Gone -> {
                Result.failure(Exception("任务已被服务器移除"))
            }
        }
    }

    suspend fun controlTask(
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
                Result.failure(Exception("操作被服务器拒绝: ${answer.refused.message ?: answer.refused.failure.wire}"))
            }
            is H3RelayClient.Answer.Unreachable -> {
                Result.failure(Exception("无法连接服务器: ${answer.message}"))
            }
            H3RelayClient.Answer.Gone -> {
                Result.failure(Exception("任务已在服务器上不存在"))
            }
        }
    }

    suspend fun syncTaskStatus(
        client: ComfyUIClient,
        taskStore: BurstTaskStore,
        taskId: String
    ): Result<BurstTaskSnapshot?> = withContext(Dispatchers.IO) {
        val current = taskStore.getSnapshot(taskId) ?: return@withContext Result.success(null)
        when (val answer = H3RelayClient.chain(client, taskId)) {
            is H3RelayClient.Answer.Ok -> {
                val summary = answer.value
                val calcProgress = if (summary.of > 0) {
                    ((summary.done * 100) / summary.of).coerceIn(0, 100)
                } else 0
                val updated = current.copy(
                    status = summary.state,
                    progress = if (summary.state == "done") 100 else calcProgress,
                    currentSegment = summary.current,
                    errorMessage = summary.error
                )
                taskStore.saveSnapshot(updated)
                Result.success(updated)
            }
            else -> Result.success(current)
        }
    }
}
