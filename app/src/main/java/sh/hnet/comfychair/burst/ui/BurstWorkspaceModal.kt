package sh.hnet.comfychair.burst.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.BurstWatchService
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstNumbering
import sh.hnet.comfychair.burst.model.BurstProgress
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstSeries
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.ui.components.DialogStatusBarIcons
import sh.hnet.comfychair.ui.components.LocalAppSnackbarHostState
import sh.hnet.comfychair.ui.components.AppSnackbarHost
import sh.hnet.comfychair.ui.components.LocalMediaViewer
import sh.hnet.comfychair.ui.components.MediaViewerOpener
import sh.hnet.comfychair.ui.components.MediaViewerOverlay
import sh.hnet.comfychair.ui.components.UseAsSource
import sh.hnet.comfychair.viewmodel.MediaViewerItem
import sh.hnet.comfychair.viewmodel.MediaViewerViewModel
import sh.hnet.comfychair.workflow.H3RelayClient
import java.io.File

enum class BurstScreen {
    Center,
    Editor,
    TaskManager
}

@Composable
fun BurstWorkspaceModal(
    initialScreen: BurstScreen = BurstScreen.Center,
    workflowId: String = "",
    initialDefaults: BurstDefaultParams = BurstDefaultParams(),
    onDismissRequest: () -> Unit,
    /** 查看器里的「用作素材」；为空时那条菜单不出现，而不是按下去没反应。 */
    onUseAsSource: UseAsSource? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projectStore = remember { BurstProjectStore(context) }
    val taskStore = remember { BurstTaskStore(context) }
    // The workspace fills its own window, so the page's snackbar would be drawn behind it.
    val burstSnackbar = remember { SnackbarHostState() }
    // 同一个道理：页面根上那套查看器画在 Activity 的窗口里，这个 Dialog 一盖上去就再也
    // 看不见了——以前点「查看结果」成功打开了，只是开在下面那层。这里配一套自己的。
    // 必须另起一个实例：播放器的 surface 是共享的，两个窗口抢同一个只会有声音没画面。
    val burstViewerViewModel: MediaViewerViewModel = viewModel(key = "burstViewer")
    val burstViewer = remember(burstViewerViewModel) { MediaViewerOpener(context, burstViewerViewModel) }
    val burstViewerOpen by burstViewerViewModel.isOpen.collectAsState()

    var currentScreen by remember { mutableStateOf(initialScreen) }
    var screenStack by remember { mutableStateOf(listOf(initialScreen)) }
    // 项目中心内部的钻取位置：从编辑器退回来还停在原来的章节，不跳回首页。
    var centerRoute by remember { mutableStateOf<BurstCenterRoute>(BurstCenterRoute.Home) }
    var currentProject by remember { mutableStateOf<BurstProject?>(null) }
    // 编辑器登记的「请退出」：改动存好了它自己会退，存不好就留在原地
    var editorExitRequest by remember { mutableStateOf<(() -> Unit)?>(null) }
    var projects by remember { mutableStateOf<List<BurstProject>>(emptyList()) }
    var tasks by remember { mutableStateOf<List<BurstTaskSnapshot>>(emptyList()) }
    var series by remember { mutableStateOf<List<BurstSeries>>(emptyList()) }
    // 移动项目前的确认：继承配置会不会变、有没有段号冲突。
    var pendingMove by remember { mutableStateOf<PendingMove?>(null) }
    // 读不出来的文件：列表里看不到它们，但也不能装作没有。
    var brokenProjects by remember { mutableStateOf<List<String>>(emptyList()) }
    var brokenTasks by remember { mutableStateOf<List<String>>(emptyList()) }
    // 最近一轮同步没读回来的原因；空字符串代表这一轮读回来了。
    var syncIssue by remember { mutableStateOf<String?>(null) }
    // 明细是点开才向服务器要的，不跟着轮询一起拉。
    var detail by remember { mutableStateOf<H3RelayClient.Detail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }

    fun refreshProjects() {
        scope.launch(Dispatchers.IO) {
            val list = projectStore.listProjects()
            val broken = projectStore.problems()
            val seriesList = projectStore.loadSeries()
            withContext(Dispatchers.Main) {
                projects = list
                brokenProjects = broken
                series = seriesList
            }
        }
    }

    fun refreshTasks() {
        scope.launch(Dispatchers.IO) {
            val list = taskStore.listSnapshots()
            val broken = taskStore.problems()
            withContext(Dispatchers.Main) {
                tasks = list
                brokenTasks = broken
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshProjects()
        refreshTasks()
    }

    // 打开任务页时先问一遍「服务器上还有没有这几条链」。
    //
    // 没有在跑的记录不会进那个五秒轮询，于是插件那边点过清理之后，手机这边要等到用户
    // 挨个点按钮才发现——每条都回一句 unknown_chain。这里一次问完，把结论写进记录，
    // 卡片自己就会说清楚，也只有这一次往返。
    LaunchedEffect(currentScreen) {
        if (currentScreen != BurstScreen.TaskManager) return@LaunchedEffect
        val client = ConnectionManager.clientOrNull ?: return@LaunchedEffect
        runCatching { BurstTaskCoordinator.probeMissingChains(context, client, taskStore) }
        refreshTasks()
    }

    // 列表和任务页开着的时候就一直跟。
    //
    // 以前只在进入任务页时同步一次：用户盯着一个不动的进度条，服务器其实早往前跑了两段。
    // 没有在跑的任务也照旧刷一次，别的入口写进来的记录才能出现在列表里。
    LaunchedEffect(currentScreen) {
        if (currentScreen == BurstScreen.Editor) return@LaunchedEffect
        while (true) {
            val client = ConnectionManager.clientOrNull
            // 停止/暂停点到服务器认账之间也算在跑：不然这几秒正好不跟，界面就干等着。
            val live = tasks.filter {
                it.status == "running" || it.status == "queued" || it.status == "submitting" ||
                    it.status == "pausing" || it.status == "stopping"
            }
            if (client != null && live.isNotEmpty()) {
                // 一条读不回来不该让整轮停掉；原因留在页面上，别让一个不动的进度条当成没事。
                var issue: String? = null
                live.forEach { task ->
                    val failed = try {
                        BurstTaskCoordinator.syncTaskStatus(context, client, taskStore, task.id)
                            .exceptionOrNull()?.message
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (other: Exception) {
                        other.message
                    }
                    if (!failed.isNullOrBlank()) issue = failed
                }
                syncIssue = issue
            } else {
                syncIssue = null
            }
            if (currentScreen == BurstScreen.TaskManager) refreshTasks() else {
                refreshProjects()
                refreshTasks()
            }
            // 窗口开着也把看护服务对齐：用户随手锁屏，接下来的进度得有人继续读。
            BurstWatchService.sync(context)
            delay(5_000)
        }
    }

    fun navigateTo(screen: BurstScreen) {
        screenStack = screenStack + screen
        currentScreen = screen
    }

    /**
     * 查看器开着的时候，返回键和手势先关查看器。
     *
     * 查看器画在这个窗口里，返回却由外面的 BackHandler 接走，于是第一次返回会把整个工作区
     * 收掉、视频还在上面飞。判断放在最前面，两处入口共用。
     */
    fun back(): Boolean =
        if (burstViewerOpen) {
            burstViewerViewModel.close()
            true
        } else {
            false
        }

    /** 退一层：弹一层页，或者在工作区根上关掉整个窗口。 */
    fun popScreen() {
        if (screenStack.size > 1) {
            val newStack = screenStack.dropLast(1)
            screenStack = newStack
            currentScreen = newStack.last()
        } else {
            onDismissRequest()
        }
    }

    fun navigateBack() {
        if (back()) return
        // 编辑器那一页先问它自己：有改动要先存，存好了才退；没登记就按普通页退
        if (currentScreen == BurstScreen.Editor) {
            val requestExit = editorExitRequest
            if (requestExit != null) {
                requestExit()
                return
            }
        }
        popScreen()
    }

    /**
     * 打开这条链产出的视频。
     *
     * 取数和打开都在这个窗口里完成：以前交给页面根上的查看器，它画在 Activity 窗口里，被
     * 工作区这个 Dialog 整个盖住，看着就是「按了没反应」。
     */
    fun openResults(task: BurstTaskSnapshot) {
        val current = ConnectionManager.clientOrNull
        if (current == null) {
            Toast.makeText(context, context.getString(R.string.h3_burst_view_no_server), Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val answer = withContext(Dispatchers.IO) { H3RelayClient.results(current, task.id) }
            // 「服务器上没有这条链」和「这条链跑完了但没有视频」是两件事：前者再怎么刷新也
            // 不会有画面，得让人知道该走重新提交；后者才是一句「还没有视频」。
            if (answer is H3RelayClient.Answer.Gone) {
                BurstTaskCoordinator.markServerMissing(taskStore, task.id)
                refreshTasks()
                Toast.makeText(context, context.getString(R.string.h3_burst_err_chain_gone), Toast.LENGTH_LONG).show()
                return@launch
            }
            val videos = (answer as? H3RelayClient.Answer.Ok)?.value?.files
                ?.filter { it.kind == "video" } ?: emptyList()
            if (videos.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.h3_burst_view_empty), Toast.LENGTH_SHORT).show()
                return@launch
            }
            val items = videos.mapIndexed { i, ref ->
                val name = ref.path.substringAfterLast('/')
                val sub = ref.path.substringBeforeLast('/', "")
                MediaViewerItem(task.id, name, sub, "output", true, i)
            }
            burstViewer.openGallery(items, 0) {}
        }
    }

    BackHandler {
        navigateBack()
    }

    val hierarchyView = remember(projects, tasks, series) {
        buildHierarchyView(projects, tasks, series)
    }

    Dialog(
        onDismissRequest = { navigateBack() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // 这个窗口自己盖到状态栏底下，图标深浅得跟主屏一样按底色定。
        DialogStatusBarIcons()
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            // 这个窗口里的「打开查看器」都走它自己那套，别再落到被盖住的页面根上。
            CompositionLocalProvider(
                LocalAppSnackbarHostState provides burstSnackbar,
                LocalMediaViewer provides burstViewer
            ) {
                Box(Modifier.fillMaxSize()) {
                    when (currentScreen) {
                        BurstScreen.Center -> {
                            val view = hierarchyView
                            BurstProjectCenterScreen(
                                projects = projects,
                                tasks = tasks,
                                unreadable = brokenProjects,
                                activeTasksCount = tasks.count { it.status == "running" || it.status == "queued" },
                                onClose = onDismissRequest,
                                onOpenTaskManager = {
                                    refreshTasks()
                                    navigateTo(BurstScreen.TaskManager)
                                },
                                onCreateProject = {
                                    scope.launch(Dispatchers.IO) {
                                        val newProj = projectStore.createBlankProject(
                                            name = context.getString(R.string.h3_burst_new_project_name),
                                            defaultParams = initialDefaults,
                                            workflowId = workflowId
                                        )
                                        withContext(Dispatchers.Main) {
                                            currentProject = newProj
                                            refreshProjects()
                                            navigateTo(BurstScreen.Editor)
                                        }
                                    }
                                },
                                onOpenProject = { id ->
                                    scope.launch(Dispatchers.IO) {
                                        val proj = projectStore.loadProject(id)
                                        // 打开编辑器前合成继承结果：编辑器拿到的始终是一份有效项目。
                                        val resolved = proj?.let { projectStore.resolveForEdit(it) }
                                        withContext(Dispatchers.Main) {
                                            if (resolved != null) {
                                                currentProject = resolved
                                                navigateTo(BurstScreen.Editor)
                                            }
                                        }
                                    }
                                },
                                onDuplicateProject = { id ->
                                    scope.launch(Dispatchers.IO) {
                                        // 「（副本）」与默认名都走资源，英文界面不会冒出中文后缀。
                                        projectStore.duplicateProject(
                                            id = id,
                                            fallbackName = context.getString(R.string.h3_burst_new_project_name),
                                            copySuffix = context.getString(R.string.h3_burst_copy_suffix)
                                        )
                                        refreshProjects()
                                    }
                                },
                                onRenameProject = { id, newName ->
                                    scope.launch(Dispatchers.IO) {
                                        val proj = projectStore.loadProject(id)
                                        if (proj != null) {
                                            projectStore.saveProject(proj.copy(name = newName))
                                            refreshProjects()
                                        }
                                    }
                                },
                                onDeleteProject = { id ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.deleteProject(id)
                                        refreshProjects()
                                    }
                                },
                                series = series,
                                store = projectStore,
                                route = centerRoute,
                                onRouteChange = { centerRoute = it },
                                onRestoreFollowParent = { projectId ->
                                    scope.launch(Dispatchers.IO) {
                                        val restored = projectStore.restoreFollowParent(projectId)
                                        refreshProjects()
                                        withContext(Dispatchers.Main) {
                                            if (restored != null) {
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.h3_burst_follow_parent_done),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    }
                                },
                                numberRanges = view.ranges,
                                projectCounts = view.projectCounts,
                                chapterCounts = view.chapterCounts,
                                seriesCounts = view.seriesCounts,
                                onCreateSeries = { name ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.seriesStore().createSeries(
                                            name = name.trim().ifBlank { context.getString(R.string.h3_burst_series_section) },
                                            workflowId = workflowId,
                                            defaultParams = initialDefaults
                                        )
                                        refreshProjects()
                                    }
                                },
                                onRenameSeries = { id, name ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.seriesStore().updateSeries(id) { it.copy(name = name.trim()) }
                                        refreshProjects()
                                    }
                                },
                                onDeleteSeries = { id ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.detachSeries(id)
                                        refreshProjects()
                                        refreshTasks()
                                    }
                                },
                                onCreateChapter = { seriesId, name ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.seriesStore().addChapter(
                                            seriesId,
                                            name.trim().ifBlank { context.getString(R.string.h3_burst_chapter_name) }
                                        )
                                        refreshProjects()
                                    }
                                },
                                onRenameChapter = { seriesId, chapterId, name ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.seriesStore().updateChapter(seriesId, chapterId) {
                                            it.copy(name = name.trim())
                                        }
                                        refreshProjects()
                                    }
                                },
                                onDeleteChapter = { seriesId, chapterId ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.detachChapter(seriesId, chapterId)
                                        refreshProjects()
                                        refreshTasks()
                                    }
                                },
                                onCreateProjectInChapter = { seriesId, chapterId ->
                                    scope.launch(Dispatchers.IO) {
                                        val created = projectStore.createProjectInChapter(
                                            seriesId = seriesId,
                                            chapterId = chapterId,
                                            name = context.getString(R.string.h3_burst_new_project_name),
                                            defaultParams = initialDefaults,
                                            workflowId = workflowId
                                        )
                                        val resolved = projectStore.resolveForEdit(created)
                                        withContext(Dispatchers.Main) {
                                            currentProject = resolved
                                            refreshProjects()
                                            navigateTo(BurstScreen.Editor)
                                        }
                                    }
                                },
                                onMoveProject = { projectId, targetSeriesId, targetChapterId ->
                                    if (targetChapterId.isBlank()) {
                                        scope.launch(Dispatchers.IO) {
                                            projectStore.detachProject(projectId)
                                            refreshProjects()
                                        }
                                    } else {
                                        scope.launch(Dispatchers.IO) {
                                            val preview = projectStore.previewMove(projectId, targetSeriesId, targetChapterId)
                                            withContext(Dispatchers.Main) {
                                                if (preview == null) return@withContext
                                                if (preview.conflicts.isNotEmpty()) {
                                                    val c = preview.conflicts.first()
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(
                                                            R.string.h3_burst_err_number_conflict,
                                                            c.projectName.ifBlank { context.getString(R.string.h3_burst_new_project_name) },
                                                            BurstNumbering.format(c.segmentNumber)
                                                        ),
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                } else if (preview.changes.isEmpty()) {
                                                    scope.launch(Dispatchers.IO) {
                                                        projectStore.moveToChapter(projectId, targetSeriesId, targetChapterId)
                                                        refreshProjects()
                                                    }
                                                } else {
                                                    pendingMove = PendingMove(
                                                        projectId, targetSeriesId, targetChapterId, preview.changes
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                onSetStartNumber = { projectId, number ->
                                    scope.launch(Dispatchers.IO) {
                                        val proj = projectStore.loadProject(projectId) ?: return@launch
                                        val updated = proj.copy(manualStartNumber = number?.takeIf { it >= 1 })
                                        val conflicts = projectStore.conflictsFor(updated)
                                        withContext(Dispatchers.Main) {
                                            if (conflicts.isNotEmpty()) {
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
                                                scope.launch(Dispatchers.IO) {
                                                    projectStore.saveProject(updated)
                                                    refreshProjects()
                                                }
                                            }
                                        }
                                    }
                                },
                                onUpdateSeriesConfig = { updated ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.seriesStore().updateSeries(updated.id) {
                                            it.copy(
                                                workflowId = updated.workflowId,
                                                defaultParams = updated.defaultParams,
                                                assets = updated.assets,
                                                publicAssetIds = updated.publicAssetIds,
                                                audios = updated.audios,
                                                publicAudioIds = updated.publicAudioIds,
                                                loras = updated.loras,
                                                extras = updated.extras
                                            )
                                        }
                                        refreshProjects()
                                    }
                                },
                                onUpdateChapterConfig = { seriesId, updated ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.seriesStore().updateChapter(seriesId, updated.id) {
                                            it.copy(
                                                workflowId = updated.workflowId,
                                                defaultParams = updated.defaultParams,
                                                assets = updated.assets,
                                                publicAssetIds = updated.publicAssetIds,
                                                audios = updated.audios,
                                                publicAudioIds = updated.publicAudioIds,
                                                loras = updated.loras,
                                                extras = updated.extras
                                            )
                                        }
                                        refreshProjects()
                                    }
                                }
                            )
                        }
                        BurstScreen.Editor -> {
                            val proj = currentProject
                            if (proj != null) {
                                BurstProjectEditorScreen(
                                    initialProject = proj,
                                    store = projectStore,
                                    onBack = {
                                        refreshProjects()
                                        popScreen()
                                    },
                                    onRegisterExitRequest = { editorExitRequest = it },
                                    onSubmitProject = { toSubmit ->
                                        val client = ConnectionManager.clientOrNull
                                        if (client == null) {
                                            Toast.makeText(context, context.getString(R.string.h3_burst_view_no_server), Toast.LENGTH_SHORT).show()
                                            return@BurstProjectEditorScreen
                                        }
                                        scope.launch {
                                            Toast.makeText(context, context.getString(R.string.h3_burst_submitting_toast), Toast.LENGTH_SHORT).show()
                                            val result = BurstTaskCoordinator.buildAndSubmitProject(
                                                context = context,
                                                client = client,
                                                project = toSubmit,
                                                taskStore = taskStore,
                                                templateId = toSubmit.workflowId.ifBlank { workflowId },
                                                projectStore = projectStore
                                            )
                                            if (result.isSuccess) {
                                                Toast.makeText(context, context.getString(R.string.h3_burst_submitted_toast), Toast.LENGTH_SHORT).show()
                                                refreshTasks()
                                                val baseStack = if (screenStack.isNotEmpty()) screenStack.dropLast(1) else emptyList()
                                                screenStack = baseStack + BurstScreen.TaskManager
                                                currentScreen = BurstScreen.TaskManager
                                            } else {
                                                val err = result.exceptionOrNull()?.message ?: context.getString(R.string.h3_burst_submit_failed)
                                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                )
                            } else {
                                popScreen()
                            }
                        }
                        BurstScreen.TaskManager -> {
                            BurstTaskManagerScreen(
                                tasks = tasks,
                                unreadable = brokenTasks,
                                syncIssue = syncIssue,
                                onBack = { navigateBack() },
                                 onPauseTask = { taskId ->
                                     sendControl(context, scope, taskStore, taskId, "pause") { refreshTasks() }
                                 },
                                 onResumeTask = { taskId ->
                                     sendControl(context, scope, taskStore, taskId, "resume") { refreshTasks() }
                                 },
                                 onStopTask = { taskId, hard ->
                                     sendControl(
                                         context, scope, taskStore, taskId, "stop",
                                         cancelCurrent = hard
                                     ) { refreshTasks() }
                                 },
                                 onRetryTask = { taskId ->
                                     scope.launch(Dispatchers.IO) {
                                         val old = taskStore.getSnapshot(taskId)
                                         val snap = old?.snapshot
                                         if (snap == null) {
                                             Toast.makeText(context, context.getString(R.string.h3_burst_resubmit_no_snapshot), Toast.LENGTH_LONG).show()
                                         } else {
                                             val client = ConnectionManager.clientOrNull
                                             if (client == null) {
                                                 Toast.makeText(context, context.getString(R.string.h3_burst_view_no_server), Toast.LENGTH_SHORT).show()
                                             } else {
                                                 // 沿用原来的编号：上一次可能其实已经交上去了，只是回答没回来。
                                                 // 换个新编号就成了第二条链，同一批分段重画一遍。
                                                 val result = BurstTaskCoordinator.buildAndSubmitProject(
                                                     context = context,
                                                     client = client,
                                                     project = snap,
                                                     taskStore = taskStore,
                                                     templateId = snap.workflowId.ifBlank { workflowId },
                                                     chainId = if (old.status == "submitting" || old.status == "unknown") old.id else null,
                                                     projectStore = projectStore
                                                 )
                                                 result.exceptionOrNull()?.let { error ->
                                                     Toast.makeText(context, error.message ?: context.getString(R.string.h3_burst_resubmit_failed), Toast.LENGTH_LONG).show()
                                                 }
                                                 refreshTasks()
                                             }
                                         }
                                     }
                                 },
                                 onViewResult = { task -> openResults(task) },
                                 onRetrySegment = { taskId, index, mode ->
                                     val client = ConnectionManager.clientOrNull
                                     if (client == null) {
                                         Toast.makeText(
                                             context,
                                             context.getString(R.string.h3_burst_view_no_server),
                                             Toast.LENGTH_SHORT
                                         ).show()
                                     } else {
                                         scope.launch {
                                             val result = BurstTaskCoordinator.retrySegment(
                                                 context, client, taskStore, taskId, index, mode
                                             )
                                             result.exceptionOrNull()?.let { error ->
                                                 Toast.makeText(
                                                     context,
                                                     error.message ?: context.getString(R.string.h3_burst_submit_failed),
                                                     Toast.LENGTH_LONG
                                                 ).show()
                                             }
                                             refreshTasks()
                                         }
                                     }
                                 },
                                 onCopyTask = { task ->
                                     val snap = task.snapshot
                                     if (snap == null) {
                                         Toast.makeText(
                                             context,
                                             context.getString(R.string.h3_burst_resubmit_no_snapshot),
                                             Toast.LENGTH_LONG
                                         ).show()
                                     } else {
                                         scope.launch(Dispatchers.IO) {
                                             // 复制的是项目本身，不是这条链：另存一份，原项目和它的视频都不动。
                                             projectStore.saveProject(
                                                 snap.copy(
                                                     id = java.util.UUID.randomUUID().toString(),
                                                     name = snap.name + context.getString(R.string.h3_burst_copy_suffix),
                                                     createdAt = System.currentTimeMillis(),
                                                     updatedAt = System.currentTimeMillis()
                                                 )
                                             )
                                             refreshProjects()
                                             withContext(Dispatchers.Main) {
                                                 Toast.makeText(
                                                     context,
                                                     context.getString(R.string.h3_burst_project_copied),
                                                     Toast.LENGTH_SHORT
                                                 ).show()
                                             }
                                         }
                                     }
                                 },
                                 onArchiveTask = { taskId, archived ->
                                     val client = ConnectionManager.clientOrNull
                                     if (client == null) {
                                         Toast.makeText(
                                             context,
                                             context.getString(R.string.h3_burst_view_no_server),
                                             Toast.LENGTH_SHORT
                                         ).show()
                                     } else {
                                         scope.launch {
                                              BurstTaskCoordinator.setArchived(context, client, taskStore, taskId, archived)
                                                 .exceptionOrNull()?.let { error ->
                                                     Toast.makeText(
                                                         context,
                                                         error.message ?: context.getString(R.string.h3_burst_submit_failed),
                                                         Toast.LENGTH_LONG
                                                     ).show()
                                                 }
                                             refreshTasks()
                                         }
                                     }
                                 },
                                 onDeleteChain = { taskId, withOutputs ->
                                     val client = ConnectionManager.clientOrNull
                                     if (client == null) {
                                         Toast.makeText(
                                             context,
                                             context.getString(R.string.h3_burst_view_no_server),
                                             Toast.LENGTH_SHORT
                                         ).show()
                                     } else {
                                         scope.launch {
                                             val result = BurstTaskCoordinator.deleteTask(
                                                 context, client, taskStore, taskId, withOutputs
                                             )
                                              val removed = result.getOrNull()
                                              Toast.makeText(
                                                  context,
                                                  when {
                                                      // A record deleted while its videos stayed is
                                                      // not the same outcome, and the files it kept
                                                      // are the only way to find them again.
                                                      removed != null && removed.partial ->
                                                          context.getString(R.string.h3_burst_delete_chain_partial, removed.files, removed.kept.size)
                                                      removed != null && removed.files > 0 ->
                                                          context.getString(R.string.h3_burst_delete_chain_ok, removed.files)
                                                      result.isSuccess ->
                                                          context.getString(R.string.h3_burst_delete_chain_ok_empty)
                                                      else ->
                                                          result.exceptionOrNull()?.message
                                                              ?: context.getString(R.string.h3_burst_submit_failed)
                                                  },
                                                  Toast.LENGTH_LONG
                                              ).show()
                                             refreshTasks()
                                             BurstWatchService.sync(context)
                                         }
                                     }
                                 },
                                 onLoadDetail = { taskId ->
                                     val client = ConnectionManager.clientOrNull
                                     if (client == null) {
                                         Toast.makeText(
                                             context,
                                             context.getString(R.string.h3_burst_view_no_server),
                                             Toast.LENGTH_SHORT
                                         ).show()
                                     } else {
                                          detail = null
                                          detailLoading = true
                                          scope.launch {
                                              val answer = withContext(Dispatchers.IO) {
                                                  H3RelayClient.detail(client, taskId)
                                              }
                                              detail = (answer as? H3RelayClient.Answer.Ok)?.value
                                              detailLoading = false
                                              // 服务器上已经没有这条链：把结论写下来，卡片下一轮就自己
                                              // 说清楚，不用每点一次弹一次同样的拒绝。
                                              if (answer is H3RelayClient.Answer.Gone) {
                                                  BurstTaskCoordinator.markServerMissing(taskStore, taskId)
                                                  refreshTasks()
                                                  Toast.makeText(
                                                      context,
                                                      context.getString(R.string.h3_burst_err_chain_gone),
                                                      Toast.LENGTH_LONG
                                                  ).show()
                                              }
                                          }
                                     }
                                 },
                                 onCloseDetail = {
                                     detail = null
                                     detailLoading = false
                                 },
                                 detail = detail,
                                 detailLoading = detailLoading
                             )
                        }
                    }
                     AppSnackbarHost(
                         burstSnackbar,
                         modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                     )
                     // 放在最后：查看器要盖住整个工作区，包括上面那些弹窗和提示条。
                     MediaViewerOverlay(
                         viewModel = burstViewerViewModel,
                         onUseAsSource = { target, media -> onUseAsSource?.invoke(target) { media } }
                         )
                         pendingMove?.let { move ->
                             BurstConfirmDialog(
                                 title = stringResource(R.string.h3_burst_move_project_title),
                                 message = stringResource(
                                     R.string.h3_burst_move_changes,
                                     move.changes.joinToString("、") { key ->
                                         context.getString(
                                             when (key) {
                                                 "workflow" -> R.string.h3_burst_cfg_workflow
                                                 "params" -> R.string.h3_burst_cfg_params
                                                 "loras" -> R.string.h3_burst_cfg_loras
                                                 "extras" -> R.string.h3_burst_cfg_extras
                                                 "assets" -> R.string.h3_burst_cfg_assets
                                                 "audios" -> R.string.h3_burst_cfg_audios
                                                 else -> R.string.h3_burst_cfg_params
                                             }
                                         )
                                     }
                                 ),
                                 confirmText = stringResource(R.string.h3_burst_move_confirm),
                                 onConfirm = {
                                     val target = move
                                     pendingMove = null
                                     scope.launch(Dispatchers.IO) {
                                         projectStore.moveToChapter(target.projectId, target.targetSeriesId, target.targetChapterId)
                                         refreshProjects()
                                     }
                                 },
                                 onDismiss = { pendingMove = null }
                             )
                         }
                 }
            }
        }
    }
}

/** 项目中心用的一份派生视图：段号范围与三级进度。 */
private data class HierarchyView(
    val ranges: Map<String, Pair<Int, Int>>,
    val projectCounts: Map<String, BurstProgress.Count>,
    val chapterCounts: Map<String, BurstProgress.Count>,
    val seriesCounts: Map<String, BurstProgress.Count>
)

private data class PendingMove(
    val projectId: String,
    val targetSeriesId: String,
    val targetChapterId: String,
    val changes: List<String>
)

private fun buildHierarchyView(
    projects: List<BurstProject>,
    tasks: List<BurstTaskSnapshot>,
    series: List<BurstSeries>
): HierarchyView {
    val frozen = BurstNumbering.frozenNumbers(tasks)
    val done = BurstProgress.completedSegmentIds(tasks)
    val ranges = mutableMapOf<String, Pair<Int, Int>>()
    val projectCounts = mutableMapOf<String, BurstProgress.Count>()
    val chapterCounts = mutableMapOf<String, BurstProgress.Count>()
    val seriesCounts = mutableMapOf<String, BurstProgress.Count>()
    series.forEach { s ->
        s.chapters.forEach { ch ->
            val list = projects.filter { it.chapterId == ch.id }
                .sortedWith(compareBy({ it.chapterOrder }, { it.createdAt }))
            val result = BurstNumbering.numberChapter(list, frozen)
            list.forEach { p ->
                val nums = result.numbersFor(p.id)
                val start = nums.values.minOrNull()
                val end = nums.values.maxOrNull()
                if (start != null && end != null) ranges[p.id] = start to end
                projectCounts[p.id] = BurstProgress.projectCount(p, done)
            }
            chapterCounts[ch.id] = BurstProgress.chapterCount(list, done)
        }
        seriesCounts[s.id] = BurstProgress.seriesCount(s, projects, done)
    }
    return HierarchyView(ranges, projectCounts, chapterCounts, seriesCounts)
}

/**
 * Sends one control action and says so when it does not go through.
 *
 * The result used to be thrown away, so a stop the server refused looked exactly like a stop that
 * worked: nothing changed on screen and nothing was said. It also keeps the watcher in step, so a
 * chain that just went idle stops holding the ongoing notification.
 */
private fun sendControl(
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    taskStore: BurstTaskStore,
    taskId: String,
    action: String,
    /** 停止时是否连本段一起掐掉；null = 沿用协调器的默认（停止即硬停）。 */
    cancelCurrent: Boolean? = null,
    onDone: () -> Unit
) {
    val client = ConnectionManager.clientOrNull
    if (client == null) {
        Toast.makeText(context, context.getString(R.string.h3_burst_view_no_server), Toast.LENGTH_SHORT).show()
        return
    }
    scope.launch {
        val result = withContext(Dispatchers.IO) {
            BurstTaskCoordinator.controlTask(
                context = context,
                client = client,
                taskStore = taskStore,
                taskId = taskId,
                action = action,
                cancelCurrent = cancelCurrent ?: (action == "stop")
            )
        }
        result.exceptionOrNull()?.let { error ->
            Toast.makeText(
                context,
                error.message ?: context.getString(R.string.h3_burst_submit_failed),
                Toast.LENGTH_LONG
            ).show()
        }
        onDone()
        BurstWatchService.sync(context)
    }
}
