package sh.hnet.comfychair.ui.components.generation

import sh.hnet.comfychair.ui.components.settings.SettingsActionButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.model.BurstNumbering
import sh.hnet.comfychair.burst.ui.BurstTaskCoordinator
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.queue.JobRegistry
import sh.hnet.comfychair.queue.QueueSnapshot
import sh.hnet.comfychair.task.OptimizeRunner
import sh.hnet.comfychair.ui.components.dialogs.ConfirmDialog
import sh.hnet.comfychair.ui.components.shared.TooltipIconButton
import sh.hnet.comfychair.util.AppErrors
import sh.hnet.comfychair.viewmodel.GenerationViewModel

/** Whether the queue sheet is open. One screen is shown at a time, and it hosts the sheet. */
object QueueSheetController {
    var visible by mutableStateOf(false)
}

private val RowShape = RoundedCornerShape(16.dp)

/** Screen name and icon of a job's owner. */
private class OwnerInfo(val nameRes: Int, val iconRes: Int)

private fun ownerInfo(ownerId: String?): OwnerInfo? = when (ownerId) {
    "TEXT_TO_IMAGE" -> OwnerInfo(R.string.nav_text_to_image, R.drawable.text_to_image_24px)
    "IMAGE_TO_IMAGE" -> OwnerInfo(R.string.nav_image_to_image, R.drawable.image_to_image_24px)
    "TEXT_TO_VIDEO" -> OwnerInfo(R.string.nav_text_to_video, R.drawable.text_to_video_24px)
    "IMAGE_TO_VIDEO" -> OwnerInfo(R.string.nav_image_to_video, R.drawable.image_to_video_24px)
    "VIDEO_TO_VIDEO" -> OwnerInfo(R.string.nav_video_to_video, R.drawable.video_to_video_24px)
    "H3_WORKSPACE" -> OwnerInfo(R.string.nav_tab_h3, R.drawable.h3_24px)
    else -> null
}

/**
 * The server queue: your running job (live frame, progress, cancel), another client's running job (no contents), your
 * waiting jobs (move to front, remove) and a single count of other clients' waiting jobs, whose contents are never
 * shown. Clearing the whole queue asks first and says how many other clients' jobs it removes.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QueueSheet(generationViewModel: GenerationViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val queueState by JobRegistry.queueState.collectAsState()
    val generationState by generationViewModel.generationState.collectAsState()
    val livePreview by generationViewModel.livePreview.collectAsState()
    val h3Sample by sh.hnet.comfychair.ui.components.H3SamplingPreviewState.frame.collectAsState()
    // The 连拍 chain runs on the server, so this row is the phone's window onto it: the same
    // summary the H3 page polls, with the two controls the server offers.
    val chain by sh.hnet.comfychair.queue.H3RelayChain.state.collectAsState()
    val scope = rememberCoroutineScope()
    val relayActive = chain.active
    val optimizeTask by OptimizeRunner.task.collectAsState()
    val burstTaskStore = remember { sh.hnet.comfychair.burst.storage.BurstTaskStore(context) }
    var activeBurstTasks by remember { mutableStateOf<List<sh.hnet.comfychair.burst.model.BurstTaskSnapshot>>(emptyList()) }
    val liveStepProgress by sh.hnet.comfychair.ui.components.H3SamplingPreviewState.stepProgress.collectAsState()
    var snapshot by remember { mutableStateOf<QueueSnapshot?>(null) }
    var readFailed by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun refreshBurst() {
        val all = burstTaskStore.listSnapshots()
        // 用同一份「还在进行」的清单，别再自己列一遍代号：pausing / stopping 也是进行中，
        // 漏掉它们时，按过暂停或停止的那几秒里，队列抽屉里这条会整行消失。
        activeBurstTasks = all.filter {
            it.status in sh.hnet.comfychair.burst.model.BurstTaskSnapshot.LIVE_STATUSES || it.status == "paused"
        }
    }

    /**
     * A null answer means the read itself failed — no client yet, or a socket still coming back
     * after a reconnect — and the last good list is kept. Replacing it with null made the sheet
     * fall silent; replacing it with an empty one made it say "no jobs" while the header chip,
     * which polls on its own, counted one.
     */
    fun refresh() = generationViewModel.fetchQueueSnapshot { fresh ->
        readFailed = fresh == null
        if (fresh != null) snapshot = fresh
    }
    fun reportFailure(success: Boolean) {
        if (!success) AppErrors.report(context, R.string.error_queue_action)
        refresh()
    }
    // Read again whenever the queue changes while the sheet is open
    LaunchedEffect(queueState.totalQueueSize, queueState.executingPromptId, queueState.ownJobs.keys) {
        refresh()
        refreshBurst()
    }
    // And keep reading while it is open. The counters above only change when the queue's size
    // does, so a first read that landed while the session was still being renewed — the empty
    // half-built answer a reconnect produces — stayed on screen for good.
    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            refreshBurst()
            // 每两轮（约 5 秒）向服务器对一次号。上面那两句只读本地文件，而文件是别人
            // 写进去的：没人补读，服务器上早已取消或超时的任务，这里会一直转下去。
            // 抽屉开着就说明人正看着这张表，这时补读最不容易白跑。
            if (tick % 2 == 0) {
                val client = ConnectionManager.clientOrNull
                if (client != null) {
                    val live = burstTaskStore.listSnapshots()
                        .filter { it.status in sh.hnet.comfychair.burst.model.BurstTaskSnapshot.LIVE_STATUSES }
                    var wrote = false
                    for (task in live) {
                        runCatching {
                            BurstTaskCoordinator.syncTaskStatus(context, client, burstTaskStore, task.id)
                        }.onSuccess { if (it.isSuccess) wrote = true }
                    }
                    if (wrote) refreshBurst()
                }
            }
            tick++
            delay(2500)
            refresh()
        }
    }

    val own = queueState.ownJobs
    val current = snapshot
    // 连拍链同样是这条手机发出去的：服务器上那一段是插件替我们交的，任务号只有连拍页知道，
    // 本机号要等 1.3.13 的插件才带得上。三层都认，才不会把自家的活报成「其他客户端」。
    val burstByPrompt = remember(activeBurstTasks) {
        activeBurstTasks.mapNotNull { task ->
            task.currentPromptId?.takeIf { it.isNotBlank() }?.let { it to task }
        }.toMap()
    }
    val localClientId = remember { sh.hnet.comfychair.connection.ConnectionManager.clientId }
    fun claimedByThisPhone(promptId: String): Boolean =
        promptId in own || promptId in burstByPrompt ||
            (localClientId.isNotBlank() && current?.clients?.get(promptId) == localClientId)
    fun burstTaskOf(promptId: String) = burstByPrompt[promptId]

    val runningOwn = current?.running?.filter { it in own }.orEmpty()
    // 连拍的那几段单独成组：它们是这条手机上的链，只是控制入口在连拍页，这里不给按钮。
    val runningBurst = current?.running?.filter { it !in own && burstTaskOf(it) != null }.orEmpty()
    val runningOther = current?.running?.filterNot { claimedByThisPhone(it) }.orEmpty()
    val waitingOwn = current?.pending?.filter { it in own }.orEmpty()
    val waitingBurst = current?.pending?.filter { it !in own && burstTaskOf(it) != null }.orEmpty()
    val waitingOther = current?.pending?.filterNot { claimedByThisPhone(it) }.orEmpty()
    val lastFailure = queueState.lastFailure

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.navigationBarsPadding()
        ) {
            item {
                Text(
                    stringResource(R.string.title_queue),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            items(activeBurstTasks, key = { "burst_${it.id}" }) { task ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    shape = RowShape,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 只认领属于这一段的帧：服务端可能在跑别人的任务，全局那一帧不是这条连拍的。
                        val burstFrame = h3Sample?.takeIf {
                            it.promptId != null && it.promptId == task.currentPromptId
                        }
                        if (task.status == "running" && burstFrame?.bitmap != null) {
                            androidx.compose.foundation.Image(
                                bitmap = burstFrame.bitmap.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${stringResource(R.string.h3_burst_queue_burst_prefix)} ${task.name.ifBlank { stringResource(R.string.h3_burst_untitled_task) }}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            val subText = when {
                                // 读到过、但已经很久：进度是上一屏的，先说这件事，再把它读到过的位置
                                // 和时间一起报出来——只报「状态未知」等于把已知的东西也一起藏了。
                                task.isStale() -> stringResource(
                                    R.string.h3_burst_status_stale_g,
                                    BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.currentSegment.coerceAtLeast(1) - 1),
                                    BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.totalSegments.coerceAtLeast(1) - 1),
                                    sh.hnet.comfychair.burst.ui.burstAgoLabel(
                                        System.currentTimeMillis() - task.lastSyncAt
                                    )
                                )
                                // 从没读到过：这里没有「最后一次」，也不该出现「N 分钟前」。位置照报，
                                // 因为那是提交时写下的、的确发生过的进度，只是没让服务器确认过。
                                task.status == "running" && task.neverSynced() ->
                                    stringResource(
                                        R.string.h3_burst_status_unsynced_g,
                                        BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.currentSegment.coerceAtLeast(1) - 1),
                                        BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.totalSegments.coerceAtLeast(1) - 1)
                                    )
                                task.status == "queued" -> {
                                    // 排队报的是等待时间，不是生成时间——队排了两小时而一段没跑，
                                    // 显示「已用两小时」会让人以为卡住了。
                                    val waited = task.queuedSec / 60
                                    if (waited >= 1) stringResource(R.string.h3_burst_queued_elapsed, waited)
                                    else stringResource(R.string.h3_burst_queue_queued_desc, task.segments.size)
                                }
                                task.status == "running" -> {
                                    // 步数同样按任务号认领，否则别人的进度会把这条的步数推着走。
                                    val steps = if (h3Sample?.promptId != null &&
                                        h3Sample?.promptId != task.currentPromptId) null else liveStepProgress
                                    val base = if (steps != null && steps.second > 0) {
                                        stringResource(
                                            R.string.h3_burst_task_running_step_g,
                                            BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.currentSegment.coerceAtLeast(1) - 1),
                                            BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.segments.size.coerceAtLeast(1) - 1),
                                            steps.first,
                                            steps.second
                                        )
                                    } else {
                                        // 百分比与段数放在同一句里：一眼能看出「第几段」和「到哪了」，
                                        // 不必为此给紧凑的队列行再加一条进度条。
                                        stringResource(
                                            R.string.h3_burst_task_running_segment_pct_g,
                                            BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.currentSegment.coerceAtLeast(1) - 1),
                                            BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.segments.size.coerceAtLeast(1) - 1),
                                            task.progress.coerceIn(0, 100)
                                        )
                                    }
                                    val spent = task.runningSec / 60
                                    if (spent >= 1) base + " · " + stringResource(R.string.h3_burst_running_elapsed, spent) else base
                                }
                                task.status == "paused" ->
                                    stringResource(
                                        R.string.h3_burst_task_paused_segment_g,
                                        BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.currentSegment.coerceAtLeast(1) - 1),
                                        BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.segments.size.coerceAtLeast(1) - 1)
                                    )
                                // 交付前不再把状态代号原样吐出来：发送中、正在暂停、正在停止
                                // 在连拍页早就有中文，这里读同一处。
                                else -> sh.hnet.comfychair.burst.ui.burstStatusText(task.status)
                            }
                            Text(
                                text = subText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        if (task.status == "running" || task.status == "paused") {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        val client = sh.hnet.comfychair.connection.ConnectionManager.clientOrNull ?: return@launch
                                        val act = if (task.status == "paused") "resume" else "pause"
                                        sh.hnet.comfychair.burst.ui.BurstTaskCoordinator.controlTask(context, client, burstTaskStore, task.id, act)
                                        refreshBurst()
                                    }
                                }
                            ) {
                                Text(
                                    stringResource(
                                        if (task.status == "paused") R.string.h3_burst_btn_resume else R.string.h3_burst_btn_pause
                                    )
                                )
                            }
                        }
                        androidx.compose.material3.TextButton(
                            onClick = {
                                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    val client = sh.hnet.comfychair.connection.ConnectionManager.clientOrNull ?: return@launch
                                    sh.hnet.comfychair.burst.ui.BurstTaskCoordinator.controlTask(context, client, burstTaskStore, task.id, "stop")
                                    refreshBurst()
                                }
                            }
                        ) {
                            Text(stringResource(R.string.h3_burst_btn_stop), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (relayActive && activeBurstTasks.none { it.id == chain.chainId }) {
                item(key = "h3-relay") {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RowShape,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (chain.paused) stringResource(R.string.h3_chain_paused, chain.current, chain.of)
                                    else stringResource(R.string.h3_chain_progress, chain.current, chain.of),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    chain.project.ifBlank { stringResource(R.string.h3_relay_title) },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                                // 进度数字说不出来的那几件事：正在停、结果未确认、写盘失败、旧段坏了。
                                chainNote(chain)?.let { note ->
                                    Text(
                                        note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            // Pause keeps the segment already generating; it only stops the next
                            // one from starting, which is what a user mid-chain usually wants.
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    sh.hnet.comfychair.queue.H3RelayChain.control(
                                        context, scope, if (chain.paused) "resume" else "pause"
                                    )
                                }
                            ) {
                                Text(
                                    stringResource(
                                        if (chain.paused) R.string.h3_chain_resume else R.string.h3_chain_pause
                                    )
                                )
                            }
                            androidx.compose.material3.TextButton(
                                // Soft stop: the segment that is already generating finishes and
                                // keeps its clip, and nothing after it starts.
                                onClick = {
                                    sh.hnet.comfychair.queue.H3RelayChain.control(context, scope, "stop")
                                }
                            ) {
                                Text(stringResource(R.string.queue_stop_relay), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            // A rewrite runs on this phone, not on the server; it belongs in the same place the
            // user looks when something is still going in the background.
            optimizeTask?.let { task ->
                item(key = "optimize-task") {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RowShape,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    ) {
                        Row(
                            Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.opt_task_title) + " · " +
                                        stringResource(R.string.opt_task_running, elapsedLabel(task.elapsedMs)),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    task.providerName + " · " + task.model,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            androidx.compose.material3.TextButton(onClick = { OptimizeRunner.cancel() }) {
                                Text(
                                    stringResource(R.string.opt_stop),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            val noRows = current == null || (current.running.isEmpty() && current.pending.isEmpty())
            if (noRows && lastFailure == null && !relayActive && optimizeTask == null && activeBurstTasks.isEmpty()) {
                item {
                    // Three different situations, three different sentences: nothing read yet,
                    // could not read it, and read it — it really is empty.
                    Text(
                        stringResource(
                            when {
                                current == null -> R.string.msg_queue_reading
                                readFailed -> R.string.msg_queue_read_failed
                                else -> R.string.msg_queue_empty
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            }

            // 连拍的段：属于这条手机，所以不再显示成「其他客户端」，但控制入口在连拍页，
            // 这里只报进度，不给暂停/停止。
            if (runningBurst.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.label_queue_burst_tasks)) }
                items(runningBurst, key = { "run-burst-$it" }) { promptId ->
                    val task = burstTaskOf(promptId) ?: return@items
                    QueueRow(
                        leading = { BurstTaskIcon() },
                        headline = task.name.ifBlank { stringResource(R.string.h3_burst_untitled_task) },
                        supporting = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { task.progress.coerceIn(0, 100) / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    stringResource(
                                        R.string.h3_burst_task_running_segment_pct_g,
                                        BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.currentSegment.coerceAtLeast(1) - 1),
                                        BurstNumbering.format(task.segmentStartNumber.coerceAtLeast(1) + task.segments.size.coerceAtLeast(1) - 1),
                                        task.progress.coerceIn(0, 100)
                                    ),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    )
                }
            }

            if (runningOwn.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.label_queue_running_yours)) }
                items(runningOwn, key = { "run-$it" }) { promptId ->
                    val job = own[promptId]
                    val owner = ownerInfo(job?.ownerId)
                    val description = JobRegistry.description(promptId)
                    val isCurrent = generationState.promptId == promptId
                    val step = if (isCurrent) generationState.progress else 0
                    val steps = if (isCurrent) generationState.maxProgress else 0
                    QueueRow(
                        leading = {
                            // An H3 job previews over its own channel, so the shared slot is empty for
                            // it; without this the running H3 row sat there with a bare owner icon.
                            // H3 的帧要按任务号认领：这一格列的是某笔具体任务，服务端在跑
                            // 别的任务时那一帧不属于它，画上去就是张错图。
                            val frame = if (job?.ownerId == "H3_WORKSPACE") {
                                h3Sample?.takeIf { it.promptId == promptId }?.bitmap
                            } else livePreview
                            if (frame != null) {
                                Image(
                                    frame.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                                )
                            } else OwnerIcon(owner)
                        },
                        headline = jobTitle(owner, description, job?.prompt ?: current?.prompts?.get(promptId)),
                        supporting = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (step > 0 && steps > 0) {
                                    LinearWavyProgressIndicator(progress = { step.toFloat() / steps }, modifier = Modifier.fillMaxWidth())
                                    Text(stringResource(R.string.label_step_of, step, steps), style = MaterialTheme.typography.labelMedium)
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(stringResource(R.string.label_preparing), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        },
                        trailing = {
                            TooltipIconButton(Icons.Rounded.Close, stringResource(R.string.content_description_cancel_job), {
                                generationViewModel.cancelGeneration(promptId) { reportFailure(it) }
                            })
                        }
                    )
                }
            }

            // Other clients' jobs: each with its prompt, as the server shares it with every client; no actions (their
            // work), and no progress (the server sends it only to the client that queued the job)
            if (runningOther.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.label_queue_running_other)) }
                items(runningOther, key = { "run-other-$it" }) { promptId ->
                    QueueRow(
                        leading = { OtherClientIcon() },
                        headline = otherJobTitle(current?.prompts?.get(promptId)),
                        supporting = { LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) }
                    )
                }
            }

            if (waitingBurst.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.label_queue_burst_tasks)) }
                items(waitingBurst, key = { "wait-burst-$it" }) { promptId ->
                    val task = burstTaskOf(promptId) ?: return@items
                    QueueRow(
                        leading = { BurstTaskIcon() },
                        headline = task.name.ifBlank { stringResource(R.string.h3_burst_untitled_task) },
                        supporting = {
                            Text(
                                stringResource(
                                    R.string.label_queue_burst_waiting,
                                    task.currentSegment.coerceAtLeast(1),
                                    task.segments.size.coerceAtLeast(1),
                                    current?.positionOf(promptId) ?: 0
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            if (waitingOwn.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.label_queue_waiting_yours, waitingOwn.size)) }
                items(waitingOwn, key = { "wait-$it" }) { promptId ->
                    val job = own[promptId]
                    val owner = ownerInfo(job?.ownerId)
                    val title = jobTitle(owner, JobRegistry.description(promptId), job?.prompt ?: current?.prompts?.get(promptId))
                    val position = current?.positionOf(promptId) ?: 0
                    QueueRow(
                        leading = { OwnerIcon(owner) },
                        headline = title,
                        supporting = {
                            Text(
                                stringResource(R.string.label_queue_position, owner?.let { stringResource(it.nameRes) }.orEmpty(), position),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailing = {
                            // The first waiting job can't move further forward
                            if (position > 1) {
                                TooltipIconButton(
                                    Icons.Rounded.VerticalAlignTop,
                                    stringResource(R.string.content_description_move_job_to_front, title),
                                    { generationViewModel.moveToFront(promptId) { reportFailure(it) } }
                                )
                            }
                            TooltipIconButton(
                                Icons.Rounded.Close,
                                stringResource(R.string.content_description_remove_job, title),
                                { generationViewModel.removeFromQueue(promptId) { reportFailure(it) } }
                            )
                        }
                    )
                }
            }

            if (waitingOther.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.label_queue_others)) }
                items(waitingOther, key = { "wait-other-$it" }) { promptId ->
                    QueueRow(
                        leading = { OtherClientIcon() },
                        headline = otherJobTitle(current?.prompts?.get(promptId)),
                        supporting = {
                            Text(
                                stringResource(R.string.label_queue_other_position, current?.positionOf(promptId) ?: 0),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    )
                }
            }

            if (current != null && current.pending.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    // Apart, at the end, confirmed: as Delete workflow on a workflow's page
                    SettingsActionButton(
                        icon = Icons.Rounded.ClearAll,
                        title = stringResource(R.string.button_clear_queue_confirm),
                        destructive = true,
                        onClick = { confirmClear = true }
                    )
                }
            }
            if (lastFailure != null) {
                item(key = "fail-last-${lastFailure.promptId}") {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Text(
                            stringResource(R.string.queue_last_failed),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            shape = RowShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                val head = listOfNotNull(
                                    lastFailure.nodeId?.takeIf { it.isNotBlank() }?.let { "[$it]" },
                                    lastFailure.nodeType?.takeIf { it.isNotBlank() }
                                ).joinToString(" ")
                                if (head.isNotEmpty()) {
                                    Text(
                                        head,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                Text(
                                    lastFailure.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        val others = waitingOther.size
        ConfirmDialog(
            title = stringResource(R.string.title_clear_queue),
            text = if (others > 0) pluralStringResource(R.plurals.msg_clear_queue_others, others, others)
                else stringResource(R.string.msg_clear_queue_own),
            confirmLabel = stringResource(R.string.button_clear),
            icon = Icons.Rounded.ClearAll,
            destructive = true,
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                generationViewModel.clearQueue { success ->
                    val messageRes = if (success) R.string.msg_queue_cleared_success else R.string.error_queue_clear
                    AppErrors.notify(context, messageRes)
                    refresh()
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)
    )
}

/**
 * The job's prompt excerpt (kept in memory only), its workflow's name for a workflow without a prompt, or its screen
 * when neither is known (e.g. after a restart).
 */
@Composable
private fun jobTitle(
    owner: OwnerInfo?,
    description: sh.hnet.comfychair.queue.JobDescription?,
    fallbackPrompt: String? = null
): String = when {
    description != null && description.prompt.isNotBlank() -> description.prompt.lineSequence().first()
    description != null && description.workflow.isNotBlank() -> description.workflow
    !fallbackPrompt.isNullOrBlank() -> fallbackPrompt.lineSequence().first()
    owner != null -> stringResource(owner.nameRes)
    else -> stringResource(R.string.title_queue)
}

/** Another client's job by the first line of its prompt, or "Job" when none was found in its workflow. */
@Composable
private fun otherJobTitle(prompt: String?): String =
    prompt?.lineSequence()?.firstOrNull()?.takeIf(String::isNotBlank) ?: stringResource(R.string.label_queue_running_other_job)

/** 连拍的一条链在队列里的样子：和「本机任务」区分开，但也不是别人的活。 */
@Composable
private fun BurstTaskIcon() {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.tertiaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Outlined.Movie,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiaryContainer
        )
    }
}

/** Another client's job: the group icon where our jobs have their screen's. */
@Composable
private fun OtherClientIcon() {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OwnerIcon(owner: OwnerInfo?) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (owner != null) {
            Icon(painterResource(owner.iconRes), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
private fun QueueRow(
    leading: @Composable () -> Unit,
    headline: String,
    supporting: @Composable () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RowShape, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leading()
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(headline, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                supporting()
            }
            trailing()
        }
    }
}

/**
 * 服务端说得出、但进度数字装不下的那几种情况。
 *
 * 按"最需要人动手"的顺序取一条：写盘失败、结果未确认、停止未确认，然后才是还在停、
 * 旧段坏了、接续依据变了。一条链同时占三种时，用户先要知道该做什么，而不是全部列一遍。
 */
@Composable
private fun chainNote(chain: sh.hnet.comfychair.queue.H3RelayChain.Snapshot): String? = when {
    chain.storageFailed -> stringResource(R.string.h3_chain_storage_failed)
    chain.needsReview -> stringResource(R.string.h3_chain_needs_review)
    chain.cancelUnconfirmed -> stringResource(R.string.h3_chain_stop_unconfirmed)
    chain.cancelling -> stringResource(R.string.h3_chain_stopping)
    chain.broken > 0 -> stringResource(R.string.h3_chain_broken, chain.broken)
    chain.needsReconcile -> stringResource(R.string.h3_chain_reconcile)
    chain.stale > 0 -> stringResource(R.string.h3_chain_stale, chain.stale)
    chain.pauseRequested && !chain.paused -> stringResource(R.string.h3_chain_pause_pending)
    else -> null
}

/** 23 s -> "00:23"; the queue card is a status line, not a stopwatch with decimals. */
private fun elapsedLabel(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
