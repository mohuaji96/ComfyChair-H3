package sh.hnet.comfychair.burst.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BurstProjectCenterScreen(
    projects: List<BurstProject>,
    tasks: List<BurstTaskSnapshot> = emptyList(),
    unreadable: List<String> = emptyList(),
    activeTasksCount: Int,
    onClose: () -> Unit,
    onOpenTaskManager: () -> Unit,
    onCreateProject: () -> Unit,
    onOpenProject: (String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDeleteProject: (String) -> Unit
) {
    var showHelp by remember { mutableStateOf(false) }
    // 已提交任务可以收起：链一多全展开会盖住整屏。默认展开，行为与以前一致。
    var submittedExpanded by remember { mutableStateOf(true) }
    var projectToRename by remember { mutableStateOf<BurstProject?>(null) }
    var projectToDelete by remember { mutableStateOf<BurstProject?>(null) }

    val submittedProjectIds = remember(tasks) { tasks.map { it.projectId }.toSet() }
    val submittedProjects = remember(projects, submittedProjectIds) {
        projects.filter { it.id in submittedProjectIds }
    }
    val draftProjects = remember(projects, submittedProjectIds) {
        projects.filterNot { it.id in submittedProjectIds }
    }

    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text(stringResource(R.string.h3_burst_help_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.h3_burst_help_intro), fontSize = 13.sp, lineHeight = 19.sp)
                Text(stringResource(R.string.h3_burst_help_assets), fontSize = 13.sp, lineHeight = 19.sp)
                Text(stringResource(R.string.h3_burst_help_audio), fontSize = 13.sp, lineHeight = 19.sp)
                Text(stringResource(R.string.h3_burst_help_segments), fontSize = 13.sp, lineHeight = 19.sp)
                Text(stringResource(R.string.h3_relay_auto_tail), fontSize = 13.sp, lineHeight = 19.sp)
                Text(stringResource(R.string.h3_burst_help_plugin), fontSize = 13.sp, lineHeight = 19.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.h3_got_it)) }
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.h3_burst_title),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.h3_burst_back)
                        )
                    }
                },
                // 顶栏与内容同底色：原来白栏压在浅灰页面上，一条硬边把标题切成另一层。
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                ),
                actions = {
                    // 「?」和「连拍任务管理」并排：说明只讲一次，不占正文位置。
                    IconButton(onClick = { showHelp = true }) {
                        Text(
                            text = "?",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // 淡蓝实心：这是这一页的主要去处，描边按钮混在正文里太轻。
                    Button(
                        onClick = onOpenTaskManager,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(stringResource(R.string.h3_burst_task_manager))
                        if (activeTasksCount > 0) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "$activeTasksCount",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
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
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = stringResource(R.string.h3_burst_my_projects),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.h3_burst_my_projects_sub),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            BurstStatusBadge(
                                text = stringResource(R.string.h3_burst_draft_count, projects.size),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onCreateProject() },
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.h3_burst_create_project),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = stringResource(R.string.h3_burst_create_project_sub),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "›",
                                    fontSize = 22.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Light
                                )
                            }
                        }
                    }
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

            if (projects.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.h3_burst_no_projects),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.h3_burst_no_projects_desc),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = onCreateProject) {
                                Text(stringResource(R.string.h3_burst_create_project))
                            }
                        }
                    }
                }
            } else {
                // 未提交草稿在前：新建的项目还没提交，正是下一步要动的东西；
                // 已提交任务排在后面并且可以收起，链一多也不会把它们压到屏幕外。
                if (draftProjects.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.h3_burst_uncommitted_drafts),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.h3_burst_draft_caption, draftProjects.size),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(draftProjects, key = { it.id }) { project ->
                        ProjectDraftCard(
                            project = project,
                            onOpen = { onOpenProject(project.id) },
                            onDuplicate = { onDuplicateProject(project.id) },
                            onRename = { projectToRename = project },
                            onDelete = { projectToDelete = project }
                        )
                    }
                }

                if (submittedProjects.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { submittedExpanded = !submittedExpanded }
                                .padding(
                                    horizontal = 4.dp,
                                    vertical = if (draftProjects.isNotEmpty()) 10.dp else 2.dp
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.h3_burst_submitted_tasks),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.h3_burst_draft_caption, submittedProjects.size),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // 只用一个箭头表示开合，不额外加按钮，标题行整行可点。
                            Icon(
                                imageVector = if (submittedExpanded) Icons.Filled.KeyboardArrowUp
                                else Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.h3_burst_section_toggle),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (submittedExpanded) {
                        items(submittedProjects, key = { it.id }) { project ->
                            val task = tasks.filter { it.projectId == project.id }.maxByOrNull { it.submittedAt }
                            ProjectDraftCard(
                                project = project,
                                taskStatus = task?.status,
                                taskSegment = task?.currentSegment,
                                taskTotalSegments = task?.totalSegments,
                                onOpen = { onOpenProject(project.id) },
                                onDuplicate = { onDuplicateProject(project.id) },
                                onRename = { projectToRename = project },
                                onDelete = { projectToDelete = project }
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                ) {
                    Text(
                        text = stringResource(R.string.h3_burst_help_isolation),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }

    projectToRename?.let { project ->
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_rename),
            initialValue = project.name,
            label = stringResource(R.string.h3_burst_project_name_label),
            confirmText = stringResource(R.string.h3_burst_save),
            onConfirm = { newName ->
                onRenameProject(project.id, newName)
                projectToRename = null
            },
            onDismiss = { projectToRename = null }
        )
    }

    projectToDelete?.let { project ->
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_delete_project_title),
            message = stringResource(
                R.string.h3_burst_delete_project_msg,
                project.name.ifBlank { stringResource(R.string.h3_burst_new_project_name) }
            ),
            confirmText = stringResource(R.string.h3_burst_delete),
            onConfirm = {
                onDeleteProject(project.id)
                projectToDelete = null
            },
            onDismiss = { projectToDelete = null },
            danger = true
        )
    }
}

@Composable
private fun ProjectDraftCard(
    project: BurstProject,
    taskStatus: String? = null,
    taskSegment: Int? = null,
    taskTotalSegments: Int? = null,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val formattedTime = remember(project.updatedAt) {
        timeFormat.format(Date(project.updatedAt))
    }

    val (badgeText, badgeContainer, badgeContent) = when (taskStatus) {
        "queued" -> Triple(
            stringResource(R.string.h3_burst_status_queued),
            Color(0xFFFFF3E0),
            Color(0xFFE65100)
        )
        "running" -> {
            val segText = if (taskSegment != null && taskTotalSegments != null && taskTotalSegments > 0) " $taskSegment/$taskTotalSegments" else ""
            Triple(
                stringResource(R.string.h3_burst_status_running) + segText,
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        "completed", "done" -> Triple(
            stringResource(R.string.h3_burst_status_completed),
            Color(0xFFE8F5E9),
            Color(0xFF2E7D32)
        )
        "paused" -> Triple(
            stringResource(R.string.h3_burst_status_paused),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        "failed" -> Triple(
            stringResource(R.string.h3_burst_status_failed),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        else -> Triple(
            stringResource(R.string.h3_burst_badge_draft),
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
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
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = project.name.trim().ifBlank {
                            stringResource(R.string.h3_burst_new_project_name)
                        }.take(1),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.name.ifBlank { stringResource(R.string.h3_burst_new_project_name) },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = formattedTime,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BurstStatusBadge(
                    text = badgeText,
                    containerColor = badgeContainer,
                    contentColor = badgeContent
                )
            }

            Spacer(Modifier.height(10.dp))

            val isZh = Locale.getDefault().language.startsWith("zh")
            val totalSeconds = project.segments.sumOf { it.durationSeconds }
            val totalDurationText = formatBurstDuration(totalSeconds, isZh)

            Text(
                text = stringResource(
                    R.string.h3_burst_project_stats,
                    project.segments.size,
                    project.publicAssetIds.size,
                    totalDurationText
                ),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                thickness = 0.5.dp
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onOpen) {
                    Text(stringResource(R.string.h3_burst_continue_edit))
                }
                TextButton(onClick = onDuplicate) {
                    Text(stringResource(R.string.h3_burst_duplicate))
                }
                TextButton(onClick = onRename) {
                    Text(stringResource(R.string.h3_burst_rename))
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.h3_burst_delete))
                }
            }
        }
    }
}
