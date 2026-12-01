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

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun watch() {
        val store = BurstTaskStore(this)
        while (currentCoroutineContext().isActive) {
            if (!AppSettings.isRelayNotifyEnabled(this)) {
                stopSelf()
                return
            }
            val tasks = store.listSnapshots()
            val live = tasks.filter { it.status in LIVE }
            if (live.isEmpty()) {
                stopSelf()
                return
            }
            val client = ConnectionManager.clientOrNull
            if (client != null) {
                live.forEach { task ->
                    runCatching { BurstTaskCoordinator.syncTaskStatus(this, client, store, task.id) }
                }
            }
            val text = describe(BurstTaskStore(this).listSnapshots())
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
