package sh.hnet.comfychair.burst.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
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
import sh.hnet.comfychair.WorkflowManager
import sh.hnet.comfychair.burst.model.BurstChapter
import sh.hnet.comfychair.burst.model.BurstNumbering
import sh.hnet.comfychair.burst.model.BurstProgress
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstSeries
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import java.text.SimpleDateFormat
import java.util.*

/** 项目中心逐级钻取：首页 → 剧集列表 → 剧集详情 → 章节详情 → 编辑器；配置页整页接管。 */
sealed interface BurstCenterRoute {
    data object Home : BurstCenterRoute
    data object SeriesList : BurstCenterRoute
    data class SeriesDetail(val seriesId: String) : BurstCenterRoute
    data class ChapterDetail(val seriesId: String, val chapterId: String) : BurstCenterRoute
    data class SeriesConfig(val seriesId: String, val fromList: Boolean = false) : BurstCenterRoute
    data class ChapterConfig(val seriesId: String, val chapterId: String) : BurstCenterRoute
}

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
    onDeleteProject: (String) -> Unit,
    series: List<BurstSeries> = emptyList(),
    store: BurstProjectStore,
    route: BurstCenterRoute = BurstCenterRoute.Home,
    onRouteChange: (BurstCenterRoute) -> Unit = {},
    numberRanges: Map<String, Pair<Int, Int>> = emptyMap(),
    projectCounts: Map<String, BurstProgress.Count> = emptyMap(),
    chapterCounts: Map<String, BurstProgress.Count> = emptyMap(),
    seriesCounts: Map<String, BurstProgress.Count> = emptyMap(),
    onCreateSeries: (String) -> Unit = {},
    onRenameSeries: (String, String) -> Unit = { _, _ -> },
    onDeleteSeries: (String) -> Unit = {},
    onCreateChapter: (String, String) -> Unit = { _, _ -> },
    onRenameChapter: (String, String, String) -> Unit = { _, _, _ -> },
    onDeleteChapter: (String, String) -> Unit = { _, _ -> },
    onCreateProjectInChapter: (String, String) -> Unit = { _, _ -> },
    onMoveProject: (String, String, String) -> Unit = { _, _, _ -> },
    onSetStartNumber: (String, Int?) -> Unit = { _, _ -> },
    onUpdateSeriesConfig: (BurstSeries) -> Unit = {},
    onUpdateChapterConfig: (String, BurstChapter) -> Unit = { _, _ -> },
    onRestoreFollowParent: (String) -> Unit = {}
) {
    var showHelp by remember { mutableStateOf(false) }
    // 已提交任务可以收起：链一多全展开会盖住整屏。默认展开，行为与以前一致。
    var submittedExpanded by remember { mutableStateOf(true) }
    var projectToRename by remember { mutableStateOf<BurstProject?>(null) }
    var projectToDelete by remember { mutableStateOf<BurstProject?>(null) }
    var projectToMove by remember { mutableStateOf<BurstProject?>(null) }
    var projectToSetStart by remember { mutableStateOf<BurstProject?>(null) }
    var projectToReapplyParent by remember { mutableStateOf<BurstProject?>(null) }

    var showCreateSeries by remember { mutableStateOf(false) }
    var seriesToRename by remember { mutableStateOf<BurstSeries?>(null) }
    var seriesToDelete by remember { mutableStateOf<BurstSeries?>(null) }
    var chapterToCreateFor by remember { mutableStateOf<BurstSeries?>(null) }
    var chapterToRename by remember { mutableStateOf<Pair<BurstSeries, BurstChapter>?>(null) }
    var chapterToDelete by remember { mutableStateOf<Pair<BurstSeries, BurstChapter>?>(null) }

    val chapterIds = remember(series) { series.flatMap { s -> s.chapters.map { it.id } }.toSet() }
    val submittedProjectIds = remember(tasks) { tasks.map { it.projectId }.toSet() }
    val standaloneProjects = remember(projects, chapterIds) {
        projects.filter { it.chapterId.isBlank() || it.chapterId !in chapterIds }
    }
    val submittedProjects = remember(standaloneProjects, submittedProjectIds) {
        standaloneProjects.filter { it.id in submittedProjectIds }
    }
    val draftProjects = remember(standaloneProjects, submittedProjectIds) {
        standaloneProjects.filterNot { it.id in submittedProjectIds }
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

    // 配置页整页接管：直接复用项目编辑器的配置区块，不套列表页的顶栏。
    when (route) {
        is BurstCenterRoute.SeriesConfig -> {
            val fromList = route.fromList
            val s = series.firstOrNull { it.id == route.seriesId }
            if (s == null) {
                LaunchedEffect(route) { onRouteChange(BurstCenterRoute.SeriesList) }
            } else {
                BurstGroupConfigScreen(
                    series = s,
                    chapter = null,
                    store = store,
                    onBack = {
                        onRouteChange(
                            if (fromList) BurstCenterRoute.SeriesList
                            else BurstCenterRoute.SeriesDetail(s.id)
                        )
                    },
                    onSaveSeries = onUpdateSeriesConfig,
                    onSaveChapter = { _, _ -> }
                )
            }
        }
        is BurstCenterRoute.ChapterConfig -> {
            val s = series.firstOrNull { it.id == route.seriesId }
            val ch = s?.chapters?.firstOrNull { it.id == route.chapterId }
            if (s == null || ch == null) {
                LaunchedEffect(route) {
                    onRouteChange(
                        if (s != null) BurstCenterRoute.SeriesDetail(s.id) else BurstCenterRoute.SeriesList
                    )
                }
            } else {
                BurstGroupConfigScreen(
                    series = s,
                    chapter = ch,
                    store = store,
                    onBack = { onRouteChange(BurstCenterRoute.ChapterDetail(s.id, ch.id)) },
                    onSaveSeries = onUpdateSeriesConfig,
                    onSaveChapter = { s2, ch2 -> onUpdateChapterConfig(s2.id, ch2) }
                )
            }
        }
        else -> {
            val detailSeries = (route as? BurstCenterRoute.SeriesDetail)?.let { r ->
                series.firstOrNull { it.id == r.seriesId }
            }
            val chapterSeries = (route as? BurstCenterRoute.ChapterDetail)?.let { r ->
                series.firstOrNull { it.id == r.seriesId }
            }
            val detailChapter = (route as? BurstCenterRoute.ChapterDetail)?.let { r ->
                chapterSeries?.chapters?.firstOrNull { it.id == r.chapterId }
            }

            // 指向的剧集 / 章节已经不在了（被删掉）：退回上一层，不留在空页上。
            if (route is BurstCenterRoute.SeriesDetail && detailSeries == null) {
                LaunchedEffect(route) { onRouteChange(BurstCenterRoute.SeriesList) }
            }
            if (route is BurstCenterRoute.ChapterDetail && (chapterSeries == null || detailChapter == null)) {
                LaunchedEffect(route) {
                    onRouteChange(
                        if (chapterSeries != null) BurstCenterRoute.SeriesDetail(chapterSeries.id)
                        else BurstCenterRoute.SeriesList
                    )
                }
            }

            val title: String
            val subtitle: String
            val actionLabel: String?
            var action: (() -> Unit)? = null
            val backAction: () -> Unit
            when (route) {
                BurstCenterRoute.Home -> {
                    title = stringResource(R.string.h3_burst_title)
                    subtitle = ""
                    actionLabel = null
                    backAction = onClose
                }
                BurstCenterRoute.SeriesList -> {
                    title = stringResource(R.string.h3_burst_series_section)
                    subtitle = ""
                    actionLabel = stringResource(R.string.h3_burst_new_series)
                    action = { showCreateSeries = true }
                    backAction = { onRouteChange(BurstCenterRoute.Home) }
                }
                is BurstCenterRoute.SeriesDetail -> {
                    title = detailSeries?.name?.ifBlank { stringResource(R.string.h3_burst_series_section) }.orEmpty()
                    val c = detailSeries?.let { seriesCounts[it.id] }
                    subtitle = if (detailSeries != null && c != null) {
                        stringResource(R.string.h3_burst_series_detail_sub, c.completed, c.total)
                    } else ""
                    actionLabel = stringResource(R.string.h3_burst_add_chapter)
                    action = { detailSeries?.let { chapterToCreateFor = it } }
                    backAction = { onRouteChange(BurstCenterRoute.SeriesList) }
                }
                is BurstCenterRoute.ChapterDetail -> {
                    title = detailChapter?.name?.ifBlank { stringResource(R.string.h3_burst_chapter_name) }.orEmpty()
                    val c = detailChapter?.let { chapterCounts[it.id] }
                    subtitle = if (detailChapter != null && c != null && chapterSeries != null) {
                        stringResource(
                            R.string.h3_burst_chapter_detail_sub,
                            chapterSeries.name.ifBlank { stringResource(R.string.h3_burst_series_section) },
                            c.completed,
                            c.total
                        )
                    } else ""
                    actionLabel = stringResource(R.string.h3_burst_add_project)
                    action = {
                        if (chapterSeries != null && detailChapter != null) {
                            onCreateProjectInChapter(chapterSeries.id, detailChapter.id)
                        }
                    }
                    backAction = {
                        if (chapterSeries != null) onRouteChange(BurstCenterRoute.SeriesDetail(chapterSeries.id))
                        else onRouteChange(BurstCenterRoute.SeriesList)
                    }
                }
                else -> {
                    title = stringResource(R.string.h3_burst_title)
                    subtitle = ""
                    actionLabel = null
                    backAction = onClose
                }
            }

            BackHandler(enabled = route != BurstCenterRoute.Home) { backAction() }

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = title,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = backAction) {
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
                            if (route == BurstCenterRoute.Home) {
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
                            } else if (actionLabel != null) {
                                Button(
                                    onClick = { action?.invoke() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Text(actionLabel)
                                }
                            }
                        }
                    )
                }
            ) { paddingValues ->
                val contentModifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp)
                when (route) {
                    BurstCenterRoute.Home -> HomeList(
                        modifier = contentModifier,
                        draftProjects = draftProjects,
                        submittedProjects = submittedProjects,
                        tasks = tasks,
                        submittedExpanded = submittedExpanded,
                        onToggleSubmitted = { submittedExpanded = !submittedExpanded },
                        series = series,
                        seriesCounts = seriesCounts,
                        unreadable = unreadable,
                        projectCounts = projectCounts,
                        numberRanges = numberRanges,
                        onCreateProject = onCreateProject,
                        onOpenSeries = { onRouteChange(BurstCenterRoute.SeriesList) },
                        onOpenProject = onOpenProject,
                        onDuplicateProject = onDuplicateProject,
                        onRenameProject = { projectToRename = it },
                        onDeleteProject = { projectToDelete = it },
                        onMoveProject = { projectToMove = it }
                    )
                    BurstCenterRoute.SeriesList -> SeriesListContent(
                        modifier = contentModifier,
                        series = series,
                        projects = projects,
                        seriesCounts = seriesCounts,
                        onOpenSeries = { onRouteChange(BurstCenterRoute.SeriesDetail(it.id)) },
                        onConfigSeries = { onRouteChange(BurstCenterRoute.SeriesConfig(it.id, fromList = true)) },
                        onRenameSeries = { seriesToRename = it },
                        onDeleteSeries = { seriesToDelete = it },
                        onCreateSeries = { showCreateSeries = true }
                    )
                    is BurstCenterRoute.SeriesDetail -> if (detailSeries != null) {
                        SeriesDetailContent(
                            modifier = contentModifier,
                            series = detailSeries,
                            projects = projects,
                            seriesCounts = seriesCounts,
                            chapterCounts = chapterCounts,
                            onOpenChapter = { onRouteChange(BurstCenterRoute.ChapterDetail(detailSeries.id, it.id)) },
                            onConfigSeries = { onRouteChange(BurstCenterRoute.SeriesConfig(detailSeries.id)) },
                            onConfigChapter = { onRouteChange(BurstCenterRoute.ChapterConfig(detailSeries.id, it.id)) },
                            onRenameChapter = { chapterToRename = detailSeries to it },
                            onDeleteChapter = { chapterToDelete = detailSeries to it },
                            onCreateChapter = { chapterToCreateFor = detailSeries }
                        )
                    }
                    is BurstCenterRoute.ChapterDetail -> if (chapterSeries != null && detailChapter != null) {
                        ChapterDetailContent(
                            modifier = contentModifier,
                            series = chapterSeries,
                            chapter = detailChapter,
                            projects = projects,
                            tasks = tasks,
                            projectCounts = projectCounts,
                            numberRanges = numberRanges,
                            onOpenProject = onOpenProject,
                            onDuplicateProject = onDuplicateProject,
                            onRenameProject = { projectToRename = it },
                            onDeleteProject = { projectToDelete = it },
                            onMoveProject = { projectToMove = it },
                            onSetStartNumber = { projectToSetStart = it },
                            onRestoreFollowParent = { projectId ->
                                projectToReapplyParent = projects.firstOrNull { it.id == projectId }
                            },
                            onCreateProject = { onCreateProjectInChapter(chapterSeries.id, detailChapter.id) }
                        )
                    }
                    else -> {}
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

    if (showCreateSeries) {
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_new_series),
            initialValue = "",
            label = stringResource(R.string.h3_burst_series_name),
            confirmText = stringResource(R.string.h3_burst_create),
            onConfirm = { name ->
                onCreateSeries(name)
                showCreateSeries = false
            },
            onDismiss = { showCreateSeries = false }
        )
    }

    seriesToRename?.let { s ->
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_rename),
            initialValue = s.name,
            label = stringResource(R.string.h3_burst_series_name),
            confirmText = stringResource(R.string.h3_burst_save),
            onConfirm = { name ->
                onRenameSeries(s.id, name)
                seriesToRename = null
            },
            onDismiss = { seriesToRename = null }
        )
    }

    seriesToDelete?.let { s ->
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_delete_series_title),
            message = stringResource(R.string.h3_burst_delete_series_msg, s.name),
            confirmText = stringResource(R.string.h3_burst_delete),
            onConfirm = {
                onDeleteSeries(s.id)
                seriesToDelete = null
            },
            onDismiss = { seriesToDelete = null },
            danger = true
        )
    }

    chapterToCreateFor?.let { s ->
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_add_chapter),
            initialValue = "",
            label = stringResource(R.string.h3_burst_chapter_name),
            confirmText = stringResource(R.string.h3_burst_create),
            onConfirm = { name ->
                onCreateChapter(s.id, name)
                chapterToCreateFor = null
            },
            onDismiss = { chapterToCreateFor = null }
        )
    }

    chapterToRename?.let { (s, ch) ->
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_rename),
            initialValue = ch.name,
            label = stringResource(R.string.h3_burst_chapter_name),
            confirmText = stringResource(R.string.h3_burst_save),
            onConfirm = { name ->
                onRenameChapter(s.id, ch.id, name)
                chapterToRename = null
            },
            onDismiss = { chapterToRename = null }
        )
    }

    chapterToDelete?.let { (s, ch) ->
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_delete_chapter_title),
            message = stringResource(R.string.h3_burst_delete_chapter_msg, ch.name),
            confirmText = stringResource(R.string.h3_burst_delete),
            onConfirm = {
                onDeleteChapter(s.id, ch.id)
                chapterToDelete = null
            },
            onDismiss = { chapterToDelete = null },
            danger = true
        )
    }

    projectToMove?.let { project ->
        AlertDialog(
            onDismissRequest = { projectToMove = null },
            title = {
                Text(
                    stringResource(R.string.h3_burst_move_project_title),
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                val movable = series.flatMap { s ->
                    s.chapters
                        .filter { ch -> ch.id != project.chapterId }
                        .map { ch -> s to ch }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (movable.isEmpty()) {
                        Text(
                            text = stringResource(R.string.h3_burst_move_no_chapters),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                        )
                    }
                    movable.forEach { (s, ch) ->
                        Text(
                            text = "${s.name.ifBlank { stringResource(R.string.h3_burst_series_section) }} / ${ch.name.ifBlank { stringResource(R.string.h3_burst_chapter_name) }}",
                            fontSize = 14.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onMoveProject(project.id, s.id, ch.id)
                                    projectToMove = null
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        )
                    }
                    if (project.chapterId.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.h3_burst_move_to_standalone),
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onMoveProject(project.id, "", "")
                                    projectToMove = null
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { projectToMove = null }) {
                    Text(stringResource(R.string.h3_cancel))
                }
            }
        )
    }

    projectToSetStart?.let { project ->
        BurstInputDialog(
            title = stringResource(R.string.h3_burst_set_start_number),
            initialValue = project.manualStartNumber?.toString() ?: "",
            label = stringResource(R.string.h3_burst_start_number_label),
            confirmText = stringResource(R.string.h3_burst_save),
            onConfirm = { text ->
                onSetStartNumber(project.id, text.trim().toIntOrNull())
                projectToSetStart = null
            },
            onDismiss = { projectToSetStart = null }
        )
    }

    projectToReapplyParent?.let { project ->
        BurstConfirmDialog(
            title = stringResource(R.string.h3_burst_reapply_parent_title),
            message = stringResource(R.string.h3_burst_reapply_parent_msg),
            confirmText = stringResource(R.string.h3_burst_reapply_parent_confirm),
            onConfirm = {
                onRestoreFollowParent(project.id)
                projectToReapplyParent = null
            },
            onDismiss = { projectToReapplyParent = null }
        )
    }
}

@Composable
private fun HomeList(
    modifier: Modifier,
    draftProjects: List<BurstProject>,
    submittedProjects: List<BurstProject>,
    tasks: List<BurstTaskSnapshot>,
    submittedExpanded: Boolean,
    onToggleSubmitted: () -> Unit,
    series: List<BurstSeries>,
    seriesCounts: Map<String, BurstProgress.Count>,
    unreadable: List<String>,
    projectCounts: Map<String, BurstProgress.Count>,
    numberRanges: Map<String, Pair<Int, Int>>,
    onCreateProject: () -> Unit,
    onOpenSeries: () -> Unit,
    onOpenProject: (String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onRenameProject: (BurstProject) -> Unit,
    onDeleteProject: (BurstProject) -> Unit,
    onMoveProject: (BurstProject) -> Unit
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(Modifier.height(2.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onCreateProject() },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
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

        item {
            val totalSegments = seriesCounts.values.sumOf { it.total }
            val doneSegments = seriesCounts.values.sumOf { it.completed }
            SeriesEntryCard(
                seriesCount = series.size,
                totalSegments = totalSegments,
                doneSegments = doneSegments,
                onClick = onOpenSeries
            )
        }

        if (draftProjects.isNotEmpty()) {
            item { SectionLabel(stringResource(R.string.h3_burst_uncommitted_drafts)) }
            items(draftProjects, key = { it.id }) { project ->
                ProjectCard(
                    project = project,
                    task = null,
                    rangeLabel = null,
                    progress = projectCounts[project.id],
                    onOpen = { onOpenProject(project.id) },
                    onDuplicate = { onDuplicateProject(project.id) },
                    onRename = { onRenameProject(project) },
                    onDelete = { onDeleteProject(project) },
                    onMove = { onMoveProject(project) },
                    onSetStart = null,
                    onRestoreFollow = null
                )
            }
        }

        if (submittedProjects.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleSubmitted() }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.h3_burst_submitted_tasks),
                            fontSize = 13.sp,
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
                    ProjectCard(
                        project = project,
                        task = tasks.filter { it.projectId == project.id }.maxByOrNull { it.submittedAt },
                        rangeLabel = null,
                        progress = projectCounts[project.id],
                        onOpen = { onOpenProject(project.id) },
                        onDuplicate = { onDuplicateProject(project.id) },
                        onRename = { onRenameProject(project) },
                        onDelete = { onDeleteProject(project) },
                        onMove = { onMoveProject(project) },
                        onSetStart = null,
                        onRestoreFollow = null
                    )
                }
            }
        }

        if (draftProjects.isEmpty() && submittedProjects.isEmpty() && series.isEmpty()) {
            item {
                EmptyCard(
                    icon = Icons.Outlined.Folder,
                    title = stringResource(R.string.h3_burst_no_projects),
                    desc = stringResource(R.string.h3_burst_no_projects_desc),
                    actionLabel = null,
                    onAction = null
                )
            }
        }

        if (unreadable.isNotEmpty()) item { UnreadableCard(unreadable.size) }
        item { HelpFooter() }
    }
}

@Composable
private fun SeriesEntryCard(
    seriesCount: Int,
    totalSegments: Int,
    doneSegments: Int,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.h3_burst_series_section),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (seriesCount > 0) {
                        stringResource(
                            R.string.h3_burst_series_entry_summary,
                            seriesCount, totalSegments, doneSegments
                        )
                    } else {
                        stringResource(R.string.h3_burst_series_entry_empty)
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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

@Composable
private fun SeriesListContent(
    modifier: Modifier,
    series: List<BurstSeries>,
    projects: List<BurstProject>,
    seriesCounts: Map<String, BurstProgress.Count>,
    onOpenSeries: (BurstSeries) -> Unit,
    onConfigSeries: (BurstSeries) -> Unit,
    onRenameSeries: (BurstSeries) -> Unit,
    onDeleteSeries: (BurstSeries) -> Unit,
    onCreateSeries: () -> Unit
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (series.isEmpty()) {
            item {
                Spacer(Modifier.height(2.dp))
                EmptyCard(
                    icon = Icons.Outlined.Folder,
                    title = stringResource(R.string.h3_burst_series_empty),
                    desc = stringResource(R.string.h3_burst_series_empty_desc),
                    actionLabel = stringResource(R.string.h3_burst_new_series),
                    onAction = onCreateSeries
                )
            }
        } else {
            items(series, key = { it.id }) { s ->
                val chapterIds = s.chapters.map { it.id }.toSet()
                val projectCount = projects.count { it.seriesId == s.id && it.chapterId in chapterIds }
                val count = seriesCounts[s.id]
                GroupRowCard(
                    title = s.name.ifBlank { stringResource(R.string.h3_burst_series_section) },
                    subtitle = stringResource(
                        R.string.h3_burst_series_line,
                        s.chapters.size, projectCount, count?.total ?: 0
                    ),
                    count = count,
                    leading = {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    onClick = { onOpenSeries(s) },
                    menu = {
                        MoreMenu { dismiss ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.h3_burst_config)) },
                                onClick = { dismiss(); onConfigSeries(s) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.h3_burst_rename)) },
                                onClick = { dismiss(); onRenameSeries(s) }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.h3_burst_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = { dismiss(); onDeleteSeries(s) }
                            )
                        }
                    }
                )
            }
        }
        item { HelpFooter() }
    }
}

@Composable
private fun SeriesDetailContent(
    modifier: Modifier,
    series: BurstSeries,
    projects: List<BurstProject>,
    seriesCounts: Map<String, BurstProgress.Count>,
    chapterCounts: Map<String, BurstProgress.Count>,
    onOpenChapter: (BurstChapter) -> Unit,
    onConfigSeries: () -> Unit,
    onConfigChapter: (BurstChapter) -> Unit,
    onRenameChapter: (BurstChapter) -> Unit,
    onDeleteChapter: (BurstChapter) -> Unit,
    onCreateChapter: () -> Unit
) {
    val chapterIds = series.chapters.map { it.id }.toSet()
    val projectCount = projects.count { it.seriesId == series.id && it.chapterId in chapterIds }
    val count = seriesCounts[series.id] ?: BurstProgress.Count(0, 0)
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(Modifier.height(2.dp))
            SeriesProgressCard(
                chapterCount = series.chapters.size,
                projectCount = projectCount,
                count = count
            )
        }
        item { SeriesSummaryCard(series = series, onConfig = onConfigSeries) }
        item { SectionLabel(stringResource(R.string.h3_burst_chapters_section)) }
        if (series.chapters.isEmpty()) {
            item {
                EmptyCard(
                    icon = Icons.Outlined.Description,
                    title = stringResource(R.string.h3_burst_chapters_empty),
                    desc = stringResource(R.string.h3_burst_chapters_empty_desc),
                    actionLabel = stringResource(R.string.h3_burst_add_chapter),
                    onAction = onCreateChapter
                )
            }
        } else {
            itemsIndexed(series.chapters, key = { _, ch -> ch.id }) { index, ch ->
                val chProjects = projects.count { it.chapterId == ch.id }
                val chCount = chapterCounts[ch.id]
                GroupRowCard(
                    title = ch.name.ifBlank { stringResource(R.string.h3_burst_chapter_name) },
                    subtitle = stringResource(
                        R.string.h3_burst_chapter_line,
                        chProjects, chCount?.total ?: 0
                    ),
                    count = chCount,
                    leading = {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = String.format(Locale.US, "%02d", index + 1),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    },
                    onClick = { onOpenChapter(ch) },
                    menu = {
                        MoreMenu { dismiss ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.h3_burst_config)) },
                                onClick = { dismiss(); onConfigChapter(ch) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.h3_burst_rename)) },
                                onClick = { dismiss(); onRenameChapter(ch) }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.h3_burst_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = { dismiss(); onDeleteChapter(ch) }
                            )
                        }
                    }
                )
            }
        }
        item { HelpFooter() }
    }
}

@Composable
private fun ChapterDetailContent(
    modifier: Modifier,
    series: BurstSeries,
    chapter: BurstChapter,
    projects: List<BurstProject>,
    tasks: List<BurstTaskSnapshot>,
    projectCounts: Map<String, BurstProgress.Count>,
    numberRanges: Map<String, Pair<Int, Int>>,
    onOpenProject: (String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onRenameProject: (BurstProject) -> Unit,
    onDeleteProject: (BurstProject) -> Unit,
    onMoveProject: (BurstProject) -> Unit,
    onSetStartNumber: (BurstProject) -> Unit,
    onRestoreFollowParent: (String) -> Unit,
    onCreateProject: () -> Unit
) {
    val chapterProjects = remember(projects, chapter.id) {
        projects.filter { it.chapterId == chapter.id }
            .sortedWith(compareBy({ it.chapterOrder }, { it.createdAt }))
    }
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (chapterProjects.isEmpty()) {
            item {
                Spacer(Modifier.height(2.dp))
                EmptyCard(
                    icon = Icons.Outlined.Description,
                    title = stringResource(R.string.h3_burst_chapter_empty),
                    desc = stringResource(R.string.h3_burst_chapter_empty_desc),
                    actionLabel = stringResource(R.string.h3_burst_add_project),
                    onAction = onCreateProject
                )
            }
        } else {
            items(chapterProjects, key = { it.id }) { project ->
                val task = tasks.filter { it.projectId == project.id }
                    .maxByOrNull { it.submittedAt }
                val range = numberRanges[project.id]
                ProjectCard(
                    project = project,
                    task = task,
                    rangeLabel = range?.let { BurstNumbering.rangeLabel(it.first, it.second) },
                    rangeStart = range?.first,
                    progress = projectCounts[project.id],
                    onOpen = { onOpenProject(project.id) },
                    onDuplicate = { onDuplicateProject(project.id) },
                    onRename = { onRenameProject(project) },
                    onDelete = { onDeleteProject(project) },
                    onMove = { onMoveProject(project) },
                    onSetStart = { onSetStartNumber(project) },
                    onRestoreFollow = if (project.chapterId.isNotBlank()) {
                        { onRestoreFollowParent(project.id) }
                    } else null
                )
            }
        }
        item { HelpFooter() }
    }
}

@Composable
private fun GroupRowCard(
    title: String,
    subtitle: String,
    count: BurstProgress.Count?,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    menu: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leading()
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (count != null) {
                        Spacer(Modifier.height(7.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(
                                progress = {
                                    if (count.total > 0) count.completed.toFloat() / count.total else 0f
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.h3_burst_progress_count,
                                    count.completed, count.total
                                ),
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
                menu()
            }
        }
    }
}

@Composable
private fun SeriesProgressCard(
    chapterCount: Int,
    projectCount: Int,
    count: BurstProgress.Count
) {
    val pct = BurstProgress.percent(count)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.h3_burst_progress_title),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = stringResource(R.string.h3_burst_progress_percent, pct),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(13.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProgressStat(stringResource(R.string.h3_burst_progress_chapters), chapterCount, Modifier.weight(1f))
                StatDivider()
                ProgressStat(stringResource(R.string.h3_burst_progress_projects), projectCount, Modifier.weight(1f))
                StatDivider()
                ProgressStat(stringResource(R.string.h3_burst_progress_segments), count.total, Modifier.weight(1f))
            }
            Spacer(Modifier.height(13.dp))
            LinearProgressIndicator(
                progress = { if (count.total > 0) count.completed.toFloat() / count.total else 0f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.h3_burst_progress_done, count.completed),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.h3_burst_progress_left,
                        (count.total - count.completed).coerceAtLeast(0)
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProgressStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "$value",
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 26.sp
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(34.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    )
}

@Composable
private fun SeriesSummaryCard(series: BurstSeries, onConfig: () -> Unit) {
    val workflowName = remember(series.workflowId) {
        WorkflowManager.getWorkflowById(series.workflowId)?.name
    } ?: stringResource(R.string.h3_burst_no_workflow)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.h3_burst_series_config_title),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.h3_burst_series_config_sub),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onConfig) {
                    Text(stringResource(R.string.h3_burst_config))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = listOf(
                    stringResource(R.string.h3_burst_config_chip_assets, series.publicAssetIds.size),
                    stringResource(R.string.h3_burst_config_chip_audios, series.publicAudioIds.size),
                    stringResource(R.string.h3_burst_config_chip_duration, series.defaultParams.durationSeconds),
                    stringResource(R.string.h3_burst_config_chip_workflow, workflowName)
                ).joinToString(" · "),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun ProjectCard(
    project: BurstProject,
    task: BurstTaskSnapshot?,
    rangeLabel: String?,
    progress: BurstProgress.Count?,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMove: (() -> Unit)?,
    onSetStart: (() -> Unit)?,
    onRestoreFollow: (() -> Unit)?,
    rangeStart: Int? = null
) {
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val formattedTime = remember(project.updatedAt) {
        timeFormat.format(Date(project.updatedAt))
    }

    val status = task?.status
    val (badgeText, badgeContainer, badgeContent) = when (status) {
        "queued" -> Triple(
            stringResource(R.string.h3_burst_status_queued),
            Color(0xFFFFF3E0),
            Color(0xFFE65100)
        )
        "running" -> {
            val segText = task?.let {
                " ${BurstNumbering.format(it.segmentStartNumber + it.currentSegment - 1)}/${BurstNumbering.format(it.segmentStartNumber + it.totalSegments - 1)}"
            } ?: ""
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

    val isZh = Locale.getDefault().language.startsWith("zh")
    val totalSeconds = project.segments.sumOf { it.durationSeconds }
    val totalDurationText = formatBurstDuration(totalSeconds, isZh)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onOpen() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                        text = rangeStart?.let { BurstNumbering.format(it) }
                            ?: project.name.trim().ifBlank {
                                stringResource(R.string.h3_burst_new_project_name)
                            }.take(1),
                        fontSize = if (rangeStart != null) 12.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1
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
                        text = listOfNotNull(
                            rangeLabel?.takeIf { it.isNotBlank() }?.let {
                                stringResource(R.string.h3_burst_segment_range, it)
                            },
                            formattedTime
                        ).joinToString(" · "),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BurstStatusBadge(
                    text = badgeText,
                    containerColor = badgeContainer,
                    contentColor = badgeContent
                )
            }

            Spacer(Modifier.height(10.dp))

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

            progress?.let { p ->
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { if (p.total > 0) p.completed.toFloat() / p.total else 0f },
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(2.5.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.h3_burst_progress_count, p.completed, p.total),
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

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
                Button(
                    onClick = onOpen,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(R.string.h3_burst_continue_edit))
                }
                TextButton(onClick = onDuplicate) {
                    Text(stringResource(R.string.h3_burst_duplicate))
                }
                Spacer(Modifier.weight(1f))
                MoreMenu { dismiss ->
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.h3_burst_rename)) },
                        onClick = { dismiss(); onRename() }
                    )
                    if (onMove != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.h3_burst_move_project)) },
                            onClick = { dismiss(); onMove() }
                        )
                    }
                    if (onSetStart != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.h3_burst_set_start_number)) },
                            onClick = { dismiss(); onSetStart() }
                        )
                    }
                    if (onRestoreFollow != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.h3_burst_reapply_parent)) },
                            onClick = { dismiss(); onRestoreFollow() }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.h3_burst_delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = { dismiss(); onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreMenu(content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { open = true },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.h3_burst_more),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
}

@Composable
private fun EmptyCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = desc,
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun UnreadableCard(count: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Text(
            text = stringResource(R.string.h3_burst_unreadable, count),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(14.dp),
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun HelpFooter() {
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
