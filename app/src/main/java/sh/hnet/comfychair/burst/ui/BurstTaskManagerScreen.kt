package sh.hnet.comfychair.burst.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import java.text.SimpleDateFormat
import java.util.*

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
    onDeleteTask: (String) -> Unit,
    onViewResult: (BurstTaskSnapshot) -> Unit
) {
    var taskToDelete by remember { mutableStateOf<BurstTaskSnapshot?>(null) }

    val activeTasks = remember(tasks) {
        tasks.filter { it.status == "running" || it.status == "queued" || it.status == "paused" || it.status == "submitting" }
    }
    val finishedTasks = remember(tasks) {
        tasks.filterNot { it.status == "running" || it.status == "queued" || it.status == "paused" || it.status == "submitting" }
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
                            onDelete = { taskToDelete = task },
                            onViewResult = { onViewResult(task) }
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
                            onDelete = { taskToDelete = task },
                            onViewResult = { onViewResult(task) }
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
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_remove_task_title),
            message = stringResource(R.string.h3_burst_remove_task_msg),
            confirmText = stringResource(R.string.h3_remove),
            onConfirm = {
                onDeleteTask(task.id)
                taskToDelete = null
            },
            onDismiss = { taskToDelete = null },
            danger = true
        )
    }
}

@Composable
private fun TaskCard(
    task: BurstTaskSnapshot,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onViewResult: () -> Unit
) {
    val previewFrame by H3SamplingPreviewState.frame.collectAsState()
    val liveStepProgress by H3SamplingPreviewState.stepProgress.collectAsState()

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
        else -> task.status
    }

    val (badgeContainer, badgeContent) = when (task.status) {
        "completed", "done" -> Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        "failed", "unknown" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        "running" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "queued" -> Color(0xFFFFF3E0) to Color(0xFFE65100)
        "paused", "submitting" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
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
                    "paused" -> {
                        Button(onClick = onResume) {
                            Text(stringResource(R.string.h3_burst_btn_resume))
                        }
                        OutlinedButton(onClick = onStop) {
                            Text(stringResource(R.string.h3_burst_btn_stop))
                        }
                    }
                    "failed", "stopped", "unknown", "submitting" -> {
                        Button(onClick = onRetry) {
                            Text(stringResource(R.string.h3_burst_btn_retry))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(stringResource(R.string.h3_burst_btn_remove_record))
                        }
                    }
                    "completed", "done" -> {
                        Button(onClick = onViewResult) {
                            Text(stringResource(R.string.h3_burst_btn_view_result))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDelete) {
                            Text(stringResource(R.string.h3_burst_btn_remove_record))
                        }
                    }
                }
            }
        }
    }
}
