package sh.hnet.comfychair.burst.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.ui.components.H3SamplingPreviewState
import sh.hnet.comfychair.workflow.H3RelayClient
import java.text.SimpleDateFormat
import java.util.*

/** 还在动、或者用户刚按了停止/暂停还没落地的几种状态。 */
private val IN_FLIGHT_STATUSES = setOf("running", "queued", "paused", "submitting", "pausing", "stopping")

/** 要重跑哪一段：任务 + 段号。 */
private data class RetryRequest(val task: BurstTaskSnapshot, val index: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BurstTaskManagerScreen(
    tasks: List<BurstTaskSnapshot>,
    unreadable: List<String> = emptyList(),
    /** Why the last round of progress reads failed; null when it went through. */
    syncIssue: String? = null,
    onBack: () -> Unit,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onStopTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onViewResult: (BurstTaskSnapshot) -> Unit,
    /** 重跑某一段：taskId, 段号, 模式（target_only / target_and_following）。 */
    onRetrySegment: (String, Int, String) -> Unit = { _, _, _ -> },
    onCopyTask: (BurstTaskSnapshot) -> Unit = {},
    onArchiveTask: (String, Boolean) -> Unit = { _, _ -> },
    /** 删除：连服务端那条链一起删，可选连视频一起删。 */
    onDeleteChain: (String, Boolean) -> Unit = { _, _ -> },
    /** 明细是服务器现读的，页面自己取不到，交给上层。 */
    onLoadDetail: (String) -> Unit = {},
    onCloseDetail: () -> Unit = {},
    detail: H3RelayClient.Detail? = null,
    detailLoading: Boolean = false
) {
    val context = LocalContext.current
    var taskToDelete by remember { mutableStateOf<BurstTaskSnapshot?>(null) }
    var deleteOutputs by remember { mutableStateOf(false) }
    // 段号以前由 currentSegment 决定，而它永远指着最后一段，所以「重跑本段」只能重跑末尾。
    // 现在段号由用户点出来：点分段小条，或者从明细里挑。
    var retryRequest by remember { mutableStateOf<RetryRequest?>(null) }
    var detailTarget by remember { mutableStateOf<BurstTaskSnapshot?>(null) }

    // 链还在动的时候插件会拒（still_running），本地先拦一道：省一次往返，也不用弹它的英文。
    val requestRetry: (BurstTaskSnapshot, Int) -> Unit = { task, index ->
        if (task.status in BurstTaskSnapshot.LIVE_STATUSES) {
            Toast.makeText(
                context,
                context.getString(R.string.h3_burst_retry_busy),
                Toast.LENGTH_SHORT
            ).show()
        } else {
            retryRequest = RetryRequest(task, index)
        }
    }

    val activeTasks = remember(tasks) {
        tasks.filter { it.status in IN_FLIGHT_STATUSES }
    }
    val finishedTasks = remember(tasks) {
        tasks.filterNot { it.status in IN_FLIGHT_STATUSES }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.h3_burst_tasks_title),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                ),                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.h3_burst_back)
                        )
                    }
                },
                actions = {
                    BurstStatusBadge(
                        text = stringResource(R.string.h3_burst_task_manager_count, tasks.size),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                ) {
                    Text(
                        text = stringResource(R.string.h3_burst_tasks_help),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                        lineHeight = 18.sp
                    )
                }
            }

            if (unreadable.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.h3_burst_unreadable, unreadable.size),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            // 进度读不回来时说一句：不动的数字是上次读数，不是服务器停了。
            if (!syncIssue.isNullOrBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = Color(0xFFFFF3E0)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.h3_burst_sync_failed, syncIssue),
                            fontSize = 12.sp,
                            color = Color(0xFFE65100),
                            modifier = Modifier.padding(14.dp),
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            if (tasks.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.h3_burst_no_tasks),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.h3_burst_no_tasks_desc),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                if (activeTasks.isNotEmpty()) {
                    item(key = "section_active_header") {
                        Text(
                            text = stringResource(R.string.h3_burst_task_section_active, activeTasks.size),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                        )
                    }
                    items(activeTasks, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            onPause = { onPauseTask(task.id) },
                            onResume = { onResumeTask(task.id) },
                            onStop = { onStopTask(task.id) },
                            onRetry = { onRetryTask(task.id) },
                            onDelete = {
                                deleteOutputs = false
                                taskToDelete = task
                            },
                            onViewResult = { onViewResult(task) },
                            onRetrySegment = { requestRetry(task, task.currentSegment.coerceAtLeast(1)) },
                            onRetrySegmentAt = { index -> requestRetry(task, index) },
                            onCopy = { onCopyTask(task) },
                            onArchive = { onArchiveTask(task.id, true) },
                            onDetail = {
                                detailTarget = task
                                onLoadDetail(task.id)
                            }
                        )
                    }
                }

                if (finishedTasks.isNotEmpty()) {
                    item(key = "section_ended_header") {
                        Text(
                            text = stringResource(R.string.h3_burst_task_section_ended, finishedTasks.size),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                    }
                    items(finishedTasks, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            onPause = { onPauseTask(task.id) },
                            onResume = { onResumeTask(task.id) },
                            onStop = { onStopTask(task.id) },
                            onRetry = { onRetryTask(task.id) },
                            onDelete = {
                                deleteOutputs = false
                                taskToDelete = task
                            },
                            onViewResult = { onViewResult(task) },
                            onRetrySegment = { requestRetry(task, task.currentSegment.coerceAtLeast(1)) },
                            onRetrySegmentAt = { index -> requestRetry(task, index) },
                            onCopy = { onCopyTask(task) },
                            onArchive = { onArchiveTask(task.id, !task.archived) },
                            onDetail = {
                                detailTarget = task
                                onLoadDetail(task.id)
                            }
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    taskToDelete?.let { task ->
        // 删除现在是双端一起动：服务器上那条链也一起删。默认不删视频——删了就找不回来。
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_delete_chain_title),
            message = stringResource(
                R.string.h3_burst_delete_chain_msg,
                task.name.ifBlank { stringResource(R.string.h3_burst_untitled_task) }
            ),
            confirmText = stringResource(R.string.h3_burst_btn_delete_chain),
            onConfirm = {
                onDeleteChain(task.id, deleteOutputs)
                taskToDelete = null
            },
            onDismiss = { taskToDelete = null },
            danger = true,
            extra = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { deleteOutputs = !deleteOutputs }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = deleteOutputs, onCheckedChange = { deleteOutputs = it })
                    Text(
                        text = stringResource(R.string.h3_burst_delete_chain_outputs),
                        fontSize = 13.sp
                    )
                }
            }
        )
    }

    retryRequest?.let { request ->
        val task = request.task
        val index = request.index
        AlertDialog(
            onDismissRequest = { retryRequest = null },
            title = { Text(stringResource(R.string.h3_burst_retry_segment_title, index)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.h3_burst_retry_segment_msg))
                    Text(
                        text = stringResource(R.string.h3_burst_retry_keeps_files),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            // 默认「本段及之后全部」：只重本段会让后面几段的起点变成旧的，那个结果只能被
            // 保留下来并标成已过期，不是「跟没重跑一样」也谈不上完整。连带重跑是这个动作
            // 的正常形态，另一条留给知道自己要什么的人。
            confirmButton = {
                TextButton(onClick = {
                    onRetrySegment(task.id, index, "target_and_following")
                    retryRequest = null
                }) { Text(stringResource(R.string.h3_burst_retry_and_following)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    onRetrySegment(task.id, index, "target_only")
                    retryRequest = null
                }) { Text(stringResource(R.string.h3_burst_retry_target_only)) }
            }
        )
    }

    detailTarget?.let { task ->
        BurstDetailDialog(
            detail = detail,
            loading = detailLoading,
            // 从明细里挑段：先把明细收掉，把选中的段交给上面那个范围弹窗。明细本来就知道
            // 每一段怎么了（尾帧错误、校验、种子），所以它才是「先看看再决定」的入口。
            onRerun = { index ->
                detailTarget = null
                onCloseDetail()
                requestRetry(task, index)
            },
            onDismiss = {
                detailTarget = null
                onCloseDetail()
            }
        )
    }
}

@Composable
private fun BurstDetailDialog(
    detail: H3RelayClient.Detail?,
    loading: Boolean,
    onRerun: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.h3_burst_detail_title)) },
        text = {
            when {
                loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator(modifier = Modifier.size(28.dp)) }
                detail == null || detail.rows.isEmpty() -> Text(
                    text = stringResource(R.string.h3_burst_detail_empty),
                    fontSize = 13.sp
                )
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(detail.rows, key = { it.index }) { row ->
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.h3_burst_detail_segment, row.index),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { onRerun(row.index) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) { Text(stringResource(R.string.h3_burst_detail_rerun), fontSize = 12.sp) }
                            }
                            Text(
                                text = row.state + listOfNotNull(
                                    // 「起点已变」放在最前面：它比用时、文件名都要紧。
                                    if (row.stale) stringResource(R.string.h3_burst_segment_stale) else null,
                                    row.attempts.takeIf { it > 1 }?.let {
                                        stringResource(R.string.h3_burst_detail_attempts, it)
                                    },
                                    row.segmentMs?.takeIf { it > 0 }?.let {
                                        stringResource(R.string.h3_burst_detail_took, formatMillis(it))
                                    },
                                    row.video?.takeIf { it.isNotBlank() }?.let {
                                        stringResource(R.string.h3_burst_detail_file, it)
                                    },
                                    row.note?.takeIf { it.isNotBlank() }?.let {
                                        stringResource(R.string.h3_burst_detail_note, it)
                                    },
                                    row.tailError?.takeIf { it.isNotBlank() }?.let {
                                        stringResource(R.string.h3_burst_detail_tail_error, it)
                                    },
                                    row.integrity?.takeIf { it.isNotBlank() }?.let {
                                        stringResource(R.string.h3_burst_detail_integrity, it)
                                    },
                                    row.seed?.let {
                                        stringResource(R.string.h3_burst_detail_seed, it.toString())
                                    }
                                ).joinToString(" · "),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.h3_close)) }
        }
    )
}

private fun formatMillis(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
}

@Composable
private fun TaskCard(
    task: BurstTaskSnapshot,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onViewResult: () -> Unit,
    /** 「重跑本段」：一直是当前那一段，和以前一样。 */
    onRetrySegment: () -> Unit,
    /** 点分段小条：重跑用户指的那一段。 */
    onRetrySegmentAt: (Int) -> Unit,
    onCopy: () -> Unit,
    onArchive: () -> Unit,
    onDetail: () -> Unit
) {
    // 这一页手上是一条具体记录，知道它当前那一段的任务号；全局那一帧要按号认领才用。
    // 以前直接把全局帧画上来，服务端在跑别人的任务时，这条连拍也把人家当自己的预览。
    val anyFrame by H3SamplingPreviewState.frame.collectAsState()
    val previewFrame = anyFrame?.takeIf { it.promptId != null && it.promptId == task.currentPromptId }
    val anyStepProgress by H3SamplingPreviewState.stepProgress.collectAsState()
    val liveStepProgress =
        if (anyFrame?.promptId != null && anyFrame?.promptId != task.currentPromptId) null
        else anyStepProgress

    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val formattedTime = remember(task.createdAt) {
        timeFormat.format(Date(task.createdAt))
    }

    // 状态名字只有一份（burstStatusText），队列抽屉读的是同一处。
    val statusText = burstStatusText(task.status)

    val (badgeContainer, badgeContent) = when (task.status) {
        "completed", "done" -> Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        "failed", "unknown" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        "running" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "queued" -> Color(0xFFFFF3E0) to Color(0xFFE65100)
        "paused", "submitting", "pausing", "stopping" ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.name.ifBlank { stringResource(R.string.h3_burst_untitled_task) },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.h3_burst_task_meta, formattedTime, task.segments.size),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BurstStatusBadge(
                    text = statusText,
                    containerColor = badgeContainer,
                    contentColor = badgeContent
                )
            }

            Spacer(Modifier.height(12.dp))

            LinearProgressIndicator(
                progress = { (task.progress.coerceIn(0, 100)) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val segmentDetail = when {
                    task.status == "queued" ->
                        stringResource(R.string.h3_burst_task_queued_desc)
                    task.status == "running" && task.currentSegment > 0 -> {
                        val steps = liveStepProgress
                        if (steps != null && steps.second > 0) {
                            stringResource(R.string.h3_burst_task_running_step, task.currentSegment, task.segments.size, steps.first, steps.second)
                        } else {
                            stringResource(R.string.h3_burst_task_running_segment, task.currentSegment, task.segments.size)
                        }
                    }
                    task.status == "paused" && task.currentSegment > 0 ->
                        stringResource(R.string.h3_burst_task_paused_segment, task.currentSegment, task.segments.size)
                    task.status == "completed" || task.status == "done" ->
                        stringResource(R.string.h3_burst_task_all_done, task.segments.size)
                    task.status == "failed" ->
                        task.errorMessage ?: stringResource(R.string.h3_burst_task_error_generic)
                    else -> stringResource(R.string.h3_burst_task_progress)
                }

                Text(
                    text = segmentDetail,
                    fontSize = 12.sp,
                    color = if (task.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Text(
                    text = "${task.progress}%",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (task.segments.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                     horizontalArrangement = Arrangement.spacedBy(4.dp),
                     verticalAlignment = Alignment.CenterVertically
                 ) {
                     for (i in 1..task.segments.size) {
                         val dotColor = when {
                             i < task.currentSegment || task.status in listOf("completed", "done") -> Color(0xFF4CAF50)
                             i == task.currentSegment && task.status == "running" -> MaterialTheme.colorScheme.primary
                             i == task.currentSegment && task.status == "paused" -> MaterialTheme.colorScheme.secondary
                             i == task.currentSegment && task.status == "failed" -> MaterialTheme.colorScheme.error
                             else -> MaterialTheme.colorScheme.surfaceVariant
                         }
                         // 一条就是一段，点它就是「重跑这一段」。条本身只有 4dp 高，点按区
                         // 上下各撑 8dp——4dp 的目标谁也点不准。
                         Box(
                             modifier = Modifier
                                 .weight(1f)
                                 .height(20.dp)
                                 .clickable(
                                     onClickLabel = stringResource(R.string.h3_burst_retry_pick_a11y, i)
                                 ) { onRetrySegmentAt(i) }
                                 .padding(vertical = 8.dp)
                                 .clip(RoundedCornerShape(2.dp))
                                 .background(dotColor)
                         )
                     }
                 }
                 // 那几条能点这件事，得写出来，否则没人会去点一根进度条。
                 Text(
                     text = stringResource(R.string.h3_burst_retry_pick_hint),
                     fontSize = 11.sp,
                     color = MaterialTheme.colorScheme.onSurfaceVariant,
                     modifier = Modifier.padding(top = 2.dp)
                 )
             }

            // 有几段的起点已经被换掉了：链级摘要只说总数，具体哪几段在明细里。
            if (task.staleSegments > 0) {
                Text(
                    text = stringResource(R.string.h3_burst_stale_summary, task.staleSegments),
                    fontSize = 11.sp,
                    color = Color(0xFFE65100),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            val liveBmp = previewFrame?.bitmap
            if (task.status == "running" && liveBmp != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        bitmap = liveBmp.asImageBitmap(),
                        contentDescription = stringResource(R.string.h3_burst_live_preview),
                        modifier = Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(6.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.h3_burst_live_preview),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val steps = liveStepProgress
                        if (steps != null && steps.second > 0) {
                            Text(
                                text = "${steps.first} / ${steps.second} 步",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                thickness = 0.5.dp
            )

            Spacer(Modifier.height(6.dp))

            // 第一行：跟这条链当前状态有关的动作。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (task.status) {
                    "queued" -> {
                        OutlinedButton(onClick = onStop) {
                            Text(stringResource(R.string.h3_burst_btn_stop))
                        }
                    }
                    "running" -> {
                        Button(onClick = onPause) {
                            Text(stringResource(R.string.h3_burst_btn_pause))
                        }
                        OutlinedButton(onClick = onStop) {
                            Text(stringResource(R.string.h3_burst_btn_stop))
                        }
                    }
                    // 已经按过停止/暂停，服务器还没认账：不再给按钮，改为把「正在停止」写成这一行，
                    // 免得重复点击、也免得看起来像没点上。
                    "stopping", "pausing" -> {
                        Row(
                            modifier = Modifier.height(36.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = statusText,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    "paused" -> {
                        Button(onClick = onResume) {
                            Text(stringResource(R.string.h3_burst_btn_resume))
                        }
                        OutlinedButton(onClick = onStop) {
                            Text(stringResource(R.string.h3_burst_btn_stop))
                        }
                    }
                    "completed", "done" -> {
                        Button(onClick = onViewResult) {
                            Text(stringResource(R.string.h3_burst_btn_view_result))
                        }
                    }
                    else -> {
                        Button(onClick = onRetry) {
                            Text(stringResource(R.string.h3_burst_btn_retry))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (task.archived) {
                    BurstStatusBadge(
                        text = stringResource(R.string.h3_burst_archived_tag),
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // 第二行：管理动作，跟插件侧对齐——重跑本段、复制、归档、删除、明细。
            // 行内要放五个，文字按钮不占位，横向滚动保证小屏不挤成一团。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 不再按状态置灰：链在跑的时候点它会说明为什么不行，比一个点不动也说不出
                // 原因的灰按钮有用。
                TextButton(onClick = onRetrySegment) {
                    Text(stringResource(R.string.h3_burst_btn_retry_segment))
                }
                TextButton(onClick = onCopy) {
                    Text(stringResource(R.string.h3_burst_btn_copy_project))
                }
                TextButton(onClick = onArchive) {
                    Text(
                        stringResource(
                            if (task.archived) R.string.h3_burst_btn_unarchive else R.string.h3_burst_btn_archive
                        )
                    )
                }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.h3_burst_btn_delete_chain)) }
                TextButton(onClick = onDetail) {
                    Text(stringResource(R.string.h3_burst_btn_detail))
                }
            }
        }
    }
}
