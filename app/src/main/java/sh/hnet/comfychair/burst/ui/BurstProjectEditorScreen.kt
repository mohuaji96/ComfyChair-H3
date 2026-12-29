package sh.hnet.comfychair.burst.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ViewTimeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstAudio
import sh.hnet.comfychair.burst.model.BurstChainPlan
import sh.hnet.comfychair.burst.model.BurstLoRA
import sh.hnet.comfychair.burst.model.BurstNumbering
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstProjectDefaults
import sh.hnet.comfychair.burst.model.BurstSegment
import sh.hnet.comfychair.burst.model.ContinuationMode
import sh.hnet.comfychair.burst.model.DeclarationState
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.ui.components.H3ChoiceField
import sh.hnet.comfychair.ui.components.LoraTriggerField
import sh.hnet.comfychair.ui.components.H3CommonParam
import sh.hnet.comfychair.ui.components.H3CommonParamsSheet
import sh.hnet.comfychair.ui.components.H3LabeledChoice
import sh.hnet.comfychair.ui.components.H3LabeledField
import sh.hnet.comfychair.ui.components.H3LabeledTextBox
import sh.hnet.comfychair.ui.components.H3PanelTile
import sh.hnet.comfychair.ui.components.H3PickedSource
import sh.hnet.comfychair.ui.components.H3AssetViewHintRow
import sh.hnet.comfychair.ui.components.H3SourcePickerSheet
import sh.hnet.comfychair.ui.components.LocalMediaViewer
import sh.hnet.comfychair.ui.components.LocalAppSnackbarHostState
import sh.hnet.comfychair.ui.components.h3LocalAssetItem
import sh.hnet.comfychair.ui.components.h3MarkViewHintSeen
import sh.hnet.comfychair.ui.components.h3ViewHintSeen
import sh.hnet.comfychair.ui.components.serverInputKey
import sh.hnet.comfychair.cache.MediaCache
import sh.hnet.comfychair.util.ServerInputs
import sh.hnet.comfychair.viewmodel.GalleryItem
import sh.hnet.comfychair.ui.components.PromptBox
import sh.hnet.comfychair.ui.components.PromptCount
import sh.hnet.comfychair.ui.components.H3SettingGroup
import sh.hnet.comfychair.ui.components.H3SwitchRow
import sh.hnet.comfychair.ui.components.H3TextBox
import sh.hnet.comfychair.workflow.H3Continuation
import sh.hnet.comfychair.workflow.H3OptionFallback
import sh.hnet.comfychair.workflow.H3Plan
import sh.hnet.comfychair.workflow.H3Resolution
import sh.hnet.comfychair.WorkflowManager
import sh.hnet.comfychair.util.H3Frame
import sh.hnet.comfychair.workflow.H3Seed
import sh.hnet.comfychair.ui.components.H3ChipLabel
import sh.hnet.comfychair.ui.components.H3NumberDialog
import sh.hnet.comfychair.ui.components.H3PanelChips
import sh.hnet.comfychair.ui.components.H3ParamChip
import sh.hnet.comfychair.ui.components.H3ParamHelpDialog
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import sh.hnet.comfychair.ui.components.H3SeedField
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/** 一格参考位最多 9 张；第二段起尾帧占掉最后一格。 */
private const val MAX_REFS = 9

/** 单条参考音频上限，与 H3 主屏的音频区同档。 */
private val MAX_AUDIO_BYTES = 64L * 1024 * 1024

/**
 * 这一趟选图要落到哪儿。
 *
 * 四种去向共用同一个选择面板：往公共素材里加、换掉公共素材里的某一张、往某一段加、
 * 换掉某一段的某一格。面板本身只负责交出一个来源，怎么落地由这里决定。
 */
private sealed interface PickTarget {
    data object PublicAdd : PickTarget
    data class PublicReplace(val assetId: String) : PickTarget
    data class SegmentAdd(val segmentId: String) : PickTarget
    data class SegmentReplace(val segmentId: String, val position: Int) : PickTarget
}

/** 二采 Turbo 关键参数解析。 */
private data class H3TurboKeys(
    val skip: String, val mp: String, val steps: String, val denoise: String,
    val rtx: String, val frameGen: String
) {
    val complete get() = listOf(skip, mp, steps, rtx).all { it.isNotEmpty() }
    /** Every cell the second-pass card already owns, so the acceleration board can skip them. */
    val allKeys: Set<String>
        get() = listOf(skip, mp, steps, denoise, rtx, frameGen).filter { it.isNotEmpty() }.toSet()
    companion object {
        fun from(spec: H3Plan.Spec): H3TurboKeys {
            fun key(label: Int) = spec.extras.filter { it.labelRes == label }.singleOrNull()?.key.orEmpty()
            return H3TurboKeys(
                key(R.string.h3_field_second_skip),
                key(R.string.h3_field_second_mp),
                key(R.string.h3_field_second_steps),
                key(R.string.h3_field_second_denoise),
                key(R.string.h3_field_rtx_video_scale),
                key(R.string.h3_field_frame_gen)
            )
        }
    }
}

/** 二采卡片里会弹数值框的三项：与主屏同一套标题、单位与范围。 */
private enum class BurstNumberParam { SECOND_PASS_MP, SECOND_PASS_STEPS, RTX_SCALE }

/** 连拍编辑器最新一次改动：编号与那一份项目，给存盘协程读。 */
private data class EditorEdit(val revision: Int, val project: BurstProject)

/**
 * 连拍项目编辑器。
 *
 * 一条链只有一份公共素材、一份项目参数；分段只保留真正按段不同的东西——提示词、时长、
 * 参考素材、自己的 LoRA。所有改动边改边存，右上角不再放「保存退出」。
 */
@Composable
fun BurstProjectEditorScreen(
    initialProject: BurstProject,
    store: BurstProjectStore,
    /** 改动都存好了（或者没有改动）才调用，由上一层真正退一层。 */
    onBack: () -> Unit,
    /** 登记「请退出」：系统返回、关窗这些路进来时，由编辑器自己先存再退。 */
    onRegisterExitRequest: ((() -> Unit)?) -> Unit,
    onSubmitProject: (BurstProject) -> Unit,
    /** 剧集 / 章节配置页：整页复用编辑器的配置区块，只保留配置相关的卡片。 */
    groupConfig: BurstGroupConfigMode? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalAppSnackbarHostState.current
    // 退出前要确认改动都落了盘：每次改动编一个号，存盘成功确认它写下的那个号
    val saveGate = remember { BurstEditorSaveGate() }
    val saveMutex = remember { Mutex() }
    val latestEdit = remember { AtomicReference(EditorEdit(0, initialProject)) }

    var project by remember { mutableStateOf(initialProject) }
    // 全章连续段号：按分段 id 取，增删段后自动重算；改提示词这类不动结构的编辑不会触发重读。
    val segmentNumbers = remember(groupConfig, project.chapterId, project.segments.map { it.id }, project.manualStartNumber) {
        if (groupConfig != null) emptyMap() else store.numbersFor(project)
    }
    // 有上一项目可接时，首段才出现衔接选项（默认独立生成）。
    val canAttachPrevious = remember(groupConfig, project.id, project.chapterId, project.seriesId) {
        groupConfig == null && project.chapterId.isNotBlank() && store.hasPredecessor(project)
    }
    val segmentFrozen = remember(groupConfig, project.id, project.segments.map { it.id }) {
        groupConfig == null && store.hasFrozenSegments(project)
    }
val submitting by BurstSubmitGate.active.collectAsState()
    var saveStateText by remember { mutableStateOf(context.getString(R.string.h3_burst_saved)) }
    var openSegmentIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var assetToDelete by remember { mutableStateOf<BurstAsset?>(null) }
    var assetReferences by remember { mutableStateOf<AssetRefs?>(null) }

    /** 选完音频要挂到哪儿：null 表示挂公共音频，有值表示挂到这一段自己的音频。 */
    var pendingAudioSegmentId by remember { mutableStateOf<String?>(null) }

    var segmentToDelete by remember { mutableStateOf<BurstSegment?>(null) }
    var segmentToRename by remember { mutableStateOf<BurstSegment?>(null) }
    var showBatchModal by remember { mutableStateOf(false) }
    var showPreflightPromptWarning by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showParams by remember { mutableStateOf(false) }
    var showWorkflowPicker by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    // 恢复默认会一次改掉整个项目的参数，点错很难手工撤回，所以先问一句
    var showRestoreDefaults by remember { mutableStateOf(false) }
    var customParam by remember { mutableStateOf<H3CommonParam?>(null) }
    var customText by remember { mutableStateOf("") }

    /**
     * 二采三项的数值弹窗与超分说明弹窗。
     *
     * 都放在页面级：卡片能收起，弹窗长在卡片里就会跟着一起消失。
     */
    var editing by remember { mutableStateOf<BurstNumberParam?>(null) }
    var editText by remember { mutableStateOf("") }
    var showRtxHelp by remember { mutableStateOf(false) }

    /** 公共素材里选中的那一格，-1 表示没选。 */
    var publicSelected by remember { mutableStateOf(-1) }
    // 素材图的全屏查看沿用 App 里那套查看器；连拍这边用的是手机上那份文件。
    val mediaViewer = LocalMediaViewer.current
    // 「长按能放大」这条只讲一次，与主屏共用同一条记录。
    var showViewHint by remember { mutableStateOf(!h3ViewHintSeen(context)) }
    /** 每段选中的那一格；按段 id 记，滚出屏幕也不会丢。 */
    var segmentSelected by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    val defaultMegapixels = project.defaultParams.resolution.removeSuffix(" MP").trim()
    val workflowChoices = remember {
        WorkflowManager.getAllWorkflows(WorkflowManager.WorkflowSpace.H3)
            .filter { WorkflowManager.isWorkflowEnabled(it.id) }
            .filter { wf ->
                val s = H3Plan.resolve(wf.jsonContent)
                s != null && s.modes.contains(H3Plan.Mode.R2V)
            }
    }
    val selectedWorkflowName = remember(project.workflowId, workflowChoices) {
        workflowChoices.firstOrNull { it.id == project.workflowId }?.name
            ?: WorkflowManager.getWorkflowById(project.workflowId)?.name
            ?: context.getString(R.string.h3_burst_no_workflow)
    }
    val aspectOptions = remember {
        ConnectionManager.nodeTypeRegistry
            .getInputDefinition("ResolutionSelector", "aspect_ratio")?.options.orEmpty()
    }
    val ratioPairs = remember(aspectOptions) {
        H3Resolution.fromServer(aspectOptions).map { it.value to (it.w to it.h) }
    }
    // 模型与高级设置读的是这个项目选的工作流；换工作流，可选项跟着换。
    val projectJson = remember(project.workflowId) {
        WorkflowManager.getWorkflowById(project.workflowId)?.jsonContent
    }
    val spec = remember(projectJson) { projectJson?.let { H3Plan.resolve(it) } }
    val models by ConnectionManager.modelCache.collectAsState()
    /**
     * 这个工作流开了几路参考音频。
     *
     * 不是固定的三：官方参考生视频满配三路，但用户自己那只工作流可能只开了一路、也可能
     * 一个都没开。0 表示不支持，整块音频区都不显示。
     */
    val audioLimit = remember(spec) { spec?.audioSlots?.size ?: 0 }
    var publicAudioExpanded by remember { mutableStateOf(false) }

    val seedExtras = remember(spec) { spec?.extras?.filter { it.input in H3Seed.INPUTS }.orEmpty() }
    val turboKeys = remember(spec) { spec?.let { H3TurboKeys.from(it) } }
    val isTurbo = turboKeys?.complete == true
    var seedAuto by remember(project.workflowId) { mutableStateOf(H3Seed.autoRandom(context)) }

    /** 把最新一次改动写盘；成功就确认它记下的编号。 */
    suspend fun saveLatest(): Boolean = withContext(Dispatchers.IO) {
        saveMutex.withLock {
            // 取最新版本必须在锁里：锁外先读再排队，旧的一份可能后拿到锁、把新的一份盖掉。
            val edit = latestEdit.get()
            // 走 saveEditedProject：合成后的有效项目折回存储形态，覆盖标记与上级素材都留在该在的地方。
            val ok = runCatching { store.saveEditedProject(edit.project) }.isSuccess
            // 确认的编号与刚写下的那一份严格对应，且都在同一次持锁里完成。
            if (ok) saveGate.onSaved(edit.revision)
            ok
        }
    }

    fun markTouched(updated: BurstProject) {
        if (groupConfig != null) {
            // 配置页不存项目：改动直接交给剧集 / 章节那边落盘。
            val next = updated.copy(updatedAt = System.currentTimeMillis())
            project = next
            groupConfig.onChange(next)
            saveStateText = context.getString(R.string.h3_burst_saved)
            return
        }
        val next = updated.copy(updatedAt = System.currentTimeMillis())
        val revision = saveGate.onEdited()
        project = next
        latestEdit.set(EditorEdit(revision, next))
        saveStateText = context.getString(R.string.h3_burst_saving)
        scope.launch {
            val ok = saveLatest()
            // 期间又改过的话，让那一次自己的保存去报状态
            if (saveGate.latestRevision == revision) {
                saveStateText = context.getString(
                    if (ok) R.string.h3_burst_auto_saved else R.string.h3_burst_save_failed
                )
            }
        }
    }

    /**
     * 编辑器唯一的退出路（左上角箭头、系统返回、下滑关窗都走这里）：
     * 改动都存好了就走，还有没存的先存再走；存失败留在原地，并给一个「重试」。
     * 存到一半再按一次直接不理，不会连退两层。
     */
    fun requestExit() {
        if (groupConfig != null) {
            onBack()
            return
        }
        when (saveGate.onExitRequest()) {
            EditorExitDecision.IGNORE -> Unit
            EditorExitDecision.LEAVE -> onBack()
            EditorExitDecision.SAVE_THEN_LEAVE -> {
                saveStateText = context.getString(R.string.h3_burst_saving)
                scope.launch {
                    var ok = saveLatest()
                    // 存盘期间又改了几笔：接着存，直到最新的一份也落了盘才走
                    while (ok && saveGate.dirty) ok = saveLatest()
                    if (ok) {
                        onBack()
                    } else {
                        saveGate.onExitSaveFailed()
                        saveStateText = context.getString(R.string.h3_burst_save_failed)
                        val host = snackbar ?: return@launch
                        val result = host.showSnackbar(
                            message = context.getString(R.string.h3_burst_exit_save_failed),
                            actionLabel = context.getString(R.string.button_retry),
                            duration = SnackbarDuration.Indefinite
                        )
                        if (result == SnackbarResult.ActionPerformed) requestExit()
                    }
                }
            }
        }
    }

    // 返回键 / 返回手势：和左上角箭头、关窗走同一条退出路
    val latestRequestExit = rememberUpdatedState { requestExit() }
    BackHandler { latestRequestExit.value() }
    DisposableEffect(Unit) {
        onRegisterExitRequest { latestRequestExit.value() }
        onDispose { onRegisterExitRequest(null) }
    }

    fun assetOf(id: String?): BurstAsset? = project.assets.firstOrNull { it.id == id }

    /** 项目级参数：没改过的键不存，读的时候回落到工作流自己的值。 */
    fun extraText(key: String, fallback: String): String = project.extras[key] ?: fallback

    fun setExtra(key: String, value: String) {
        markTouched(project.copy(extras = project.extras + (key to value)))
    }

    /** 这一段真正会带上的图：跟随公共素材时先排公共的，再接自己的。 */
    fun visibleRefIds(segment: BurstSegment): List<String> {
        val own = segment.ownAssetIds.filter { assetOf(it) != null }
        return if (segment.usePublicAssets) {
            (project.publicAssetIds.filter { assetOf(it) != null } + own).distinct()
        } else own
    }

    fun tailPresent(index: Int, segment: BurstSegment): Boolean =
        (index > 0 || (index == 0 && canAttachPrevious)) &&
            segment.continuationMode == ContinuationMode.AUTO_TAIL

    /**
     * 一组素材的全屏查看：按提交顺序翻页，从点中的那张开始。
     *
     * 读不出文件的那几张直接跳过——查看器里翻到一张空白比少一张更让人以为丢图。
     */
    fun openAssetViewer(ids: List<String>, atId: String?) {
        val pairs = ids.mapNotNull { id ->
            val asset = assetOf(id) ?: return@mapNotNull null
            if (asset.localUri.isBlank()) return@mapNotNull null
            id to h3LocalAssetItem(asset.localUri, asset.fileName)
        }
        if (pairs.isEmpty()) return
        val start = pairs.indexOfFirst { it.first == atId }.coerceAtLeast(0)
        mediaViewer.openGallery(pairs.map { it.second }, start, readOnly = true) {}
    }

    /**
     * 段里动一格就脱离公共素材：当前看到的名单就地变成自己的名单，开关自己关掉。
     */
    fun mutateCells(segmentIndex: Int, segment: BurstSegment, transform: (MutableList<String>) -> Unit) {
        val list = visibleRefIds(segment).toMutableList()
        transform(list)
        val cap = if (tailPresent(segmentIndex, segment)) MAX_REFS - 1 else MAX_REFS
        val cleaned = list.distinct().take(cap)
        markTouched(
            project.copy(
                segments = project.segments.map {
                    if (it.id == segment.id) it.copy(ownAssetIds = cleaned, usePublicAssets = false) else it
                }
            )
        )
    }

    fun updateSegment(segment: BurstSegment) {
        markTouched(project.copy(segments = project.segments.map { if (it.id == segment.id) segment else it }))
    }

    /**
     * 异步回调（例如抽帧）回来时只按 id 找最新状态里的那一段，且只改 [BurstSegment.manualVideoUri]：
     * 拿注册回调时捕获的整段覆盖，会把期间用户改过的预览词、时长等一起写回旧值。
     */
    fun setSegmentManualVideo(segmentId: String, assetId: String?) {
        markTouched(
            project.copy(
                segments = project.segments.map {
                    if (it.id == segmentId) it.copy(manualVideoUri = assetId) else it
                }
            )
        )
    }

    /** 换公共素材里的某一张：文件换掉，id 不变，脱离的分段跟着换。 */
    suspend fun replaceAssetFile(assetId: String, uri: Uri, preferredName: String? = null) {
        val old = project.assets.firstOrNull { it.id == assetId } ?: return
        // 换图走同一条校验：新图解码不通过就不换，旧图原样留着，比换成一个打不开的文件强。
        val imported = withContext(Dispatchers.IO) { importAsset(context, uri, project.assets.size + 1, preferredName) }
            .getOrElse { error ->
                Toast.makeText(
                    context,
                    context.getString(R.string.h3_burst_import_failed, error.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
                return
            }
        val updated = project.copy(
            assets = project.assets.map {
                if (it.id == assetId) {
                    it.copy(
                        localUri = imported.localUri,
                        fileName = imported.fileName,
                        // 换了一张图，之前那些「已经传过了」的名字全都对不上这张新图。
                        serverFileNames = emptyMap()
                    )
                } else it
            }
        )
        markTouched(updated)
        val projectId = project.id
        withContext(Dispatchers.IO) {
            runCatching {
                // 副本共用原项目那份素材文件，只有没有别的项目再用它时才删旧图。
                if (!store.isFileUsedByOtherProject(old.localUri, projectId) &&
                    !store.isFileUsedByActiveTask(old.localUri)) File(old.localUri).delete()
            }
        }
        Toast.makeText(context, context.getString(R.string.h3_burst_asset_replaced), Toast.LENGTH_SHORT).show()
    }

    /** 段内换一格：新建一张素材放到这个位置，位置前后不动。 */
    suspend fun replaceCell(segmentId: String, position: Int, uri: Uri, preferredName: String? = null) {
        val beforeSegment = project.segments.firstOrNull { it.id == segmentId } ?: return
        if (position !in visibleRefIds(beforeSegment).indices) return
        val asset = withContext(Dispatchers.IO) { importAsset(context, uri, project.assets.size + 1, preferredName) }
            .getOrElse { error ->
                Toast.makeText(
                    context,
                    context.getString(R.string.h3_burst_import_failed, error.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
                return
            }
        val segment = project.segments.firstOrNull { it.id == segmentId } ?: return
        val index = project.segments.indexOf(segment)
        val list = visibleRefIds(segment).toMutableList()
        if (position !in list.indices) return
        list[position] = asset.id
        val cap = if (tailPresent(index, segment)) MAX_REFS - 1 else MAX_REFS
        markTouched(
            project.copy(
                assets = project.assets + asset,
                segments = project.segments.map {
                    if (it.id == segmentId) it.copy(ownAssetIds = list.distinct().take(cap), usePublicAssets = false) else it
                }
            )
        )
    }

    /**
     * 选图统一先开主屏那张面板（H3SourcePickerSheet）：服务器已有素材、本例提取的帧、
     * 历史生成都能直接挑，面板里最后一个「从设备」磁贴才落到系统文件选择器。
     *
     * 面板交回来的是三种形态之一，落到连拍这边都得先变成一份本地文件，再走同一条导入：
     * 提取帧本来就在手机上；服务器素材与图库条目只有字节，读回来存一张 PNG 再导入。
     */
    var pickerTarget by remember { mutableStateOf<PickTarget?>(null) }
    /** 「从设备」会先关面板再拉起系统选择器，这中间要记住这趟是给谁选的。 */
    var albumTarget by remember { mutableStateOf<PickTarget?>(null) }

    /**
     * 交回来的一格落地。返回 false 表示这一次没落成（满了、读不出、导入失败），批量添加靠它
     * 统计「几张进来了、几张没进来」，不再静默丢。
     *
     * [quiet] 给批量用：一张一句「已加入」弹 N 次会盖住最后那句汇总。
     */
    suspend fun applyPicked(
        target: PickTarget,
        uri: Uri,
        preferredName: String?,
        quiet: Boolean = false
    ): Boolean {
        return when (target) {
            PickTarget.PublicAdd -> {
                // 批量时前面几张已经把名单撑满，这一张就不再加了。
                if (project.publicAssetIds.size >= MAX_REFS) return false
                val imported = withContext(Dispatchers.IO) {
                    importAsset(context, uri, project.assets.size + 1, preferredName)
                }.getOrElse { error ->
                    if (!quiet) Toast.makeText(
                        context,
                        context.getString(R.string.h3_burst_import_failed, error.message ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                    return false
                }
                markTouched(
                    project.copy(
                        assets = project.assets + imported,
                        publicAssetIds = project.publicAssetIds + imported.id
                    )
                )
                if (!quiet) Toast.makeText(context, context.getString(R.string.h3_burst_public_added), Toast.LENGTH_SHORT).show()
                true
            }

            is PickTarget.SegmentAdd -> {
                val segment = project.segments.firstOrNull { it.id == target.segmentId } ?: return false
                val index = project.segments.indexOf(segment)
                val cap = if (tailPresent(index, segment)) MAX_REFS - 1 else MAX_REFS
                if (visibleRefIds(segment).size >= cap) return false
                val imported = withContext(Dispatchers.IO) {
                    importAsset(context, uri, project.assets.size + 1, preferredName)
                }.getOrElse { error ->
                    if (!quiet) Toast.makeText(
                        context,
                        context.getString(R.string.h3_burst_import_failed, error.message ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                    return false
                }
                val list = (visibleRefIds(segment) + imported.id).toMutableList()
                markTouched(
                    project.copy(
                        assets = project.assets + imported,
                        segments = project.segments.map {
                            if (it.id == segment.id) it.copy(ownAssetIds = list.distinct().take(cap), usePublicAssets = false) else it
                        }
                    )
                )
                true
            }

            is PickTarget.PublicReplace -> {
                replaceAssetFile(target.assetId, uri, preferredName); true
            }
            is PickTarget.SegmentReplace -> {
                replaceCell(target.segmentId, target.position, uri, preferredName); true
            }
        }
    }

    val albumLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val target = albumTarget
        albumTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        scope.launch { applyPicked(target, uri, null) }
    }

    /**
     * 把面板交回来的一格变成一份本地文件，好走同一条导入。
     *
     * 提取帧本来就在这台手机上，直接用；服务器素材与图库条目只有字节，先从缓存取回来存一张
     * PNG。取不到（图库条目已被清掉、离线读不到 input）就返回 null，由调用方报一句实话。
     */
    suspend fun materializePick(filename: String, localPath: String?, item: GalleryItem?): File? =
        withContext(Dispatchers.IO) {
            runCatching {
                if (localPath != null) {
                    File(localPath).takeIf { it.isFile && it.length() > 0L }
                } else {
                    // 服务器素材按名字读 input 里的那份；图库条目按它自己的缓存键读 output 那份。
                    val key = item?.toCacheKey() ?: serverInputKey(filename)
                    val subfolder = item?.subfolder ?: ServerInputs.File(filename).subfolder
                    val type = item?.type ?: ServerInputs.TYPE
                    val bitmap = MediaCache.fetchImage(key, subfolder, type)
                        ?: return@runCatching null
                    val dir = File(context.cacheDir, "burst_pick").apply { mkdirs() }
                    val staged = File(dir, "pick_${UUID.randomUUID().toString().take(8)}.png")
                    val written = try {
                        FileOutputStream(staged).use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    if (written && staged.length() > 0L) staged else {
                        staged.delete()
                        null
                    }
                }
            }.getOrNull()
        }

    /**
     * 一次勾了好几张：按勾选顺序逐张落地，最后只报一句汇总。混合来源本来就会有的读不出来，
     * 所以失败张数必须说，不能让人以为全进来了。
     */
    suspend fun addPickedBatch(target: PickTarget, sources: List<H3PickedSource>) {
        var added = 0
        var failed = 0
        for (src in sources) {
            val staged = materializePick(src.filename, src.localPath, src.item)
            if (staged == null) {
                failed++
                continue
            }
            try {
                if (applyPicked(target, Uri.fromFile(staged), src.filename, quiet = true)) added++ else failed++
            } finally {
                staged.delete()
            }
        }
        val msg = if (failed == 0) {
            context.getString(R.string.h3_pick_added, added)
        } else {
            context.getString(R.string.h3_pick_added_partial, added, failed)
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    /** 公共素材满了就停在门口：以前多选会静默丢掉多出来的那几张。 */
    fun addPublicAsset() {
        if (project.publicAssetIds.size >= MAX_REFS) {
            Toast.makeText(context, context.getString(R.string.h3_refs_min_max, MAX_REFS), Toast.LENGTH_SHORT).show()
            return
        }
        pickerTarget = PickTarget.PublicAdd
    }

    /** 这一段的格子占满了就不再开面板，与主屏加参照图同一套闸门。 */
    fun addOwnAsset(segment: BurstSegment) {
        val index = project.segments.indexOf(segment)
        val cap = if (tailPresent(index, segment)) MAX_REFS - 1 else MAX_REFS
        if (visibleRefIds(segment).size >= cap) {
            Toast.makeText(context, context.getString(R.string.h3_refs_min_max, cap), Toast.LENGTH_SHORT).show()
            return
        }
        pickerTarget = PickTarget.SegmentAdd(segment.id)
    }

    // 音频选择器：系统文件选择里只列音频。音频不在相册那一类里，所以不能复用图片那个入口。
    val audioPickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val segmentId = pendingAudioSegmentId
        pendingAudioSegmentId = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val audio = withContext(Dispatchers.IO) { importAudio(context, uri) }
                .getOrElse { error ->
                    Toast.makeText(
                        context,
                        context.getString(R.string.h3_burst_audio_failed, error.message ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
            if (segmentId == null) {
                // 公共音频：接在已有的后面。超出这个工作流的音频口数就不再加了，宁可加不进去，
                // 也不要让某一条悄悄躺在名单里、提交时才被拦下。
                if (project.publicAudioIds.size >= audioLimit) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.h3_burst_audio_limits, audioLimit),
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                markTouched(
                    project.copy(
                        audios = project.audios + audio,
                        publicAudioIds = project.publicAudioIds + audio.id
                    )
                )
            } else {
                markTouched(
                    project.copy(
                        audios = project.audios + audio,
                        segments = project.segments.map {
                            if (it.id == segmentId) it.copy(ownAudioIds = it.ownAudioIds + audio.id) else it
                        }
                    )
                )
            }
        }
    }

    // 参数面板：整条链共用一套，只有比例、像素量、步数三项。
    if (showParams) H3CommonParamsSheet(
        seconds = project.defaultParams.durationSeconds.toString(),
        ratio = project.defaultParams.aspect,
        megapixels = defaultMegapixels,
        steps = project.defaultParams.steps.toString(),
        ratioPairs = ratioPairs,
        extraRatioPairs = emptyList(),
        ratioEnabled = true,
        busy = false,
        onSeconds = {},
        onRatio = { r -> markTouched(project.copy(defaultParams = project.defaultParams.copy(aspect = r))) },
        onMegapixels = { v ->
            markTouched(project.copy(defaultParams = project.defaultParams.copy(resolution = "$v MP")))
        },
        onSteps = { v ->
            val n = v.toIntOrNull() ?: project.defaultParams.steps
            markTouched(project.copy(defaultParams = project.defaultParams.copy(steps = n)))
        },
        onCustom = { param, current ->
            customParam = param
            customText = current
        },
        onDismiss = { showParams = false },
        showSeconds = false,
        footer = if (seedExtras.isEmpty()) null else {
            {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.h3_panel_seed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    H3SeedField(
                        value = seedExtras.firstOrNull()?.let { project.extras[it.key] ?: it.value.toString() }.orEmpty(),
                        auto = seedAuto,
                        enabled = true,
                        onAutoChange = { on -> H3Seed.setAutoRandom(context, on); seedAuto = on },
                        onRoll = {
                            val rolls = seedExtras.associate { e -> e.key to H3Seed.next().toString() }
                            markTouched(project.copy(extras = project.extras + rolls))
                        },
                        onValueChange = { text ->
                            val key = seedExtras.firstOrNull()?.key
                            if (key != null) markTouched(project.copy(extras = project.extras + (key to text)))
                        }
                    )
                }
            }
        }
    )

    customParam?.let { param ->
        AlertDialog(
            onDismissRequest = { customParam = null },
            title = {
                Text(
                    when (param) {
                        H3CommonParam.SECONDS -> stringResource(R.string.h3_panel_duration)
                        H3CommonParam.MEGAPIXELS -> stringResource(R.string.h3_megapixels)
                        H3CommonParam.STEPS -> stringResource(R.string.h3_sampling_steps)
                    }
                )
            },
            text = {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val text = customText.trim()
                    when (param) {
                        H3CommonParam.SECONDS -> text.toDoubleOrNull()?.takeIf { it in 1.0..60.0 }?.let { v ->
                            markTouched(project.copy(defaultParams = project.defaultParams.copy(durationSeconds = v.toInt())))
                        }
                        H3CommonParam.MEGAPIXELS -> text.toDoubleOrNull()?.takeIf { it in 0.1..1.0 }?.let { v ->
                            markTouched(project.copy(defaultParams = project.defaultParams.copy(resolution = "$v MP")))
                        }
                        H3CommonParam.STEPS -> text.toIntOrNull()?.takeIf { it in 1..100 }?.let { v ->
                            markTouched(project.copy(defaultParams = project.defaultParams.copy(steps = v)))
                        }
                    }
                    customParam = null
                }) { Text(stringResource(R.string.h3_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { customParam = null }) { Text(stringResource(R.string.h3_cancel)) }
            }
        )
    }

    if (showWorkflowPicker) AlertDialog(
        onDismissRequest = { showWorkflowPicker = false },
        title = { Text(stringResource(R.string.h3_burst_workflow_label)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                workflowChoices.forEach { wf ->
                    TextButton(
                        onClick = {
                            // 换工作流就换一整套节点；旧工作流的参数键不再适用，一并清掉。
                            markTouched(project.copy(workflowId = wf.id, extras = emptyMap()))
                            showWorkflowPicker = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                wf.name,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Start
                            )
                            if (wf.id == project.workflowId) Text("✓")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { showWorkflowPicker = false }) { Text(stringResource(R.string.h3_close)) }
        }
    )

    // 选素材：与 H3 主屏同一个面板，四种去向共用一张，去向由 pickerTarget 决定。
    pickerTarget?.let { target ->
        // 只有「加」能多选，还剩几格就最多挑几张；换图是一次一格的活儿，仍走单选。
        val remaining = when (target) {
            PickTarget.PublicAdd -> MAX_REFS - project.publicAssetIds.size
            is PickTarget.SegmentAdd -> {
                val segment = project.segments.firstOrNull { it.id == target.segmentId }
                if (segment == null) 1 else {
                    val index = project.segments.indexOf(segment)
                    val cap = if (tailPresent(index, segment)) MAX_REFS - 1 else MAX_REFS
                    cap - visibleRefIds(segment).size
                }
            }
            else -> 1
        }.coerceAtLeast(1)
        val canMulti = target is PickTarget.PublicAdd || target is PickTarget.SegmentAdd
        H3SourcePickerSheet(
            title = stringResource(R.string.h3_pick_ref),
            currentSelectedFile = null,
            onDismiss = { pickerTarget = null },
            onPickFromAlbum = {
                pickerTarget = null
                albumTarget = target
                albumLauncher.launch("image/*")
            },
            maxPick = if (canMulti) remaining else 1,
            onSelectFiles = if (canMulti) {
                { sources ->
                    pickerTarget = null
                    scope.launch { addPickedBatch(target, sources) }
                }
            } else null,
            onSelectFile = { filename, localPath, item ->
                pickerTarget = null
                scope.launch {
                    val staged = materializePick(filename, localPath, item)
                    if (staged == null) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.h3_msg_gallery_gone),
                            Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    try {
                        applyPicked(target, Uri.fromFile(staged), filename)
                    } finally {
                        // 这里只是中转：像素已经抄进素材目录了，这份副本不用留。
                        staged.delete()
                    }
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = groupConfig?.title ?: stringResource(R.string.h3_burst_editor_title),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = saveStateText,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                ),                navigationIcon = {
                    IconButton(onClick = { requestExit() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.h3_burst_back)
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (groupConfig == null) item {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = project.name,
                        onValueChange = { markTouched(project.copy(name = it)) },
                        label = { Text(stringResource(R.string.h3_burst_project_name_label)) },
                        placeholder = { Text(stringResource(R.string.h3_burst_project_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.h3_burst_more))
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.h3_burst_export_project)) },
                                onClick = {
                                    showMoreMenu = false
                                    val json = sh.hnet.comfychair.burst.storage.BurstProjectJson.serializeProject(project)
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("BurstProject", json))
                                    Toast.makeText(context, context.getString(R.string.h3_burst_export_project_desc), Toast.LENGTH_SHORT).show()
                                },
                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) }
                            )
                            if (project.chapterId.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.h3_burst_follow_parent)) },
                                    onClick = {
                                        showMoreMenu = false
                                        scope.launch {
                                            val restored = withContext(Dispatchers.IO) {
                                                store.restoreFollowParent(project.id)
                                            }
                                            if (restored != null) {
                                                markTouched(restored)
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.h3_burst_follow_parent_done),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
            }

            groupConfig?.header?.let { header -> item { header() } }
            if (groupConfig?.locked == true && groupConfig.lockedSummary != null) {
                item { groupConfig.lockedSummary.invoke() }
            }

            // Card 1: 公共素材
            item {
                EditorCard(
                    title = groupConfig?.assetsTitle ?: stringResource(R.string.h3_burst_public_title),
                    subtitle = groupConfig?.assetsSubtitle ?: stringResource(R.string.h3_burst_public_sub)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.h3_burst_public_count,
                                project.publicAssetIds.size,
                                MAX_REFS
                            ),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { addPublicAsset() }) {
                            Text(stringResource(R.string.h3_burst_add_asset))
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = groupConfig?.assetsHelp ?: stringResource(R.string.h3_burst_public_help),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                    // 主屏那边没看到这条提示的人，第一次在连拍里见到素材图也能看到一次。
                    if (showViewHint && project.publicAssetIds.isNotEmpty()) {
                        H3AssetViewHintRow(onDismiss = {
                            h3MarkViewHintSeen(context)
                            showViewHint = false
                        })
                    }
                    Spacer(Modifier.height(12.dp))

                    if (project.publicAssetIds.isEmpty()) {
                        EmptyHint(
                            icon = Icons.Outlined.PhotoLibrary,
                            title = stringResource(R.string.h3_burst_no_assets),
                            desc = stringResource(R.string.h3_burst_no_assets_desc)
                        )
                    } else {
                        BurstRefGrid(
                            cells = project.publicAssetIds.mapIndexed { index, id ->
                                val asset = assetOf(id)
                                BurstRefCell(
                                    assetId = id,
                                    number = index + 1,
                                    fileName = asset?.fileName.orEmpty(),
                                    localPath = asset?.localUri.orEmpty()
                                )
                            },
                            selectedIndex = publicSelected,
                            canAdd = project.publicAssetIds.size < MAX_REFS,
                            onSelect = { publicSelected = it },
                            onAdd = { addPublicAsset() },
                            onView = { index ->
                                openAssetViewer(project.publicAssetIds, project.publicAssetIds.getOrNull(index))
                            }
                        )

                        if (publicSelected in project.publicAssetIds.indices) {
                            val id = project.publicAssetIds[publicSelected]
                            Spacer(Modifier.height(8.dp))
                            BurstRefActionRow(
                                actions = listOf(
                                    stringResource(R.string.h3_view_asset_short) to {
                                        openAssetViewer(project.publicAssetIds, id)
                                    },
                                    stringResource(R.string.h3_burst_prepend) to if (publicSelected > 0) {
                                        {
                                            val list = project.publicAssetIds.toMutableList()
                                            java.util.Collections.swap(list, publicSelected, publicSelected - 1)
                                            publicSelected -= 1
                                            markTouched(project.copy(publicAssetIds = list))
                                        }
                                    } else null,
                                    stringResource(R.string.h3_burst_append) to if (publicSelected < project.publicAssetIds.size - 1) {
                                        {
                                            val list = project.publicAssetIds.toMutableList()
                                            java.util.Collections.swap(list, publicSelected, publicSelected + 1)
                                            publicSelected += 1
                                            markTouched(project.copy(publicAssetIds = list))
                                        }
                                    } else null,
                                    stringResource(R.string.h3_burst_replace) to {
                                         pickerTarget = PickTarget.PublicReplace(id)
                                    },
                                    stringResource(R.string.h3_burst_unuse) to {
                                        publicSelected = -1
                                        if (store.isInheritedAsset(project, id)) {
                                             Toast.makeText(context, context.getString(R.string.h3_burst_err_inherited_asset), Toast.LENGTH_SHORT).show()
                                         } else {
                                             markTouched(
                                                 if (groupConfig != null) store.withoutPublicAsset(project, id)
                                                 else store.detachPublicAsset(project, id)
                                             )
                                         }
                                    },
                                    stringResource(R.string.h3_burst_delete) to {
                                        val asset = assetOf(id)
                                        if (asset != null) {
                                            val refs = store.checkAssetReferences(project, id)
                                            if (refs.isReferenced) {
                                                assetReferences = AssetRefs(
                                                    positions = refs.referencingSlots.map { it.slotIndex },
                                                    segments = refs.referencingSegments.map { it.name }
                                                )
                                                assetToDelete = asset
                                            } else {
                                                publicSelected = -1
                                                if (store.isInheritedAsset(project, id)) {
                                                 Toast.makeText(context, context.getString(R.string.h3_burst_err_inherited_asset), Toast.LENGTH_SHORT).show()
                                             } else {
                                                 markTouched(
                                                     if (groupConfig != null) store.withoutAsset(project, id)
                                                     else store.removeAsset(project, id)
                                                 )
                                             }
                                            }
                                        }
                                    }
                                )
                            )
                        }
                    }
                    if (audioLimit > 0) {
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            thickness = 0.5.dp
                        )
                        Spacer(Modifier.height(8.dp))

                        val publicAudios = project.publicAudioIds.mapNotNull { id ->
                            project.audios.firstOrNull { it.id == id }
                        }
                        BurstAudioSection(
                            audios = publicAudios,
                            max = audioLimit,
                            expanded = publicAudioExpanded,
                            onToggle = { publicAudioExpanded = !publicAudioExpanded },
                            onAdd = {
                                pendingAudioSegmentId = null
                                audioPickLauncher.launch("audio/*")
                            },
                            onReplace = { oldAudioId ->
                                pendingAudioSegmentId = null
                                 markTouched(
                                     if (groupConfig != null) store.withoutPublicAudio(project, oldAudioId)
                                     else store.detachPublicAudio(project, oldAudioId)
                                 )
                                audioPickLauncher.launch("audio/*")
                            },
                            onRemove = { audioId ->
                                 markTouched(
                                     if (groupConfig != null) store.withoutPublicAudio(project, audioId)
                                     else store.detachPublicAudio(project, audioId)
                                 )
                            }
                        )
                    } else if (project.publicAudioIds.isNotEmpty() || project.segments.any { it.ownAudioIds.isNotEmpty() }) {
                        val count = (project.publicAudioIds + project.segments.flatMap { it.ownAudioIds }).distinct().size
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.h3_burst_audio_ignored_hint, count),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        markTouched(
                                            project.copy(
                                                publicAudioIds = emptyList(),
                                                segments = project.segments.map { it.copy(ownAudioIds = emptyList()) }
                                            )
                                        )
                                    }
                                ) {
                                    Text(
                                        stringResource(R.string.h3_burst_clear_audios),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 2: 视频分段（配置页没有分段）
            if (groupConfig == null) item {
                EditorCard(
                    title = stringResource(R.string.h3_burst_segments_title),
                    subtitle = stringResource(R.string.h3_burst_segments_sub)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.h3_burst_segment_count, project.segments.size),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (project.segments.isNotEmpty() && project.assets.isNotEmpty()) {
                            TextButton(onClick = { showBatchModal = true }) {
                                Text(stringResource(R.string.h3_burst_batch_apply_asset))
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                val (updated, newSeg) = store.addSegment(project)
                                val conflicts = store.conflictsFor(updated)
                                if (conflicts.isNotEmpty()) {
                                    // 撞上别的项目已冻结的段号：直接拦下，不悄悄挪号。
                                    store.removeSegment(updated, newSeg.id)
                                    val c = conflicts.first()
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.h3_burst_err_number_conflict,
                                            c.projectName.ifBlank { context.getString(R.string.h3_burst_new_project_name) },
                                            BurstNumbering.format(c.segmentNumber)
                                        ),
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    openSegmentIds = openSegmentIds + newSeg.id
                                    markTouched(updated)
                                }
                            }
                        ) {
                            Text(stringResource(R.string.h3_burst_add_segment))
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Spacer(Modifier.height(2.dp))

                    if (project.segments.isEmpty()) {
                        EmptyHint(
                            icon = Icons.Outlined.ViewTimeline,
                            title = stringResource(R.string.h3_burst_no_segments),
                            desc = stringResource(R.string.h3_burst_no_segments_desc)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            project.segments.forEachIndexed { index, segment ->
                                // 按分段 id 建 key：删段、上下移之后，卡片内部的 remember 跟着自己的段走，
                                // 不会串到相邻分段上。
                                key(segment.id) {
                                    val isOpen = openSegmentIds.contains(segment.id)
                                    SegmentCard(
                                        segment = segment,
                                        index = index,
                                        total = project.segments.size,
                                        displayNumber = segmentNumbers[segment.id] ?: (index + 1),
                                        canAttachPrevious = index == 0 && canAttachPrevious,
                                        isOpen = isOpen,
                                        selectedCell = segmentSelected[segment.id] ?: -1,
                                        publicAssets = project.publicAssetIds.mapNotNull { assetOf(it) },
                                        assetOf = ::assetOf,
                                        publicAudios = project.publicAudioIds.mapNotNull { id ->
                                            project.audios.firstOrNull { it.id == id }
                                        },
                                        audioOf = { id -> project.audios.firstOrNull { it.id == id } },
                                        audioLimit = audioLimit,
                                        onAddAudio = {
                                            pendingAudioSegmentId = segment.id
                                            audioPickLauncher.launch("audio/*")
                                        },
                                        onRemoveAudio = { audioId ->
                                            markTouched(
                                                project.copy(
                                                    segments = project.segments.map {
                                                        if (it.id == segment.id) it.copy(ownAudioIds = it.ownAudioIds - audioId)
                                                        else it
                                                    }
                                                )
                                            )
                                        },
                                        loraOptions = models.loras,
                                        canMoveUp = index > 0,
                                        canMoveDown = index < project.segments.size - 1,
                                        onToggleOpen = {
                                            openSegmentIds = if (isOpen) openSegmentIds - segment.id
                                            else openSegmentIds + segment.id
                                        },
                                        onSelectCell = { cell ->
                                            segmentSelected = segmentSelected + (segment.id to cell)
                                        },
                                        onRename = { segmentToRename = segment },
                                        onUpdate = { updateSegment(it) },
                                        onSetManualVideo = { assetId -> setSegmentManualVideo(segment.id, assetId) },
                                        onAddAsset = { newAsset ->
                                            markTouched(project.copy(assets = project.assets + newAsset))
                                        },
                                        onDelete = { segmentToDelete = segment },
                                        onMoveUp = {
                                            if (segmentFrozen) {
                                                Toast.makeText(context, context.getString(R.string.h3_burst_err_frozen_reorder), Toast.LENGTH_SHORT).show()
                                            } else {
                                                val list = project.segments.toMutableList()
                                                java.util.Collections.swap(list, index, index - 1)
                                                markTouched(project.copy(segments = renumber(list)))
                                            }
                                        },
                                        onMoveDown = {
                                            if (segmentFrozen) {
                                                Toast.makeText(context, context.getString(R.string.h3_burst_err_frozen_reorder), Toast.LENGTH_SHORT).show()
                                            } else {
                                                val list = project.segments.toMutableList()
                                                java.util.Collections.swap(list, index, index + 1)
                                                markTouched(project.copy(segments = renumber(list)))
                                            }
                                        },
                                         onAddRef = { addOwnAsset(segment) },
                                         onPickReplace = { position ->
                                             pickerTarget = PickTarget.SegmentReplace(segment.id, position)
                                         },
                                        onMutateCells = { transform -> mutateCells(index, segment, transform) },
                                        onToggleFollow = { follow ->
                                            val visible = visibleRefIds(segment)
                                            val cap = if (tailPresent(index, segment)) MAX_REFS - 1 else MAX_REFS
                                            updateSegment(
                                                if (follow) {
                                                    val own = visible.filter { it !in project.publicAssetIds }
                                                    segment.copy(usePublicAssets = true, ownAssetIds = own.distinct().take(cap))
                                                } else {
                                                    segment.copy(usePublicAssets = false, ownAssetIds = visible.distinct().take(cap))
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 3: 项目概览（三格紧凑卡片，与项目默认参数同一套 H3PanelTile）
            if (groupConfig == null) item {
                val isZh = Locale.getDefault().language.startsWith("zh")
                val totalSeconds = project.segments.sumOf { it.durationSeconds }
                val totalDurationText = formatBurstDuration(totalSeconds, isZh)

                EditorCard(title = stringResource(R.string.h3_burst_overview_title)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        H3PanelTile(
                            label = stringResource(R.string.h3_burst_overview_segments),
                            value = "${project.segments.size}",
                            icon = "▶",
                            modifier = Modifier.weight(1f)
                        )
                        H3PanelTile(
                            label = stringResource(R.string.h3_burst_overview_assets),
                            value = "${project.publicAssetIds.size}",
                            icon = "◫",
                            modifier = Modifier.weight(1f)
                        )
                        H3PanelTile(
                            label = stringResource(R.string.h3_burst_overview_total_duration),
                            value = totalDurationText,
                            icon = "⏱",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Card 4: 项目默认参数（一行三格，与主屏同一套格子）
            if (groupConfig?.locked != true) item {
                EditorCard(
                    title = groupConfig?.paramsTitle ?: stringResource(R.string.h3_burst_default_params_title),
                    subtitle = groupConfig?.paramsSubtitle ?: stringResource(R.string.h3_burst_default_params_sub),
                    trailing = {
                        TextButton(onClick = { showParams = true }) {
                            Text(stringResource(R.string.h3_panel_title) + " ›")
                        }
                    }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        H3PanelTile(
                            label = stringResource(R.string.h3_aspect_ratio),
                            value = project.defaultParams.aspect,
                            icon = "▣",
                            modifier = Modifier.weight(1f),
                            onClick = { showParams = true }
                        )
                        H3PanelTile(
                            label = stringResource(R.string.h3_megapixels),
                            value = "$defaultMegapixels MP",
                            icon = "▧",
                            modifier = Modifier.weight(1f),
                            onClick = { showParams = true }
                        )
                        H3PanelTile(
                            label = stringResource(R.string.h3_sampling_steps),
                            value = stringResource(R.string.h3_steps_value, project.defaultParams.steps.toString()),
                            icon = "◉",
                            modifier = Modifier.weight(1f),
                            onClick = { showParams = true }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        thickness = 0.5.dp
                    )
                    Spacer(Modifier.height(10.dp))

                    // 工作流：进项目时继承主屏当前那只，之后跟着项目走。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showWorkflowPicker = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.h3_burst_workflow_label),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = selectedWorkflowName,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            stringResource(R.string.h3_switch),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.h3_burst_default_params_help),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                }
            }

            // Card 5: 模型与 LoRA（整条链共用，排在本段 LoRA 之前）
            if (groupConfig?.locked != true) item {
                EditorCard(
                    title = stringResource(R.string.h3_section_models),
                    subtitle = stringResource(R.string.h3_burst_model_hint),
                    trailing = {
                        TextButton(onClick = { showModels = !showModels }) {
                            Text(if (showModels) stringResource(R.string.h3_collapse) else stringResource(R.string.h3_expand))
                        }
                    }
                ) {
                    if (!showModels) {
                        val names = listOfNotNull(spec?.unet?.value, spec?.clip?.value)
                            .map { it.substringAfterLast('\\').substringAfterLast('/') }
                        Text(
                            text = if (names.isEmpty()) stringResource(R.string.h3_no_scalar_params) else names.joinToString(" · "),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        if (spec == null) {
                            Text(
                                text = stringResource(R.string.h3_workflow_not_h3),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            H3SettingGroup(stringResource(R.string.h3_group_unet)) {
                                spec.unet?.let { ref ->
                                    H3ChoiceField(
                                        label = "UNET",
                                        selectedValue = extraText(ref.key, ref.value.toString()),
                                        options = models.unets,
                                        onValueChange = { setExtra(ref.key, it) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))

                            H3SettingGroup(
                                title = groupConfig?.loraTitle ?: stringResource(R.string.h3_burst_project_lora),
                                hint = stringResource(R.string.h3_lora_count_short, project.loras.size, H3Plan.LoraAdd.MAX_ENTRIES),
                                action = {
                                    TextButton(
                                        enabled = project.loras.size < H3Plan.LoraAdd.MAX_ENTRIES,
                                        onClick = { markTouched(project.copy(loras = project.loras + BurstLoRA(modelName = ""))) }
                                    ) { Text("+ " + stringResource(R.string.h3_add)) }
                                }
                            ) {
                                Text(
                                    stringResource(R.string.h3_burst_project_lora_hint),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 16.sp
                                )
                                if (project.loras.isEmpty()) {
                                    Text(
                                        stringResource(R.string.h3_burst_no_lora_yet),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                project.loras.forEachIndexed { idx, lora ->
                                    LoraRow(
                                        lora = lora,
                                        options = models.loras,
                                        onChange = { changed ->
                                            val list = project.loras.toMutableList()
                                            list[idx] = changed
                                            markTouched(project.copy(loras = list))
                                        },
                                        onRemove = {
                                            markTouched(project.copy(loras = project.loras.filterIndexed { i, _ -> i != idx }))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 5b: 二采与 Turbo 增强（选了 Turbo 加速工作流时展示）
            if (isTurbo && spec != null && turboKeys != null && groupConfig?.locked != true) {
                item {
                    var showTurbo by remember { mutableStateOf(true) }
                    val secondPassEnabled = extraText(turboKeys.skip, "false").toBooleanStrictOrNull() != true
                    val secondPassMp = extraText(turboKeys.mp, "0.7")
                    val secondPassSteps = extraText(turboKeys.steps, "3")
                    val rtxScale = extraText(turboKeys.rtx, "1.2")
                    val frameGen = extraText(turboKeys.frameGen, "1")

                    EditorCard(
                        title = stringResource(R.string.h3_second_pass_title),
                        subtitle = if (secondPassEnabled) {
                            stringResource(
                                R.string.h3_burst_second_pass_on,
                                secondPassMp, secondPassSteps.toIntOrNull() ?: 0, rtxScale
                            )
                        } else stringResource(R.string.h3_burst_second_pass_off, rtxScale),
                        trailing = {
                            TextButton(onClick = { showTurbo = !showTurbo }) {
                                Text(if (showTurbo) stringResource(R.string.h3_collapse) else stringResource(R.string.h3_expand))
                            }
                        }
                    ) {
                        if (showTurbo) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // 1. 二采总开关
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.h3_second_pass_label),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            stringResource(R.string.h3_burst_second_pass_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = secondPassEnabled,
                                        onCheckedChange = { checked ->
                                            setExtra(turboKeys.skip, (!checked).toString())
                                        }
                                    )
                                }

                                if (secondPassEnabled) {
                                    // 2. 二采像素量：与主屏同一套胶囊、同一套文案（单位交给标题与汇总行），
                                    // 末尾那一格是自定义，点开与主屏同一张数值弹窗。
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        H3ChipLabel(stringResource(R.string.h3_second_pass_mp))
                                        H3PanelChips(
                                            presets = listOf("0.5", "0.6", "0.7", "0.8"),
                                            value = secondPassMp,
                                            enabled = true,
                                            onPreset = { picked -> setExtra(turboKeys.mp, picked) },
                                            onCustom = {
                                                editText = secondPassMp
                                                editing = BurstNumberParam.SECOND_PASS_MP
                                            }
                                        )
                                    }

                                    // 3. 二采步数
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        H3ChipLabel(stringResource(R.string.h3_second_pass_steps))
                                        H3PanelChips(
                                            presets = listOf("3", "4", "5"),
                                            value = secondPassSteps,
                                            enabled = true,
                                            onPreset = { picked -> setExtra(turboKeys.steps, picked) },
                                            onCustom = {
                                                editText = secondPassSteps
                                                editing = BurstNumberParam.SECOND_PASS_STEPS
                                            }
                                        )
                                    }
                                }

                                // 4. RTX 超分倍率：只有这一项挂问号，讲功能本身，不做硬件告警。
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    H3ChipLabel(
                                        stringResource(R.string.h3_rtx_scale),
                                        onHelp = { showRtxHelp = true }
                                    )
                                    H3PanelChips(
                                        presets = listOf("1.0", "1.2", "1.5", "2.0"),
                                        value = rtxScale,
                                        enabled = true,
                                        onPreset = { picked -> setExtra(turboKeys.rtx, picked) },
                                        onCustom = {
                                            editText = rtxScale
                                            editing = BurstNumberParam.RTX_SCALE
                                        }
                                    )
                                }

                                // 5. 插帧倍数
                                if (turboKeys.frameGen.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        // 显卡要求跟标题同一行，与 H3 主屏一致。
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                stringResource(R.string.h3_interp_toggle),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                stringResource(R.string.h3_interp_gpu_note),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            listOf(
                                                "1" to stringResource(R.string.h3_interp_option_off),
                                                "2" to stringResource(R.string.h3_interp_option_2x),
                                                "3" to stringResource(R.string.h3_interp_option_3x)
                                            ).forEach { (optVal, optLabel) ->
                                                H3ParamChip(
                                                    text = optLabel,
                                                    selected = frameGen == optVal,
                                                    enabled = true,
                                                    modifier = Modifier.weight(1f)
                                                ) { setExtra(turboKeys.frameGen, optVal) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Card 6: 高级设置（采样参数整条链共用，双列网格排版）
            if (groupConfig?.locked != true) item {
                EditorCard(
                    title = stringResource(R.string.h3_section_advanced),
                    subtitle = stringResource(R.string.h3_burst_advanced_hint),
                    trailing = {
                        TextButton(onClick = { showAdvanced = !showAdvanced }) {
                            Text(if (showAdvanced) stringResource(R.string.h3_collapse) else stringResource(R.string.h3_expand))
                        }
                    }
                ) {
                    val turboKeysSet = remember(turboKeys, isTurbo) {
                        if (isTurbo && turboKeys != null) {
                            setOf(turboKeys.skip, turboKeys.mp, turboKeys.steps, turboKeys.rtx, turboKeys.frameGen).filter { it.isNotEmpty() }.toSet()
                        } else emptySet()
                    }
                    val visibleExtras = remember(spec, turboKeysSet) {
                        spec?.extras?.filter {
                            !it.hidden && !it.accel && it.input !in H3Seed.INPUTS && it.key !in turboKeysSet
                        }.orEmpty()
                    }
                    // 加速板：模板自己决定放几项（ErosMax 走稀疏注意力，旧 Turbo 走块缓存），
                    // 二采卡片已经占着的格子不再列一遍。
                    val accelExtras = remember(spec, turboKeysSet) {
                        spec?.extras?.filter { it.accel && !it.hidden && it.key !in turboKeysSet }.orEmpty()
                    }
                    if (!showAdvanced) {
                        Text(
                            text = stringResource(R.string.h3_extras_count, visibleExtras.size),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (spec == null) {
                        Text(
                            text = stringResource(R.string.h3_workflow_not_h3),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // 与主屏同一条说明：清单没到手时，本该下拉的格子会退成输入框。
                        if (models.nodeDefinitionsRevision == 0L &&
                            (visibleExtras.isNotEmpty() || accelExtras.isNotEmpty())
                        ) {
                            Text(
                                text = stringResource(R.string.h3_options_not_loaded),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        H3SettingGroup(stringResource(R.string.h3_group_model_files)) {
                            ExtraModelField(
                                label = stringResource(R.string.h3_clip_encoder),
                                ref = spec.clip,
                                value = { ref -> extraText(ref.key, ref.value) },
                                options = models.clips.ifEmpty { models.textEncoders },
                                onValueChange = { key, v -> setExtra(key, v) }
                            )
                            ExtraModelField(
                                label = stringResource(R.string.h3_video_vae),
                                ref = spec.videoVae,
                                value = { ref -> extraText(ref.key, ref.value) },
                                options = models.vaes,
                                onValueChange = { key, v -> setExtra(key, v) }
                            )
                            ExtraModelField(
                                label = stringResource(R.string.h3_audio_vae),
                                ref = spec.audioVae,
                                value = { ref -> extraText(ref.key, ref.value) },
                                options = models.vaes,
                                onValueChange = { key, v -> setExtra(key, v) }
                            )
                        }

                        if (spec.otherModels.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            H3SettingGroup(stringResource(R.string.h3_group_other_models)) {
                                Text(
                                    stringResource(R.string.h3_other_models_auto),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                spec.otherModels.forEach { ref ->
                                    val opts = remember(ref.key, models.nodeDefinitionsRevision) {
                                        ConnectionManager.nodeTypeRegistry
                                            .getOptionsForNodeInput(ref.nodeClass, ref.input)
                                            .ifEmpty {
                                                if (ref.input == "model_name") models.latentUpscaleModels
                                                else emptyList()
                                            }
                                    }
                                    Text(
                                        ref.nodeClass,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    ExtraModelField(
                                        label = stringResource(R.string.h3_field_other_model),
                                        ref = ref,
                                        value = { r -> extraText(r.key, r.value) },
                                        options = opts,
                                        onValueChange = { key, v -> setExtra(key, v) }
                                    )
                                }
                            }
                        }

                        if (accelExtras.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            H3SettingGroup(stringResource(R.string.h3_group_accel)) {
                                // 开关自己一行，其余两列。挤在网格里时长标签会和下拉框抢位置。
                                accelExtras.filter { it.isSwitch }.forEach { extra ->
                                    ExtraSwitchRow(extra, extraText(extra.key, extra.value.toString()), { k, v -> setExtra(k, v) })
                                    Spacer(Modifier.height(8.dp))
                                }
                                accelExtras.filterNot { it.isSwitch }.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        pair.forEach { extra ->
                                            val label = if (extra.labelRes != 0) stringResource(extra.labelRes) else extra.label
                                            val options = remember(extra.key, models.nodeDefinitionsRevision) {
                                                ConnectionManager.nodeTypeRegistry
                                                    .getInputDefinition(extra.nodeClass, extra.input)?.options.orEmpty()
                                                    .ifEmpty { H3OptionFallback.forInput(extra.input) }
                                            }
                                            val raw = extraText(extra.key, extra.value.toString())
                                            if (options.isNotEmpty()) {
                                                H3LabeledChoice(
                                                    label = label,
                                                    selectedValue = raw,
                                                    options = options,
                                                    onValueChange = { setExtra(extra.key, it) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            } else {
                                                H3LabeledTextBox(
                                                    label = label,
                                                    value = raw,
                                                    onValueChange = { text ->
                                                        setExtra(
                                                            extra.key,
                                                            if (isNumericValue(extra.value)) text.filter { c -> c.isDigit() || c == '.' || c == '-' }
                                                            else text
                                                        )
                                                    },
                                                    keyboardType = if (isNumericValue(extra.value)) KeyboardType.Number else KeyboardType.Text,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                                // 恢复默认＝把这一组在项目里存过的值删掉，提交时回落到模板自带值。
                                TextButton(
                                    onClick = {
                                        markTouched(project.copy(extras = project.extras - accelExtras.map { it.key }.toSet()))
                                        Toast.makeText(
                                            context, context.getString(R.string.h3_accel_reset_done), Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text(stringResource(R.string.h3_accel_reset), fontSize = 12.sp)
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        H3SettingGroup(stringResource(R.string.h3_group_sampling)) {
                            if (visibleExtras.isEmpty()) {
                                Text(
                                    stringResource(R.string.h3_no_scalar_params),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            visibleExtras.filter { it.isSwitch }.forEach { extra ->
                                ExtraSwitchRow(extra, extraText(extra.key, extra.value.toString()), { k, v -> setExtra(k, v) })
                                Spacer(Modifier.height(8.dp))
                            }
                            visibleExtras.filterNot { it.isSwitch }.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    pair.forEach { extra ->
                                        val label = if (extra.labelRes != 0) stringResource(extra.labelRes) else extra.label
                                         val options = remember(extra.key, models.nodeDefinitionsRevision) {
                                             ConnectionManager.nodeTypeRegistry
                                                 .getInputDefinition(extra.nodeClass, extra.input)?.options.orEmpty()
                                                 .ifEmpty { H3OptionFallback.forInput(extra.input) }
                                         }
                                        val raw = extraText(extra.key, extra.value.toString())
                                        if (options.isNotEmpty()) {
                                            H3LabeledChoice(
                                                label = label,
                                                selectedValue = raw,
                                                options = options,
                                                onValueChange = { setExtra(extra.key, it) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        } else {
                                            H3LabeledTextBox(
                                                label = label,
                                                value = raw,
                                                onValueChange = { text ->
                                                    setExtra(
                                                        extra.key,
                                                        if (isNumericValue(extra.value)) text.filter { c -> c.isDigit() || c == '.' || c == '-' }
                                                        else text
                                                    )
                                                },
                                                keyboardType = if (isNumericValue(extra.value)) KeyboardType.Number else KeyboardType.Text,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }

            // Card 6b: 恢复默认参数。收尾动作，放在参数区最后，不进高级设置里当又一项设置。
            if (groupConfig == null) item {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TextButton(onClick = { showRestoreDefaults = true }) {
                        Text(
                            stringResource(R.string.label_restore_workflow_defaults),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        stringResource(R.string.h3_burst_restore_defaults_hint),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Card 7: 提交前检查
            if (groupConfig == null) item {
                EditorCard(title = stringResource(R.string.h3_burst_preflight_title)) {
                    Text(
                        text = if (project.segments.isEmpty()) stringResource(R.string.h3_burst_preflight_empty)
                        else stringResource(R.string.h3_burst_preflight_ready, project.segments.size),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (project.id in submitting) return@Button
                            if (project.segments.isEmpty()) {
                                Toast.makeText(context, context.getString(R.string.h3_burst_need_segment), Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val missing = project.segments.filter { it.prompt.trim().isBlank() }
                            if (missing.isNotEmpty()) showPreflightPromptWarning = true
                            else onSubmitProject(project)
                        },
                        enabled = project.id !in submitting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.h3_burst_submit_task))
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // Dialog: 删除素材（仍被引用）
    assetToDelete?.let { asset ->
        val refsMessage = buildList {
            assetReferences?.positions?.forEach { add("P$it") }
            assetReferences?.segments?.forEach { add(it) }
        }.joinToString("、")
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_delete_asset_title),
            message = stringResource(R.string.h3_burst_delete_asset_msg_refs, refsMessage),
            confirmText = stringResource(R.string.h3_burst_unlink_and_delete),
            onConfirm = {
                if (store.isInheritedAsset(project, asset.id)) {
                    Toast.makeText(context, context.getString(R.string.h3_burst_err_inherited_asset), Toast.LENGTH_SHORT).show()
                } else {
                    publicSelected = -1
                    markTouched(
                        if (groupConfig != null) store.withoutAsset(project, asset.id)
                        else store.removeAsset(project, asset.id)
                    )
                }
                assetToDelete = null
                assetReferences = null
            },
            onDismiss = { assetToDelete = null; assetReferences = null },
            danger = true
        )
    }

    // Dialog: 删除分段
    segmentToDelete?.let { seg ->
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_delete_segment_title),
            message = stringResource(R.string.h3_burst_delete_segment_msg),
            confirmText = stringResource(R.string.h3_burst_delete),
            onConfirm = {
                markTouched(project.copy(segments = renumber(project.segments.filter { it.id != seg.id })))
                segmentToDelete = null
            },
            onDismiss = { segmentToDelete = null },
            danger = true
        )
    }

    // Dialog: 修改分段名称
    segmentToRename?.let { seg ->
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_rename_title),
            initialValue = seg.name,
            label = stringResource(R.string.h3_burst_segment_name_label),
            confirmText = stringResource(R.string.h3_burst_save),
            onConfirm = { newName ->
                updateSegment(seg.copy(name = newName))
                segmentToRename = null
            },
            onDismiss = { segmentToRename = null }
        )
    }

    // Dialog: 二采三项的自定义数值，与主屏同一张弹窗、同一条范围
    when (editing) {
        BurstNumberParam.SECOND_PASS_MP -> {
            val v = editText.toDoubleOrNull()
            H3NumberDialog(
                title = stringResource(R.string.h3_custom_second_pass_mp), unit = "MP",
                hint = stringResource(R.string.h3_hint_second_pass_mp),
                value = editText,
                valid = v != null && v >= 0.1 && v <= 8.0,
                onChange = { editText = it },
                onConfirm = {
                    turboKeys?.let { if (it.mp.isNotEmpty()) setExtra(it.mp, editText.trimEnd('.')) }
                    editing = null
                },
                onDismiss = { editing = null }
            )
        }
        BurstNumberParam.SECOND_PASS_STEPS -> {
            val v = editText.toIntOrNull()
            H3NumberDialog(
                title = stringResource(R.string.h3_custom_second_pass_steps), unit = stringResource(R.string.h3_unit_steps),
                hint = stringResource(R.string.h3_hint_second_pass_steps),
                value = editText,
                valid = v != null && v in 1..50,
                wholeNumbers = true,
                onChange = { editText = it },
                onConfirm = {
                    turboKeys?.let { if (it.steps.isNotEmpty()) setExtra(it.steps, editText.trimEnd('.')) }
                    editing = null
                },
                onDismiss = { editing = null }
            )
        }
        BurstNumberParam.RTX_SCALE -> {
            val v = editText.toDoubleOrNull()
            H3NumberDialog(
                title = stringResource(R.string.h3_custom_rtx_scale), unit = stringResource(R.string.h3_unit_times),
                hint = stringResource(R.string.h3_hint_rtx_scale),
                value = editText,
                valid = v != null && v >= 1.0 && v <= 4.0,
                onChange = { editText = it },
                onConfirm = {
                    turboKeys?.let { if (it.rtx.isNotEmpty()) setExtra(it.rtx, editText.trimEnd('.')) }
                    editing = null
                },
                onDismiss = { editing = null }
            )
        }
        null -> Unit
    }

    // Dialog: 超分倍率是做什么的（只讲功能，与主屏同一份文案）
    if (showRtxHelp) {
        H3ParamHelpDialog(
            title = stringResource(R.string.h3_rtx_scale),
            lines = listOf(
                stringResource(R.string.h3_rtx_help_what),
                stringResource(R.string.h3_rtx_help_where),
                stringResource(R.string.h3_rtx_help_how),
                stringResource(R.string.h3_rtx_help_quality),
                stringResource(R.string.h3_rtx_help_gpu)
            ),
            onDismiss = { showRtxHelp = false }
        )
    }

    // Dialog: 恢复默认参数
    if (showRestoreDefaults) {
        BurstConfirmDialog(
            title = stringResource(R.string.label_restore_workflow_defaults),
            message = stringResource(R.string.h3_burst_restore_defaults_confirm),
            confirmText = stringResource(R.string.button_restore),
            onConfirm = {
                markTouched(BurstProjectDefaults.restore(project, spec))
                showRestoreDefaults = false
                Toast.makeText(
                    context, context.getString(R.string.msg_restore_workflow_defaults_done), Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showRestoreDefaults = false }
        )
    }

    // Dialog: 提示词未填警告
    if (showPreflightPromptWarning) {
        val missingCount = project.segments.count { it.prompt.trim().isBlank() }
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_missing_prompt_title),
            message = stringResource(R.string.h3_burst_missing_prompt_msg, missingCount),
            confirmText = stringResource(R.string.h3_burst_confirm_submit_anyway),
            onConfirm = {
                showPreflightPromptWarning = false
                onSubmitProject(project)
            },
            onDismiss = { showPreflightPromptWarning = false }
        )
    }

    // Dialog: 批量应用素材
    if (showBatchModal) {
        var batchSelectedAssetIds by remember { mutableStateOf<Set<String>>(emptySet()) }
        var batchTargetSegmentIds by remember { mutableStateOf<Set<String>>(project.segments.map { it.id }.toSet()) }

        AlertDialog(
            onDismissRequest = { showBatchModal = false },
            title = { Text(stringResource(R.string.h3_burst_batch_apply_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.h3_burst_select_segments),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                batchTargetSegmentIds = if (batchTargetSegmentIds.size == project.segments.size) {
                                    emptySet()
                                } else {
                                    project.segments.map { it.id }.toSet()
                                }
                            }
                        ) {
                            Text(
                                if (batchTargetSegmentIds.size == project.segments.size) stringResource(R.string.h3_burst_deselect_all)
                                else stringResource(R.string.h3_burst_select_all)
                            )
                        }
                    }
                    project.segments.forEachIndexed { i, seg ->
                        val isChecked = batchTargetSegmentIds.contains(seg.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    batchTargetSegmentIds = if (isChecked) batchTargetSegmentIds - seg.id
                                    else batchTargetSegmentIds + seg.id
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { check ->
                                    batchTargetSegmentIds = if (check) batchTargetSegmentIds + seg.id
                                    else batchTargetSegmentIds - seg.id
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = seg.name.takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.h3_burst_segment_default_name, i + 1),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(thickness = 0.5.dp)
                    Spacer(Modifier.height(8.dp))

                    Text(
                        text = stringResource(R.string.h3_burst_public_pick_hint),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    project.publicAssetIds.mapNotNull { assetOf(it) }.forEach { a ->
                        val isChecked = batchSelectedAssetIds.contains(a.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    batchSelectedAssetIds = if (isChecked) batchSelectedAssetIds - a.id
                                    else batchSelectedAssetIds + a.id
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { check ->
                                    batchSelectedAssetIds = if (check) batchSelectedAssetIds + a.id
                                    else batchSelectedAssetIds - a.id
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(a.fileName, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        markTouched(store.batchApplyAssets(project, batchTargetSegmentIds, batchSelectedAssetIds))
                        showBatchModal = false
                        Toast.makeText(
                            context,
                            context.getString(R.string.h3_burst_batch_applied, batchTargetSegmentIds.size),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    enabled = batchSelectedAssetIds.isNotEmpty() && batchTargetSegmentIds.isNotEmpty()
                ) {
                    Text(stringResource(R.string.h3_burst_batch_apply_btn))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showBatchModal = false }) {
                    Text(stringResource(R.string.h3_cancel))
                }
            }
        )
    }

}

/** 素材引用摘要，只用于删除确认里那句话。 */
private data class AssetRefs(val positions: List<Int>, val segments: List<String>)

internal fun renumber(segments: List<BurstSegment>): List<BurstSegment> =
    // 序号只是显示位置，名字是用户自己起的：重排或删一段时保留原有自定义名称。
    segments

private fun isNumericValue(value: Any): Boolean =
    value is Number || (value as? String)?.toDoubleOrNull() != null

/**
 * 项目里存的开关值按字符串走，没存过就回落到模板自带值。
 * 与主屏同一套整行样式，两边开关不能长成两副样子。
 */
@Composable
private fun ExtraSwitchRow(
    extra: H3Plan.Extra,
    raw: String,
    setExtra: (String, String) -> Unit
) {
    H3SwitchRow(
        label = if (extra.labelRes != 0) stringResource(extra.labelRes) else extra.label,
        checked = raw.toBooleanStrictOrNull() ?: (extra.value as? Boolean ?: false),
        onCheckedChange = { setExtra(extra.key, it.toString()) },
        hint = extra.hintRes.takeIf { it != 0 }?.let { stringResource(it) }
    )
}

@Composable
private fun LoraRow(
    lora: BurstLoRA,
    options: List<String>,
    onChange: (BurstLoRA) -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f)) {
                if (options.isEmpty()) {
                    H3TextBox(
                        value = lora.modelName,
                        onValueChange = { onChange(lora.copy(modelName = it)) },
                        placeholder = stringResource(R.string.h3_burst_lora_name_hint),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    H3ChoiceField(
                        label = stringResource(R.string.h3_lora_file),
                        selectedValue = lora.modelName,
                        options = options,
                        onValueChange = { onChange(lora.copy(modelName = it)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            var weightText by remember(lora.id) {
                mutableStateOf(sh.hnet.comfychair.util.LoraWeightInput.format(lora.weight.toDouble()))
            }
            var weightFocused by remember(lora.id) { mutableStateOf(false) }
            LaunchedEffect(lora.weight, weightFocused) {
                if (!weightFocused) {
                    weightText = sh.hnet.comfychair.util.LoraWeightInput.format(lora.weight.toDouble())
                }
            }
            H3TextBox(
                value = weightText,
                onValueChange = { raw ->
                    val filtered = sh.hnet.comfychair.util.LoraWeightInput.filter(raw)
                    weightText = filtered
                    sh.hnet.comfychair.util.LoraWeightInput.parse(filtered, 0.0, 2.0)?.let { v ->
                        onChange(lora.copy(weight = v.toFloat()))
                    }
                },
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier
                    .width(72.dp)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            weightFocused = true
                        } else if (weightFocused) {
                            weightFocused = false
                            val parsed = sh.hnet.comfychair.util.LoraWeightInput.parse(weightText, 0.0, 2.0)
                            if (parsed != null) {
                                onChange(lora.copy(weight = parsed.toFloat()))
                                weightText = sh.hnet.comfychair.util.LoraWeightInput.format(parsed)
                            } else {
                                weightText = sh.hnet.comfychair.util.LoraWeightInput.format(lora.weight.toDouble())
                            }
                        }
                    }
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.h3_remove),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (lora.modelName.isNotBlank()) {
            LoraTriggerField(
                name = lora.modelName,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun ExtraModelField(
    label: String,
    ref: H3Plan.ModelRef?,
    value: (H3Plan.ModelRef) -> String,
    options: List<String>,
    onValueChange: (String, String) -> Unit
) {
    if (ref == null) return
    H3LabeledChoice(
        label = label,
        selectedValue = value(ref),
        options = options,
        onValueChange = { onValueChange(ref.key, it) },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun EmptyHint(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 编辑器的统一卡片：标题 + 副标题 + 可选右上按钮。 */
@Composable
private fun EditorCard(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) Text(
                        subtitle,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                trailing?.invoke()
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
            } else null
        }
    }.getOrNull()

/** 素材最长边与重编码上限：一张 8000px 的扫描件不该把内存和盘都吃掉。 */
private const val ASSET_MAX_EDGE = 2048
private const val ASSET_MAX_OUTPUT_BYTES = 6L * 1024 * 1024

/** 抄一份原文的上限；比这还大就不该当参考图用。 */
private const val ASSET_MAX_SOURCE_BYTES = 64L * 1024 * 1024

/** 原文超过上限：这和「打不开」是两回事，换一张小的就能解决。 */
private class SourceTooLarge : Exception()

/**
 * 把选中的地址先抄成本地一份临时文件。
 *
 * 相册给的是本地文件，文件管理器却可能给云盘占位、已经移动的条目，这类地址经常拿不到数据流。
 * 以前直接开流，流为空就报「打不开这个文件」，用户连换一张的办法都没有。现在依次试三条路：
 * 直接开流、按文件描述符开、file 地址直接读；三条都走不通才算打不开。
 */
private fun copySource(
    context: android.content.Context,
    uri: Uri,
    dest: File,
    maxBytes: Long = ASSET_MAX_SOURCE_BYTES
) {
    val resolver = context.contentResolver
    val openers = listOf<() -> InputStream?>(
        { runCatching { resolver.openInputStream(uri) }.getOrNull() },
        {
            runCatching {
                resolver.openFileDescriptor(uri, "r")?.let { FileInputStream(it.fileDescriptor) }
            }.getOrNull()
        },
        {
            uri.path?.takeIf { uri.scheme == "file" }?.let { path ->
                runCatching { FileInputStream(File(path)) }.getOrNull()
            }
        }
    )
    for (open in openers) {
        val input = open() ?: continue
        try {
            input.use { source ->
                FileOutputStream(dest).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw SourceTooLarge()
                        out.write(buffer, 0, read)
                    }
                }
            }
            if (dest.length() > 0L) return
        } catch (tooLarge: SourceTooLarge) {
            dest.delete()
            throw IllegalArgumentException(context.getString(R.string.h3_burst_err_too_big))
        } catch (ignored: Exception) {
            // 这条走不通就换下一条，三条都走不通才报打不开。
        }
        dest.delete()
    }
    dest.delete()
    throw IllegalArgumentException(context.getString(R.string.h3_burst_err_open_file))
}

/**
 * 选中的图先抄到本地、再解码确认，最后缩到上限内重编码写过盘。
 *
 * 相册里什么都可能是：截断的图、改名的视频、上亿像素的拼接稿。以前一律原样当 .png 抄进
 * 素材目录，坏图要到提交时才炸，而且炸在服务器那一侧，屏幕上只看到一句不相干的拒绝。
 * 现在先落地、再量尺寸、再解码、再按上限缩放，先写临时文件再改名：中途失败不会留下半个文件。
 */
internal fun importAsset(
    context: android.content.Context,
    uri: Uri,
    ordinal: Int,
    /**
     * 面板交回来的素材自带名字：服务器素材是 input 里的文件名，图库条目是生成文件的文件名。
     * 这类地址是临时文件（或根本没有名字可查），displayName 读不出真名，用它兜底。
     */
    preferredName: String? = null
): Result<BurstAsset> =
    runCatching {
        val id = UUID.randomUUID().toString()
        val dir = File(context.filesDir, "burst_assets").apply { mkdirs() }

        // 原始地址只碰这一次：之后量尺寸、解码都读这份副本，失败也只影响副本。
        val source = File(dir, "asset_${id.take(8)}.src")
        try {
            copySource(context, uri, source)

            // 只读文件头拿尺寸：这一步不解码像素，坏文件在这里就露出来。
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IllegalArgumentException(context.getString(R.string.h3_burst_err_not_image))
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, ASSET_MAX_EDGE)
            }
            val decoded = BitmapFactory.decodeFile(source.absolutePath, options)
                ?: throw IllegalArgumentException(context.getString(R.string.h3_burst_err_decode))

            val scaled = scaleWithin(decoded, ASSET_MAX_EDGE)
            val alpha = scaled.hasAlpha()
            val format = if (alpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val temp = File(dir, "asset_${id.take(8)}.tmp")
            val written = try {
                FileOutputStream(temp).use { scaled.compress(format, 95, it) }
            } finally {
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()
            }
            if (!written || temp.length() == 0L) {
                temp.delete()
                throw IllegalArgumentException(context.getString(R.string.h3_burst_err_write))
            }
            if (temp.length() > ASSET_MAX_OUTPUT_BYTES) {
                temp.delete()
                throw IllegalArgumentException(context.getString(R.string.h3_burst_err_too_big))
            }

            val dest = File(dir, "asset_${id.take(8)}.${if (alpha) "png" else "jpg"}")
            if (!temp.renameTo(dest)) {
                temp.delete()
                throw IllegalArgumentException(context.getString(R.string.h3_burst_err_no_space))
            }

            val display = preferredName?.takeIf { it.isNotBlank() }
                ?: displayName(context, uri)
                ?: context.getString(R.string.h3_burst_asset_fallback, ordinal)
            BurstAsset(id = id, localUri = dest.absolutePath, fileName = display)
        } finally {
            source.delete()
        }
    }

/**
 * 选中的音频原样抄进素材目录。
 *
 * 与图片不同，这里不解码也不重编码：音频要被服务器那边按原样当参考，转一道码反而改掉了
 * 用户挑的那个音色。长度只在读得出来时记下，读不出来照样收 —— 界面上少一个秒数而已。
 */
internal fun importAudio(context: android.content.Context, uri: Uri): Result<BurstAudio> =
    runCatching {
        val id = UUID.randomUUID().toString()
        val dir = File(context.filesDir, "burst_assets").apply { mkdirs() }
        val display = displayName(context, uri)
        // 扩展名决定服务器那边怎么解，所以先认扩展名，认不出就按 m4a。
        val ext = display?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it.length in 2..5 && it.all { c -> c.isLetterOrDigit() } }
            ?: "m4a"
        val temp = File(dir, "audio_${id.take(8)}.src")
        try {
            copySource(context, uri, temp, MAX_AUDIO_BYTES)
            if (temp.length() <= 0L) {
                throw IllegalArgumentException(context.getString(R.string.h3_burst_err_open_file))
            }
            val dest = File(dir, "audio_${id.take(8)}.$ext")
            if (!temp.renameTo(dest)) {
                throw IllegalArgumentException(context.getString(R.string.h3_burst_err_no_space))
            }
            BurstAudio(
                id = id,
                localUri = dest.absolutePath,
                fileName = display?.takeIf { it.isNotBlank() } ?: dest.name,
                durationSeconds = readAudioSeconds(dest)
            )
        } finally {
            temp.delete()
        }
    }

/** 读音频真实长度（秒）；读不出来返回 0，界面显示「长度未知」。 */
private fun readAudioSeconds(file: File): Double = runCatching {
    val retriever = android.media.MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        val ms = retriever
            .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        ms / 1000.0
    } finally {
        runCatching { retriever.release() }
    }
}.getOrDefault(0.0)

/** 解码时就地降采样，避免把整张巨图读进内存再说。 */
private fun sampleFor(width: Int, height: Int, maxEdge: Int): Int {
    var sample = 1
    var w = width
    var h = height
    while (w / 2 >= maxEdge || h / 2 >= maxEdge) {
        w /= 2
        h /= 2
        sample *= 2
    }
    return sample
}

/** 降采样后仍可能偏大，再等比缩一次；已经够小就原样返回，调用方靠引用比较决定回收谁。 */
private fun scaleWithin(bitmap: Bitmap, maxEdge: Int): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxEdge) return bitmap
    val ratio = maxEdge.toFloat() / longest
    val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, w, h, true)
}

internal fun saveTailPng(context: android.content.Context, png: ByteArray, segmentId: String): BurstAsset {
    val id = UUID.randomUUID().toString()
    val fileName = "tail_${segmentId.take(6)}_${id.take(6)}.png"
    val dir = File(context.filesDir, "burst_assets").apply { mkdirs() }
    val dest = File(dir, fileName)
    dest.writeBytes(png)
    return BurstAsset(id = id, localUri = dest.absolutePath, fileName = context.getString(R.string.h3_burst_tail_file_name, id.take(4)) + ".png")
}

/**
 * 一个分段：折叠时只报摘要，展开后只剩真正按段不同的东西。
 *
 * 参考素材那一块与公共素材同一套网格：跟随公共素材时，前面的格子就是公共素材，
 * 动任意一格即脱离（开关自己关掉，当前内容就地留下）。
 */
/**
 * 连拍参考音频折叠条组件：完全复刻 H3 主屏「音频参考（可选）」视觉与交互规范。
 *
 * 顶栏：左侧「音频参考（可选）」，右侧「未选 ▾」或「已选 N / Max ▾」，整行可点击展开/收起。
 * 展开后：
 * - 列表条目：A1 / A2 标号 + 文件名 + 时长 + 替换按钮 + 移除按钮
 * - 添加按钮：未达上限时显示「添加第 N 段音频」全宽外边框按钮
 * - 说明文字：音频只给音色不带台词，长度不参与分段时长也不裁
 */
@Composable
private fun BurstAudioSection(
    audios: List<BurstAudio>,
    max: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onReplace: (String) -> Unit,
    onRemove: (String) -> Unit,
    badgeText: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.h3_audio_ref),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
            badgeText?.let { badge ->
                Spacer(Modifier.width(6.dp))
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (audios.isEmpty()) {
                    stringResource(R.string.h3_not_selected_short)
                } else {
                    stringResource(R.string.h3_burst_audio_count, audios.size, max)
                },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                color = if (audios.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary
            )
            Text(
                text = if (expanded) "  \u25be" else "  \u25b8",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.h3_burst_audio_help),
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 15.sp
            )
            Spacer(Modifier.height(6.dp))

            audios.forEachIndexed { index, audio ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "A${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = audio.fileName.ifBlank { "audio_${audio.id.take(4)}" },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    val label = audio.lengthLabel()
                    if (label.isNotBlank()) {
                        Text(
                            text = " · $label",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { onReplace(audio.id) }) {
                        Text(stringResource(R.string.h3_replace), style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { onRemove(audio.id) }) {
                        Text(stringResource(R.string.h3_remove), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (audios.size < max) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onAdd,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.h3_add_audio_n, audios.size + 1),
                        maxLines = 1,
                        softWrap = false,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

/**
 * 以前的卡片列表，保留作为兼容接口或简短列表展示。
 */
@Composable
private fun BurstAudioList(
    audios: List<BurstAudio>,
    onRemove: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        audios.forEachIndexed { index, audio ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${index + 1}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = audio.fileName.ifBlank { stringResource(R.string.h3_burst_audio_title) },
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = audio.lengthLabel()
                                .ifBlank { stringResource(R.string.h3_burst_audio_length_unknown) },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onRemove(audio.id) }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.h3_burst_delete),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentCard(
    segment: BurstSegment,
    index: Int,
    total: Int,
    displayNumber: Int = index + 1,
    canAttachPrevious: Boolean = false,
    isOpen: Boolean,
    selectedCell: Int,
    publicAssets: List<BurstAsset>,
    assetOf: (String?) -> BurstAsset?,
    publicAudios: List<BurstAudio>,
    audioOf: (String?) -> BurstAudio?,
    audioLimit: Int,
    onAddAudio: () -> Unit,
    onRemoveAudio: (String) -> Unit,
    loraOptions: List<String>,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleOpen: () -> Unit,
    onSelectCell: (Int) -> Unit,
    onRename: () -> Unit,
    onUpdate: (BurstSegment) -> Unit,
    /** 只改最新状态里本段的手动尾帧引用；异步抽帧回来时避免用旧分段整段覆盖。 */
    onSetManualVideo: (String?) -> Unit,
    onAddAsset: (BurstAsset) -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onAddRef: () -> Unit,
    onPickReplace: (Int) -> Unit,
    onMutateCells: ((MutableList<String>) -> Unit) -> Unit,
    onToggleFollow: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDeclareHelp by remember { mutableStateOf(false) }
    val tailAllowed = index > 0 || canAttachPrevious
    val isAutoTail = tailAllowed && segment.continuationMode == ContinuationMode.AUTO_TAIL
    val manualTailAsset = if (tailAllowed && segment.continuationMode == ContinuationMode.MANUAL_VIDEO) {
        segment.manualVideoUri?.let { assetOf(it) }
    } else null
    val tail = isAutoTail || manualTailAsset != null

    val publicIds = publicAssets.map { it.id }
    val own = segment.ownAssetIds.filter { assetOf(it) != null }
    val visible = if (segment.usePublicAssets) (publicIds + own).distinct() else own
    val cap = if (tail) MAX_REFS - 1 else MAX_REFS

    // 素材图放大看：本段真正会带上的那几张，按提交顺序翻页；缺文件的那几张跳过。
    val mediaViewer = LocalMediaViewer.current
    fun openViewer(atId: String?) {
        val pairs = visible.mapNotNull { id ->
            val asset = assetOf(id) ?: return@mapNotNull null
            if (asset.localUri.isBlank()) return@mapNotNull null
            id to h3LocalAssetItem(asset.localUri, asset.fileName)
        }
        if (pairs.isEmpty()) return
        val start = pairs.indexOfFirst { it.first == atId }.coerceAtLeast(0)
        mediaViewer.openGallery(pairs.map { it.second }, start, readOnly = true) {}
    }

    val cells = buildList {
        visible.forEachIndexed { i, id ->
            val asset = assetOf(id)
            add(
                BurstRefCell(
                    assetId = id,
                    number = i + 1,
                    fileName = asset?.fileName.orEmpty(),
                    localPath = asset?.localUri.orEmpty(),
                    locked = segment.usePublicAssets && id in publicIds
                )
            )
        }
        if (isAutoTail) {
            add(BurstRefCell(number = visible.size + 1, isTail = true))
        } else if (manualTailAsset != null) {
            add(
                BurstRefCell(
                    assetId = manualTailAsset.id,
                    number = visible.size + 1,
                    fileName = manualTailAsset.fileName,
                    localPath = manualTailAsset.localUri,
                    locked = true
                )
            )
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleOpen() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = BurstNumbering.format(displayNumber),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    val customName = segment.name.takeIf { it.isNotBlank() }
                    Text(
                        text = customName ?: stringResource(
                            R.string.h3_burst_segment_global,
                            BurstNumbering.format(displayNumber)
                        ),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onRename, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.h3_burst_rename),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Icon(
                    imageVector = if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 34.dp).clickable { onToggleOpen() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${segment.durationSeconds}s · " +
                        stringResource(R.string.h3_burst_seg_refs_n, visible.size) +
                        " · ${segment.loras.size} LoRA",
                    modifier = Modifier.weight(1f),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PromptCount(segment.prompt, Modifier.padding(start = 4.dp))
            }

            AnimatedVisibility(visible = isOpen) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    // The same field the H3 workbench uses: fixed height, clear with undo,
                    // and a full-screen editor for the long ones.
                    PromptBox(
                        text = segment.prompt,
                        onTextChange = { onUpdate(segment.copy(prompt = it)) },
                        placeholder = stringResource(R.string.h3_burst_segment_prompt_hint),
                        fullscreenTitle = stringResource(R.string.h3_burst_segment_prompt_label),
                        undoKey = "burst:${segment.id}"
                    )

                    Spacer(Modifier.height(8.dp))

                    if (index == 0 && !canAttachPrevious) {
                        BurstDurationBox(
                            seconds = segment.durationSeconds,
                            label = stringResource(R.string.h3_burst_duration_short),
                            modifier = Modifier.width(120.dp),
                            onCommit = { onUpdate(segment.copy(durationSeconds = it)) }
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val transitionOptions = listOf(
                                stringResource(R.string.h3_burst_transition_auto_tail),
                                stringResource(R.string.h3_burst_transition_none),
                                stringResource(R.string.h3_burst_transition_manual_video)
                            )
                            // 选项名只管短，展开时才用一行小字说清各自接的是什么。
                            val transitionNotes = mapOf(
                                transitionOptions[0] to stringResource(
                                    if (index == 0) R.string.h3_burst_transition_prev_project_note
                                    else R.string.h3_burst_transition_auto_tail_note
                                ),
                                transitionOptions[1] to stringResource(R.string.h3_burst_transition_none_note),
                                transitionOptions[2] to stringResource(R.string.h3_burst_transition_manual_video_note)
                            )
                            val transitionLabel = when (segment.continuationMode) {
                                ContinuationMode.AUTO_TAIL -> transitionOptions[0]
                                ContinuationMode.NO_TAIL -> transitionOptions[1]
                                ContinuationMode.MANUAL_VIDEO -> transitionOptions[2]
                            }
                            // 开关跟着「衔接方式」走：这一段到底会不会代写，就在选衔接方式的同一行给答案。
                            val namesWithTail = visible.map { assetOf(it)?.fileName.orEmpty() } +
                                BurstChainPlan.TAIL_PLACEHOLDER
                            val declareState = BurstChainPlan.declarationState(segment, index, namesWithTail)
                            val switchUsable = declareState == DeclarationState.OFF ||
                                declareState == DeclarationState.WRITES
                            // 标签一行、控件一行，两行之间只留 2dp。
                            // 开关本身带 Material 的 48dp 最小触控尺寸，直接放进标签行会把行高撑到 48dp、
                            // 标签被压在正中，看着就跟下面的框隔了老远；这里把它的布局高度收到 22dp
                            // （开关视觉约 22dp 高，正好装得下），标签才贴得住下面的输入框。
                            val declareLabelWidth = 76.dp
                            val labelRowHeight = 22.dp
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.h3_burst_duration_short),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(92.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.h3_burst_transition_label),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = stringResource(R.string.h3_burst_declare_short),
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    maxLines = 2,
                                    color = if (switchUsable) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.width(declareLabelWidth)
                                )
                                Box(
                                    modifier = Modifier.height(labelRowHeight),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Switch(
                                        checked = segment.declarationAuto,
                                        onCheckedChange = { want ->
                                            // 打开前再核一遍：稿子可能刚粘进来，界面还没跟上。
                                            val now = BurstChainPlan.declarationState(segment, index, namesWithTail)
                                            if (!want || now != DeclarationState.ALREADY) {
                                                onUpdate(segment.copy(declarationAuto = want))
                                            }
                                        },
                                        enabled = switchUsable,
                                        modifier = Modifier
                                            .scale(0.68f)
                                            .wrapContentSize(align = Alignment.Center, unbounded = true)
                                    )
                                }
                                IconButton(
                                    onClick = { showDeclareHelp = true },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.HelpOutline,
                                        contentDescription = stringResource(R.string.h3_burst_declare_title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BurstDurationBox(
                                    seconds = segment.durationSeconds,
                                    label = stringResource(R.string.h3_burst_duration_short),
                                    modifier = Modifier.width(92.dp),
                                    showLabel = false,
                                    onCommit = { onUpdate(segment.copy(durationSeconds = it)) }
                                )
                                Spacer(Modifier.width(8.dp))
                                H3ChoiceField(
                                    label = stringResource(R.string.h3_burst_transition_label),
                                    selectedValue = transitionLabel,
                                    options = transitionOptions,
                                    notes = transitionNotes,
                                    onValueChange = { picked ->
                                        when (picked) {
                                            transitionOptions[0] -> onUpdate(segment.copy(continuationMode = ContinuationMode.AUTO_TAIL))
                                            transitionOptions[1] -> onUpdate(segment.copy(continuationMode = ContinuationMode.NO_TAIL))
                                            else -> onUpdate(segment.copy(continuationMode = ContinuationMode.MANUAL_VIDEO))
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            // 只在开关点不动时说一句为什么；能点的时候不占地方。
                            // 说明跟在「衔接方式」那一列底下（缩进 92+8），不横跨整行。
                            val reason = when (declareState) {
                                DeclarationState.ALREADY -> stringResource(R.string.h3_burst_declare_already)
                                DeclarationState.FIRST -> stringResource(
                                    if (index == 0 && canAttachPrevious) R.string.h3_burst_declare_first_external
                                    else R.string.h3_burst_declare_first
                                )
                                DeclarationState.TAIL_ONLY -> stringResource(R.string.h3_burst_declare_tail_only)
                                DeclarationState.NOT_AUTO -> stringResource(R.string.h3_burst_declare_not_auto)
                                else -> null
                            }
                            if (reason != null) {
                                Spacer(Modifier.height(2.dp))
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(Modifier.width(100.dp))
                                    Text(
                                        text = reason,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // 问号就是这个开关的说明书：先摆原句，再说中文意思和落点，省得用户自己去猜写了什么。
                    if (showDeclareHelp) {
                        val helpTail = visible.size + 1
                        AlertDialog(
                            onDismissRequest = { showDeclareHelp = false },
                            title = { Text(stringResource(R.string.h3_burst_declare_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        stringResource(R.string.h3_declare_help_lead),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        stringResource(R.string.h3_declare_help_en),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(H3Continuation.declaration(helpTail), style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        stringResource(R.string.h3_declare_help_meaning),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        stringResource(R.string.h3_declare_help_zh),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(H3Continuation.freeformLine(helpTail, true), style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        stringResource(R.string.h3_declare_help_where),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showDeclareHelp = false }) {
                                    Text(stringResource(R.string.h3_got_it))
                                }
                            }
                        )
                    }

                    if (index > 0 && segment.continuationMode == ContinuationMode.MANUAL_VIDEO) {
                        Spacer(Modifier.height(10.dp))
                        var extracting by remember { mutableStateOf(false) }

                        val videoPicker = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.GetContent()
                        ) { uri: Uri? ->
                            if (uri == null) return@rememberLauncherForActivityResult
                            extracting = true
                            scope.launch {
                                val png = withContext(Dispatchers.IO) { H3Frame.lastFramePng(context, uri) }
                                extracting = false
                                if (png != null) {
                                    val asset = withContext(Dispatchers.IO) { saveTailPng(context, png, segment.id) }
                                    onAddAsset(asset)
                                    onSetManualVideo(asset.id)
                                    Toast.makeText(context, context.getString(R.string.h3_burst_tail_extracted), Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, context.getString(R.string.h3_burst_tail_extract_failed), Toast.LENGTH_SHORT).show()
                                }
                            }
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                            tonalElevation = 1.dp
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.h3_burst_manual_tail_title),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (manualTailAsset != null) {
                                        TextButton(
                                            onClick = { videoPicker.launch("video/*") },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(stringResource(R.string.h3_burst_reupload_video), fontSize = 12.sp)
                                        }
                                        TextButton(
                                            onClick = { onSetManualVideo(null) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(
                                                stringResource(R.string.h3_burst_clear_video),
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(6.dp))

                                when {
                                    extracting -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                            Text(
                                                stringResource(R.string.h3_burst_extracting_tail),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    manualTailAsset != null -> {
                                        val thumbBitmap = remember(manualTailAsset.localUri) {
                                            decodeBurstThumbnail(manualTailAsset.localUri, 256)?.asImageBitmap()
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (thumbBitmap != null) {
                                                Image(
                                                    bitmap = thumbBitmap,
                                                    contentDescription = null,
                                                    modifier = Modifier
                                                        .size(52.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentScale = ContentScale.Crop
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .size(52.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    stringResource(R.string.h3_burst_tail_extracted),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    manualTailAsset.fileName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        OutlinedButton(
                                            onClick = { videoPicker.launch("video/*") },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(stringResource(R.string.h3_burst_upload_prev_video), fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.h3_burst_seg_refs_title),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(R.string.h3_burst_use_public),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = segment.usePublicAssets,
                            onCheckedChange = onToggleFollow
                        )
                    }
                    Text(
                        text = stringResource(R.string.h3_burst_seg_refs_help),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!segment.usePublicAssets) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.h3_burst_detached_hint),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(onClick = { onToggleFollow(true) }) {
                                Text(stringResource(R.string.h3_burst_follow_again), fontSize = 11.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    BurstRefGrid(
                        cells = cells,
                        selectedIndex = selectedCell,
                        canAdd = visible.size < cap,
                        onSelect = { if (it < visible.size) onSelectCell(it) },
                        onAdd = onAddRef,
                        // 尾帧格不算在这一组的翻页里：它是上一段接过来的，不是本段自己的素材。
                        onView = { index -> openViewer(visible.getOrNull(index)) }
                    )
                    // 一张图都没有的段不再被拦，直接按提示词生成；说一句免得以为漏配了。
                    if (visible.isEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.h3_burst_seg_text_only),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (selectedCell in visible.indices) {
                        Spacer(Modifier.height(8.dp))
                        BurstRefActionRow(
                            actions = listOf(
                                stringResource(R.string.h3_view_asset_short) to {
                                    openViewer(visible.getOrNull(selectedCell))
                                },
                                stringResource(R.string.h3_burst_prepend) to if (selectedCell > 0) {
                                    {
                                        onMutateCells { list ->
                                            java.util.Collections.swap(list, selectedCell, selectedCell - 1)
                                        }
                                        onSelectCell(selectedCell - 1)
                                    }
                                } else null,
                                stringResource(R.string.h3_burst_append) to if (selectedCell < visible.size - 1) {
                                    {
                                        onMutateCells { list ->
                                            java.util.Collections.swap(list, selectedCell, selectedCell + 1)
                                        }
                                        onSelectCell(selectedCell + 1)
                                    }
                                } else null,
                                stringResource(R.string.h3_burst_replace) to {
                                    onPickReplace(selectedCell)
                                },
                                stringResource(R.string.h3_remove) to {
                                    onMutateCells { list -> if (selectedCell in list.indices) list.removeAt(selectedCell) }
                                    onSelectCell(-1)
                                }
                            )
                        )
                    }

                    if (audioLimit > 0) {
                        Spacer(Modifier.height(14.dp))

                        val isCustomAudio = !segment.usePublicAudios || segment.ownAudioIds.isNotEmpty()
                        val visibleAudios = if (isCustomAudio) {
                            segment.ownAudioIds.mapNotNull { audioOf(it) }
                        } else {
                            publicAudios
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.h3_burst_seg_audio_title),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (isCustomAudio) {
                                TextButton(
                                    onClick = {
                                        onUpdate(segment.copy(usePublicAudios = true, ownAudioIds = emptyList()))
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.h3_burst_seg_audio_restore),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))

                        var segAudioExpanded by remember { mutableStateOf(false) }
                        BurstAudioSection(
                            audios = visibleAudios,
                            max = audioLimit,
                            expanded = segAudioExpanded,
                            badgeText = if (isCustomAudio) {
                                stringResource(R.string.h3_burst_seg_audio_custom)
                            } else if (publicAudios.isNotEmpty()) {
                                stringResource(R.string.h3_burst_seg_audio_inherited)
                            } else null,
                            onToggle = { segAudioExpanded = !segAudioExpanded },
                            onAdd = {
                                if (!isCustomAudio) {
                                    // 动了音频直接转为本段独立音频
                                    onUpdate(segment.copy(usePublicAudios = false, ownAudioIds = publicAudios.map { it.id }))
                                }
                                onAddAudio()
                            },
                            onReplace = { oldId ->
                                if (!isCustomAudio) {
                                    onUpdate(segment.copy(usePublicAudios = false, ownAudioIds = publicAudios.map { it.id } - oldId))
                                } else {
                                    onRemoveAudio(oldId)
                                }
                                onAddAudio()
                            },
                            onRemove = { oldId ->
                                if (!isCustomAudio) {
                                    onUpdate(segment.copy(usePublicAudios = false, ownAudioIds = publicAudios.map { it.id } - oldId))
                                } else {
                                    onRemoveAudio(oldId)
                                }
                            }
                        )

                        if (visibleAudios.size > audioLimit) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.h3_burst_audio_over_hint, visibleAudios.size, audioLimit),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.h3_burst_segment_lora_title),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                onUpdate(segment.copy(loras = segment.loras + BurstLoRA(modelName = "", weight = 1.0f)))
                            }
                        ) {
                            Text(stringResource(R.string.h3_burst_add_lora))
                        }
                    }

                    segment.loras.forEachIndexed { loraIdx, lora ->
                        LoraRow(
                            lora = lora,
                            options = loraOptions,
                            onChange = { changed ->
                                val list = segment.loras.toMutableList()
                                list[loraIdx] = changed
                                onUpdate(segment.copy(loras = list))
                            },
                            onRemove = {
                                onUpdate(segment.copy(loras = segment.loras.filterIndexed { i, _ -> i != loraIdx }))
                            }
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        thickness = 0.5.dp
                    )

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(stringResource(R.string.h3_burst_delete_segment))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onMoveUp, enabled = canMoveUp) {
                            Text(stringResource(R.string.h3_burst_move_up))
                        }
                        TextButton(onClick = onMoveDown, enabled = canMoveDown) {
                            Text(stringResource(R.string.h3_burst_move_down))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 时长输入框：允许留空，失焦才兜底。
 *
 * 以前是受控组件直接回写，删到空就立刻被写成 1——想输 6，先删掉原值的那一瞬间它就变回 1，
 * 于是 6～9 这类以别的数字开头的值根本输不进去。输入框自己持一份文本，空着就让它空着，
 * 只有真打了数字才提交；焦点离开时还是空的，才回落到 1。
 */
@Composable
private fun BurstDurationBox(
    seconds: Int,
    label: String,
    modifier: Modifier = Modifier,
    /** 外面的行已经排过标签时传 false，否则标签会叠两层、框被推低。 */
    showLabel: Boolean = true,
    onCommit: (Int) -> Unit
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(seconds.toString()) }
    var focused by remember { mutableStateOf(false) }

    // 外部改了值（换段、载入项目、重置）就跟上；用户正在打的时候不打断。
    LaunchedEffect(seconds, focused) {
        if (!focused) text = seconds.toString()
    }

    fun commit(raw: String) {
        val num = raw.toIntOrNull()
        when {
            num == null -> Unit
            num > 15 -> {
                Toast.makeText(context, context.getString(R.string.h3_burst_duration_max_15), Toast.LENGTH_SHORT).show()
                onCommit(15)
            }
            num < 1 -> Unit
            else -> onCommit(num)
        }
    }

    val field: @Composable (Modifier) -> Unit = { boxModifier ->
        H3TextBox(
            value = text,
            onValueChange = { raw ->
                val digits = raw.filter { it.isDigit() }.take(2)
                text = digits
                if (digits.isNotEmpty()) commit(digits)
            },
            keyboardType = KeyboardType.Number,
            modifier = boxModifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    if (state.isFocused) {
                        focused = true
                    } else if (focused) {
                        focused = false
                        // 空着走开就等于没填：回到 1，别把一个空字段留在项目里。
                        if (text.isBlank() || text.toIntOrNull() == null || text.toInt() < 1) {
                            text = "1"
                            onCommit(1)
                        }
                    }
                }
        )
    }

    if (showLabel) H3LabeledField(label, modifier) { field(Modifier) } else field(modifier)
}
