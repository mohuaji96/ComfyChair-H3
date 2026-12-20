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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import sh.hnet.comfychair.MainContainerActivity
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.burst.ui.BurstTaskCoordinator
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.storage.AppSettings

/**
 * Keeps reading the chain while the phone is in the background, and says so in the status bar.
 *
 * The chains themselves run on the server, so nothing here generates anything. What it buys is
 * the reading: the task list, the progress, the moment a chain stops — the app only refreshes
 * while a window is on screen, so before this existed a phone that went into the background came
 * back to stale numbers or to a connection the plugin had long since dropped.
 *
 * It runs only while a chain this phone submitted is still unfinished, and it removes itself the
 * moment there is nothing left to watch. The switch in settings is a real switch: with it off the
 * app behaves the way it did before.
 */
class BurstWatchService : Service() {

    companion object {
        private const val CHANNEL_ID = "h3_burst_watch"
        private const val NOTIFICATION_ID = 4207
        private const val TICK_MS = 5_000L
        /** 一分钟都连不上就算了：链在服务器那边继续跑，回来再说。 */
        private const val SILENT_TICKS_BEFORE_STOP = 12

        private val LIVE = setOf("running", "queued", "submitting", "pausing", "stopping")

        /** Starts the service only when the setting is on and something is actually unfinished. */
        fun sync(context: Context) {
            if (!AppSettings.isRelayNotifyEnabled(context)) {
                stop(context)
                return
            }
            val store = BurstTaskStore(context)
            val live = store.listSnapshots().any { it.status in LIVE }
            if (!live) {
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
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Posted before the first tick: the system wants a notification attached to a foreground
        // service within seconds, and an empty one is better than a crash.
        startForeground(NOTIFICATION_ID, build(getString(R.string.h3_burst_watch_starting)))
        if (job?.isActive != true) {
            job = scope.launch { watch() }
        }
        return START_STICKY
    }

    /**
     * The system gives a foreground service a limited run when it cannot be kept; when that runs
     * out it calls this. Nothing here can be resumed by staying alive, and leaving the
     * notification behind would claim a chain is still being watched when it is not.
     */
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
        // 连续多少轮读不到东西就收摊。只是短暂断网不必立刻撤掉通知，但一条链跑到手机
        // 再也连不上服务器之后，这个服务不该永远留在状态栏里说「正在读」。
        var silentTicks = 0
        while (currentCoroutineContext().isActive) {
            if (!AppSettings.isRelayNotifyEnabled(this)) {
                stopSelf()
                return
            }
            val live = store.listSnapshots().filter { it.status in LIVE }
            if (live.isEmpty()) {
                stopSelf()
                return
            }
            val client = ConnectionManager.clientOrNull
            if (client == null) {
                silentTicks++
                if (silentTicks >= SILENT_TICKS_BEFORE_STOP) {
                    stopSelf()
                    return
                }
            } else {
                var failures = 0
                live.forEach { task ->
                    // 一轮只发起一次请求：同一条链上面已经取消，任务不会因为没连上而重复问。
                    if (runCatching { BurstTaskCoordinator.syncTaskStatus(this, client, store, task.id) }.isFailure) failures++
                }
                // 有连接但每一轮请求都失败（服务器挂了、插件没响应）也要算沉默，不能永远转圈。
                if (failures >= live.size) silentTicks++ else silentTicks = 0
                if (silentTicks >= SILENT_TICKS_BEFORE_STOP) {
                    stopSelf()
                    return
                }
            }
            // 一轮只读一次盘：这一份读数既是同步结果，也是通知上的文字。
            val text = describe(store.listSnapshots())
            if (text != shownText) {
                shownText = text
                runCatching { notify(text) }
            }
            delay(TICK_MS)
        }
    }

    /** 「项目名 3/6 · 已完成 2 段」 for the chain that is actually moving. */
    private fun describe(tasks: List<sh.hnet.comfychair.burst.model.BurstTaskSnapshot>): String {
        val live = tasks.filter { it.status in LIVE }
        val head = live.firstOrNull { it.status == "running" || it.status == "stopping" }
            ?: live.firstOrNull()
            ?: return getString(R.string.h3_burst_watch_idle)
        val base = getString(
            R.string.h3_burst_watch_progress,
            head.name,
            head.currentSegment.coerceAtLeast(1),
            head.totalSegments.coerceAtLeast(1)
        )
        val extra = live.size - 1
        return if (extra > 0) base + " " + getString(R.string.h3_burst_watch_more, extra) else base
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainContainerActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.h3_burst_watch_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }

    private fun notify(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, build(text))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.h3_burst_watch_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.h3_burst_watch_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }
}
