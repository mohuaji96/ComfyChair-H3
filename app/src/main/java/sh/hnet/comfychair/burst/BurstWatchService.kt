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
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.burst.ui.BurstTaskCoordinator
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.connection.ConnectionPolicy
import sh.hnet.comfychair.queue.JobRegistry
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.workflow.PendingJobStore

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
        // H3 jobs observed in /history by this watch loop without mutating PendingJobStore (H3WorkspaceScreen owns cleanup)
        val observedFinishedH3 = mutableSetOf<String>()
        var consecutiveFailures = 0
        var sawActiveWork = false

        while (currentCoroutineContext().isActive) {
            if (!AppSettings.isRelayNotifyEnabled(this)) {
                stopSelf()
                return
            }

            val client = ConnectionManager.clientOrNull
            val liveBurstBefore = store.listSnapshots().filter { it.status in LIVE }
            val liveH3 = pendingStore.pending().filter { it.promptId !in observedFinishedH3 }
            val liveQueueCount = JobRegistry.queueState.value.ownActiveJobCount

            if (liveBurstBefore.isEmpty() && liveH3.isEmpty() && liveQueueCount == 0) {
                if (sawActiveWork && !ConnectionManager.isAppInForeground()) {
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
                    if (runCatching { BurstTaskCoordinator.syncTaskStatus(this, client, store, task.id) }.isFailure) {
                        burstFailures++
                    }
                }
                if (liveQueueCount > 0) {
                    ConnectionManager.pollQueueStatus()
                }
                for (h3Job in liveH3) {
                    if (isPromptInHistory(client, h3Job.promptId)) {
                        observedFinishedH3.add(h3Job.promptId)
                        // Drop it from the pending ledger here too: otherwise it stays "queued"
                        // forever and wakes the watch again on the next return to foreground.
                        runCatching { pendingStore.remove(h3Job.promptId) }
                    }
                }
                if (liveBurstBefore.isNotEmpty() && burstFailures >= liveBurstBefore.size) {
                    tickFailed = true
                } else if (!ConnectionManager.isWebSocketConnected && liveBurstBefore.isEmpty()) {
                    tickFailed = true
                }
            }

            consecutiveFailures = if (tickFailed) consecutiveFailures + 1 else 0

            val liveBurstAfter = store.listSnapshots().filter { it.status in LIVE }
            val remainingH3 = pendingStore.pending().count { it.promptId !in observedFinishedH3 }
            val remainingQueue = JobRegistry.queueState.value.ownActiveJobCount
            if (liveBurstAfter.isEmpty() && remainingH3 == 0 && remainingQueue == 0) {
                if (!ConnectionManager.isAppInForeground()) {
                    runCatching { postCompletionNotification() }
                }
                stopSelf()
                return
            }

            val text = describe(liveBurstAfter, remainingH3 + remainingQueue)
            if (text != shownText) {
                shownText = text
                runCatching { notifyProgress(text) }
            }

            val waitMs = ConnectionPolicy.watchBackoffMs(consecutiveFailures)
            withTimeoutOrNull(waitMs) { wakeSignals.first() }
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
            val base = getString(
                R.string.h3_burst_watch_progress,
                head.name,
                head.currentSegment.coerceAtLeast(1),
                head.totalSegments.coerceAtLeast(1)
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
