package sh.hnet.comfychair.burst

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import sh.hnet.comfychair.ComfyUIClient
import sh.hnet.comfychair.MainContainerActivity
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.model.BurstNumbering
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.burst.ui.BurstTaskCoordinator
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.connection.ConnectionPolicy
import sh.hnet.comfychair.queue.JobRegistry
import sh.hnet.comfychair.queue.QueueSnapshot
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.workflow.H3PendingPolicy
import sh.hnet.comfychair.workflow.PendingJobStore
import sh.hnet.comfychair.workflow.PendingVerdict

/**
 * Unified foreground watch service for all active generation work (image, video, H3, and burst chains).
 *
 * Keeps an ongoing low-priority notification while any task submitted from this device is still running,
 * backs off gracefully during transient network drops instead of quitting permanently, wakes immediately
 * when the system network recovers, keeps the live WebSocket alive, and posts a completion notification
 * when all watched work finishes while the app is in the background.
 */
class BurstWatchService : Service() {

    companion object {
        private const val CHANNEL_ID = "h3_burst_watch"
        private const val DONE_CHANNEL_ID = "h3_gen_done"
        private const val NOTIFICATION_ID = 4207
        private const val DONE_NOTIFICATION_ID = 4208

        private val LIVE = setOf("running", "queued", "submitting", "pausing", "stopping")

        private val wakeSignals = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        /** Immediately interrupts any backoff sleep (e.g. when the system network recovers). */
        fun wake() {
            wakeSignals.tryEmit(Unit)
        }

        fun hasLiveBurst(context: Context): Boolean =
            runCatching { BurstTaskStore(context).listSnapshots().any { it.status in LIVE } }.getOrDefault(false)

        fun hasAnyActiveWork(context: Context): Boolean {
            if (hasLiveBurst(context)) return true
            if (JobRegistry.queueState.value.ownActiveJobCount > 0) return true
            return runCatching { PendingJobStore(context).pending().isNotEmpty() }.getOrDefault(false)
        }

        /** Starts the service when the setting is on and any generation work is active; stops otherwise. */
        fun sync(context: Context) {
            if (!AppSettings.isRelayNotifyEnabled(context)) {
                stop(context)
                return
            }
            if (!hasAnyActiveWork(context)) {
                stop(context)
                return
            }
            val intent = Intent(context, BurstWatchService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, BurstWatchService::class.java)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var shownText: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildProgressNotification(getString(R.string.h3_burst_watch_starting)))
        if (job?.isActive != true) {
            job = scope.launch { watch() }
        } else {
            wake()
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf(startId)
        super.onTimeout(startId)
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun watch() {
        val store = BurstTaskStore(this)
        val pendingStore = PendingJobStore(this)
        var consecutiveFailures = 0
        var sawActiveWork = false

        while (currentCoroutineContext().isActive) {
            if (!AppSettings.isRelayNotifyEnabled(this)) {
                stopSelf()
                return
            }

            val client = ConnectionManager.clientOrNull
            val liveBurstBefore = store.listSnapshots().filter { it.status in LIVE }
            val pendingBefore = pendingStore.pending()
            val liveQueueCount = JobRegistry.queueState.value.ownActiveJobCount

            val pausedBefore = store.listSnapshots().any { it.status == "paused" || it.status == "pausing" }
            if (liveBurstBefore.isEmpty() && pendingBefore.isEmpty() && liveQueueCount == 0) {
                if (!pausedBefore && sawActiveWork && !ConnectionManager.isAppInForeground()) {
                    runCatching { postCompletionNotification() }
                }
                stopSelf()
                return
            }
            sawActiveWork = true

            var tickFailed = false
            if (client == null) {
                tickFailed = true
            } else {
                // Keep the main WebSocket alive while watching in background
                if (ConnectionManager.isConnected && !ConnectionManager.isWebSocketConnected) {
                    ConnectionManager.attemptSilentReconnect()
                }
                var burstFailures = 0
                liveBurstBefore.forEach { task ->
                    val attempt = runCatching {
                        BurstTaskCoordinator.syncTaskStatus(this, client, store, task.id)
                    }
                    if (attempt.isFailure || attempt.getOrNull()?.isFailure == true) burstFailures++
                }
                if (liveQueueCount > 0) {
                    ConnectionManager.pollQueueStatus()
                }
                if (pendingBefore.isNotEmpty()) {
                    // Finished records, records of another server, and records that are neither
                    // on this server's queue nor in its history are dropped here; only the rest
                    // may be shown as running tasks (one job used to be reported as three).
                    reconcileH3(client, pendingStore, pendingBefore)
                }
                if (liveBurstBefore.isNotEmpty() && burstFailures >= liveBurstBefore.size) {
                    tickFailed = true
                } else if (!ConnectionManager.isWebSocketConnected && liveBurstBefore.isEmpty()) {
                    tickFailed = true
                }
            }

            consecutiveFailures = if (tickFailed) consecutiveFailures + 1 else 0

            val liveBurstAfter = store.listSnapshots().filter { it.status in LIVE }
            val pausedRemaining = store.listSnapshots().any { it.status == "paused" || it.status == "pausing" }
            val ownJobs = JobRegistry.queueState.value.ownJobs
            // Same H3 prompt is in both JobRegistry and PendingJobStore on the normal path:
            // count it once, preferring the live JobRegistry copy.
            val remainingH3 = pendingStore.pending().count { it.promptId !in ownJobs }
            val remainingQueue = JobRegistry.queueState.value.ownActiveJobCount
            if (liveBurstAfter.isEmpty() && remainingH3 == 0 && remainingQueue == 0) {
                // Paused work is neither finished nor active: leave silently, never report done.
                if (!pausedRemaining && sawActiveWork && !ConnectionManager.isAppInForeground()) {
                    runCatching { postCompletionNotification() }
                }
                stopSelf()
                return
            }

            val text = describe(liveBurstAfter, H3PendingPolicy.runningCount(remainingQueue, remainingH3))
            if (text != shownText) {
                shownText = text
                runCatching { notifyProgress(text) }
            }

            val waitMs = ConnectionPolicy.watchBackoffMs(consecutiveFailures)
            withTimeoutOrNull(waitMs) { wakeSignals.first() }
        }
    }

    /**
     * Checks every recorded H3 job against the server it names: finished ones and ones that are
     * no longer on the queue are deleted, the rest stay counted as running.
     */
    private suspend fun reconcileH3(
        client: ComfyUIClient,
        pendingStore: PendingJobStore,
        jobs: List<PendingJobStore.PendingJob>
    ) {
        val endpoint = client.getBaseUrl().orEmpty()
        val currentServerId = ConnectionManager.currentServerId.orEmpty()
        val queuedIds = fetchQueueIds(client)
        val now = System.currentTimeMillis()
        for (job in jobs) {
            val onThisServer = job.serverId.isEmpty() || job.serverId == endpoint || job.serverId == currentServerId
            // Another server's record stays in the ledger; it is simply not checked/counted here.
            if (!onThisServer) continue
            val inHistory = isPromptInHistory(client, job.promptId)
            val verdict = H3PendingPolicy.verdict(job, endpoint, queuedIds, inHistory, now, currentServerId)
            if (verdict != PendingVerdict.LIVE) {
                runCatching { pendingStore.remove(job.promptId) }
            }
        }
    }

    /** Prompt ids on the server's queue (running + pending), or null when the queue could not be read. */
    private suspend fun fetchQueueIds(client: ComfyUIClient): Set<String>? =
        withTimeoutOrNull(6_000L) {
            suspendCancellableCoroutine { cont ->
                client.fetchQueue { queueJson ->
                    if (cont.isActive) {
                        val ids: Set<String>? = if (queueJson != null) {
                            val snapshot = QueueSnapshot.parse(queueJson)
                            (snapshot.running + snapshot.pending).toSet()
                        } else null
                        cont.resume(ids)
                    }
                }
            }
        }

    private suspend fun isPromptInHistory(client: ComfyUIClient, promptId: String): Boolean =
        withTimeoutOrNull(6_000L) {
            suspendCancellableCoroutine { cont ->
                client.fetchHistory(promptId) { historyJson ->
                    val found = historyJson != null && historyJson.has(promptId)
                    if (cont.isActive) cont.resume(found)
                }
            }
        } ?: false

    private fun describe(liveBursts: List<BurstTaskSnapshot>, activeGeneralCount: Int): String {
        val head = liveBursts.firstOrNull { it.status == "running" || it.status == "stopping" }
            ?: liveBursts.firstOrNull()
        if (head != null) {
            val startNumber = head.segmentStartNumber.coerceAtLeast(1)
            val base = getString(
                R.string.h3_burst_watch_progress_g,
                head.name,
                BurstNumbering.format(startNumber + head.currentSegment.coerceAtLeast(1) - 1),
                BurstNumbering.format(startNumber + head.totalSegments.coerceAtLeast(1) - 1)
            )
            val extra = (liveBursts.size - 1) + activeGeneralCount
            return if (extra > 0) base + " " + getString(R.string.h3_burst_watch_more, extra) else base
        }
        return if (activeGeneralCount > 1) {
            getString(R.string.gen_watch_running_multi, activeGeneralCount)
        } else {
            getString(R.string.gen_watch_running_single)
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainContainerActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildProgressNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.h3_burst_watch_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
            .build()
    }

    private fun notifyProgress(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildProgressNotification(text))
    }

    private fun postCompletionNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val notification = NotificationCompat.Builder(this, DONE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.gen_watch_done_title))
            .setContentText(getString(R.string.gen_watch_done_text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent())
            .build()
        manager.notify(DONE_NOTIFICATION_ID, notification)
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val progressChannel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.h3_burst_watch_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.h3_burst_watch_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        val doneChannel = NotificationChannel(
            DONE_CHANNEL_ID,
            getString(R.string.gen_watch_done_channel),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = getString(R.string.gen_watch_done_channel_desc)
        }
        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(doneChannel)
    }
}
