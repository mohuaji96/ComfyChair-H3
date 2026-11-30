package sh.hnet.comfychair.burst.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.ui.components.LocalAppSnackbarHostState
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
    onViewTaskResult: (BurstTaskSnapshot) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projectStore = remember { BurstProjectStore(context) }
    val taskStore = remember { BurstTaskStore(context) }
    // The workspace fills its own window, so the page's snackbar would be drawn behind it.
    val burstSnackbar = remember { SnackbarHostState() }

    var currentScreen by remember { mutableStateOf(initialScreen) }
    var screenStack by remember { mutableStateOf(listOf(initialScreen)) }
    var currentProject by remember { mutableStateOf<BurstProject?>(null) }
    var projects by remember { mutableStateOf<List<BurstProject>>(emptyList()) }
    var tasks by remember { mutableStateOf<List<BurstTaskSnapshot>>(emptyList()) }

    fun refreshProjects() {
        scope.launch(Dispatchers.IO) {
            val list = projectStore.listProjects()
            withContext(Dispatchers.Main) {
                projects = list
            }
        }
    }

    fun refreshTasks() {
        scope.launch(Dispatchers.IO) {
            val list = taskStore.listSnapshots()
            withContext(Dispatchers.Main) {
                tasks = list
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshProjects()
        refreshTasks()
    }

    LaunchedEffect(currentScreen) {
        if (currentScreen == BurstScreen.TaskManager) {
            val client = ConnectionManager.clientOrNull
            if (client != null) {
                tasks.filter { it.status == "running" || it.status == "queued" }.forEach { t ->
                    BurstTaskCoordinator.syncTaskStatus(client, taskStore, t.id)
                }
                refreshTasks()
            }
        }
    }

    fun navigateTo(screen: BurstScreen) {
        screenStack = screenStack + screen
        currentScreen = screen
    }

    fun navigateBack() {
        if (screenStack.size > 1) {
            val newStack = screenStack.dropLast(1)
            screenStack = newStack
            currentScreen = newStack.last()
        } else {
            onDismissRequest()
        }
    }

    BackHandler {
        navigateBack()
    }

    Dialog(
        onDismissRequest = { navigateBack() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            CompositionLocalProvider(LocalAppSnackbarHostState provides burstSnackbar) {
                Box(Modifier.fillMaxSize()) {
                    when (currentScreen) {
                        BurstScreen.Center -> {
                            BurstProjectCenterScreen(
                                projects = projects,
                                activeTasksCount = tasks.count { it.status == "running" || it.status == "queued" },
                                onClose = onDismissRequest,
                                onOpenTaskManager = {
                                    refreshTasks()
                                    navigateTo(BurstScreen.TaskManager)
                                },
                                onCreateProject = {
                                    scope.launch(Dispatchers.IO) {
                                        val newProj = projectStore.createBlankProject(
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
                                        withContext(Dispatchers.Main) {
                                            if (proj != null) {
                                                currentProject = proj
                                                navigateTo(BurstScreen.Editor)
                                            }
                                        }
                                    }
                                },
                                onDuplicateProject = { id ->
                                    scope.launch(Dispatchers.IO) {
                                        projectStore.duplicateProject(id)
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
                                        navigateBack()
                                    },
                                    onSaveAndExit = { updated ->
                                        scope.launch(Dispatchers.IO) {
                                            projectStore.saveProject(updated)
                                            refreshProjects()
                                            withContext(Dispatchers.Main) {
                                                navigateBack()
                                            }
                                        }
                                    },
                                    onSubmitProject = { toSubmit ->
                                        val client = ConnectionManager.clientOrNull
                                        if (client == null) {
                                            Toast.makeText(context, "未连接到 ComfyUI", Toast.LENGTH_SHORT).show()
                                            return@BurstProjectEditorScreen
                                        }
                                        scope.launch {
                                            Toast.makeText(context, "正在提交连拍任务…", Toast.LENGTH_SHORT).show()
                                            val result = BurstTaskCoordinator.buildAndSubmitProject(
                                                context = context,
                                                client = client,
                                                project = toSubmit,
                                                taskStore = taskStore,
                                                templateId = toSubmit.workflowId.ifBlank { workflowId }
                                            )
                                            if (result.isSuccess) {
                                                Toast.makeText(context, "连拍任务提交成功", Toast.LENGTH_SHORT).show()
                                                refreshTasks()
                                                val baseStack = if (screenStack.isNotEmpty()) screenStack.dropLast(1) else emptyList()
                                                screenStack = baseStack + BurstScreen.TaskManager
                                                currentScreen = BurstScreen.TaskManager
                                            } else {
                                                val err = result.exceptionOrNull()?.message ?: "提交失败"
                                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                )
                            } else {
                                navigateBack()
                            }
                        }
                        BurstScreen.TaskManager -> {
                            BurstTaskManagerScreen(
                                tasks = tasks,
                                onBack = { navigateBack() },
                                onPauseTask = { taskId ->
                                    val client = ConnectionManager.clientOrNull
                                    if (client != null) {
                                        scope.launch {
                                            BurstTaskCoordinator.controlTask(client, taskStore, taskId, "pause")
                                            refreshTasks()
                                        }
                                    }
                                },
                                onResumeTask = { taskId ->
                                    val client = ConnectionManager.clientOrNull
                                    if (client != null) {
                                        scope.launch {
                                            BurstTaskCoordinator.controlTask(client, taskStore, taskId, "resume")
                                            refreshTasks()
                                        }
                                    }
                                },
                                onStopTask = { taskId ->
                                    val client = ConnectionManager.clientOrNull
                                    if (client != null) {
                                        scope.launch {
                                            BurstTaskCoordinator.controlTask(client, taskStore, taskId, "stop")
                                            refreshTasks()
                                        }
                                    }
                                },
                                onRetryTask = { taskId ->
                                    scope.launch(Dispatchers.IO) {
                                        val old = taskStore.getSnapshot(taskId)
                                        val snap = old?.snapshot
                                        if (snap != null) {
                                            val client = ConnectionManager.clientOrNull
                                            if (client != null) {
                                                BurstTaskCoordinator.buildAndSubmitProject(
                                                    context = context,
                                                    client = client,
                                                    project = snap,
                                                    taskStore = taskStore,
                                                    templateId = snap.workflowId.ifBlank { workflowId }
                                                )
                                                refreshTasks()
                                            }
                                        }
                                    }
                                },
                                onDeleteTask = { taskId ->
                                    scope.launch(Dispatchers.IO) {
                                        taskStore.deleteSnapshot(taskId)
                                        refreshTasks()
                                    }
                                },
                                onViewResult = { task ->
                                    onViewTaskResult(task)
                                }
                            )
                        }
                    }
                    SnackbarHost(
                        burstSnackbar,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }
}
