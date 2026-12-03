package sh.hnet.comfychair.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.connection.WebSocketMessage
import sh.hnet.comfychair.queue.JobRegistry

/**
 * 采样预览 state, kept outside the H3 page.
 *
 * The page lives in a NavHost, so leaving the tab destroys its composition: anything held in a
 * `remember` there is gone on the way back, which is exactly how the preview strip vanished when the
 * user looked at another workspace mid-run while frames were still arriving. Holding the switch and
 * the latest frame here — and collecting the socket here rather than in the page — keeps the strip
 * alive across tab switches, and lets the frames that arrive while the page is off screen update the
 * picture instead of being dropped.
 */
object H3SamplingPreviewState {

    private const val H3_OWNER_ID = "H3_WORKSPACE"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _frame = MutableStateFlow<WebSocketMessage.SamplingPreview?>(null)
    val frame: StateFlow<WebSocketMessage.SamplingPreview?> = _frame.asStateFlow()

    private val _stepProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val stepProgress: StateFlow<Pair<Int, Int>?> = _stepProgress.asStateFlow()

    /** 当前这帧、这组步数属于哪笔任务，供只能凭任务号认领的界面（队列抽屉、连拍任务页）比对。 */
    @Volatile
    private var framePromptId: String? = null

    /**
     * Whether the run in flight carries the preview node. Set at submission and left alone until the
     * run ends: turning the picture off must not lose the fact that the server is still sending it,
     * or the switch could never be turned back on for the same run.
     */
    private val _attached = MutableStateFlow(false)
    val attached: StateFlow<Boolean> = _attached.asStateFlow()

    /** Whether the user wants to watch. Only this one the eye flips. */
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    /** Tracks whether the user explicitly hid the preview during the current run. */
    @Volatile
    private var userHidCurrentRun = false

    /** Tracks whether we have seen the H3 job enter execution since [begin]. */
    @Volatile
    private var seenExecuting = false

    init {
        scope.launch {
            ConnectionManager.webSocketMessages.collect { message ->
                val h3Running = JobRegistry.queueState.value.executingOwnerId == H3_OWNER_ID
                when (message) {
                    // 带步数的帧只可能来自 H3 自己的预览节点，它本身就说明身份，所以不看归属直接收。
                    // 冷启动时第一批帧往往比「这笔任务是我的」的队列快照先到，以前那层归属闸门会把
                    // 它们全部挡掉，等快照对齐时采样可能已经过了大半，画面就再也接不上。
                    is WebSocketMessage.SamplingPreview -> {
                        _frame.value = message
                        framePromptId = message.promptId
                        if (message.total > 0) {
                            _stepProgress.value = message.step to message.total
                        }
                        attachIfNeeded()
                    }
                    is WebSocketMessage.Progress -> {
                        // 步数同样带任务号：别人的任务在推进，不该把本页的步数条推着走。
                        // 认不出任务号时按原来的行为收下——宁可多显示一步，不要让本页的
                        // 步数停在 0（冷启动、重连后的第一帧都可能没有号）。
                        val known = framePromptId ?: message.promptId
                        if (message.max > 0 && (message.promptId == null || known == null ||
                                message.promptId == known)) {
                            _stepProgress.value = message.value to message.max
                        }
                    }
                    // A graph without the override node still previews when the server's own preview
                    // is on; that frame carries no step, but it is better than a card that never
                    // fills while the server is plainly sending pictures. 这种帧没有身份，仍要看归属，
                    // 否则会把别的客户端正在跑的东西画到自己页面上。
                    is WebSocketMessage.PreviewImage -> {
                        if (!_attached.value && !h3Running) return@collect
                        _frame.value = WebSocketMessage.SamplingPreview(
                            bitmap = message.bitmap,
                            step = 0,
                            total = 0,
                            stepMillis = null
                        )
                        attachIfNeeded()
                    }
                    else -> Unit
                }
            }
        }
        // Clean up here rather than from a page LaunchedEffect: leaving and re-entering the tab
        // while a job is still queued (`ownJobExecuting == false`) used to trigger finish() on
        // composition entry and wipe `_attached` before step 1 even started.
        scope.launch {
            JobRegistry.queueState.collect { q ->
                val h3Executing = q.executingOwnerId == H3_OWNER_ID
                if (h3Executing) {
                    seenExecuting = true
                } else if (seenExecuting && q.ownActiveJobCount == 0) {
                    finish()
                }
            }
        }
    }

    /**
     * 这一帧，且只有它确实属于 [promptId] 时才给。
     *
     * 队列抽屉和连拍任务页都是「按任务号认领」的地方：它们手上有一条连拍记录，知道那一段
     * 的任务号，却不知道此刻在跑的到底是谁。以前这里直接把全局那一帧画上去，于是服务端
     * 在跑别人的任务时，连拍任务也把它当成自己的采样预览和步数。
     */
    fun frameFor(promptId: String?): WebSocketMessage.SamplingPreview? {
        if (promptId.isNullOrBlank()) return null
        val frame = _frame.value ?: return null
        return frame.takeIf { it.promptId == promptId }
    }

    /** 同上，步数：[promptId] 对不上就当作还没有进度，而不是把别人的步数搬过来。 */
    fun stepsFor(promptId: String?): Pair<Int, Int>? {
        if (promptId.isNullOrBlank()) return null
        if (framePromptId != null && framePromptId != promptId) return null
        return _stepProgress.value
    }

    /**
     * 收到第一帧就认定这次运行带预览，并替用户把画面打开（除非他这轮亲手关过）。
     * 冷启动走的就是这条路：没有任何人调用过 begin()，状态得从帧本身长出来。
     */
    private fun attachIfNeeded() {
        if (_attached.value) return
        _attached.value = true
        if (!userHidCurrentRun) _visible.value = true
    }

    /** Called once per submission with what the payload ended up carrying; a new run starts blank. */
    fun begin(attached: Boolean) {
        _frame.value = null
        framePromptId = null
        _stepProgress.value = null
        userHidCurrentRun = false
        seenExecuting = JobRegistry.queueState.value.executingOwnerId == H3_OWNER_ID
        _attached.value = attached
        _visible.value = attached
    }

    /**
     * The eye. Frames keep being collected while hidden (and the current frame is retained in memory),
     * so turning the picture back on shows the latest frame immediately instead of an empty card.
     */
    fun setVisible(visible: Boolean) {
        userHidCurrentRun = !visible
        _visible.value = visible
    }

    fun finish() {
        seenExecuting = false
        userHidCurrentRun = false
        _frame.value = null
        _stepProgress.value = null
        _attached.value = false
        _visible.value = false
    }
}
