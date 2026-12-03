package sh.hnet.comfychair.burst.ui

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
    var taskToDelete by remember { mutableStateOf<BurstTaskSnapshot?>(null) }
    var deleteOutputs by remember { mutableStateOf(false) }
    var retryTarget by remember { mutableStateOf<BurstTaskSnapshot?>(null) }
    var detailTarget by remember { mutableStateOf<BurstTaskSnapshot?>(null) }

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
                navigationIcon = {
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
                            onRetrySegment = { retryTarget = task },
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
                            onRetrySegment = { retryTarget = task },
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

    retryTarget?.let { task ->
        // 段号取当前卡住的那一段；插件自己也知道该不该连带重跑后续段，这里只是把选择交上去。
        val index = task.currentSegment.coerceAtLeast(1)
        AlertDialog(
            onDismissRequest = { retryTarget = null },
            title = { Text(stringResource(R.string.h3_burst_retry_segment_title, index)) },
            text = { Text(stringResource(R.string.h3_burst_retry_segment_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    onRetrySegment(task.id, index, "target_only")
                    retryTarget = null
                }) { Text(stringResource(R.string.h3_burst_retry_target_only)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    onRetrySegment(task.id, index, "target_and_following")
                    retryTarget = null
                }) { Text(stringResource(R.string.h3_burst_retry_and_following)) }
            }
        )
    }

    detailTarget?.let {
        BurstDetailDialog(
            detail = detail,
            loading = detailLoading,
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
                            Text(
                                text = stringResource(R.string.h3_burst_detail_segment, row.index),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = row.state + listOfNotNull(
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
    onRetrySegment: () -> Unit,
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

    val statusText = when (task.status) {
        "queued" -> stringResource(R.string.h3_burst_status_queued)
        "running" -> stringResource(R.string.h3_burst_status_running)
        "paused" -> stringResource(R.string.h3_burst_status_paused)
        "completed", "done" -> stringResource(R.string.h3_burst_status_completed)
        "failed" -> stringResource(R.string.h3_burst_status_failed)
        "stopped" -> stringResource(R.string.h3_burst_status_stopped)
        // 这两档以前根本没有记录，现在有：提交中断的、以及服务器上找不到也说不清结果的。
        // 它们必须能重新提交，否则只能在列表里删掉，把「到底交没交上去」一起删掉。
        "submitting" -> stringResource(R.string.h3_burst_status_submitting)
        "unknown" -> stringResource(R.string.h3_burst_status_unknown)
        // 按了停止/暂停到服务器认账之间那几秒：服务器还在报 running，但按钮点过了。
        // 没有这两档时界面一动不动，看起来就是「点了没反应」。
        "stopping" -> stringResource(R.string.h3_burst_status_stopping)
        "pausing" -> stringResource(R.string.h3_burst_status_pausing)
        else -> task.status
    }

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
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(dotColor)
                        )
                    }
                }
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
                TextButton(
                    onClick = onRetrySegment,
                    enabled = task.status !in setOf("stopping", "pausing")
                ) { Text(stringResource(R.string.h3_burst_btn_retry_segment)) }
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
