package sh.hnet.comfychair.burst.storage

import android.content.Context
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.storage.AtomicSwap
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 连拍已提交任务快照持久化管理。
 *
 * 提交时从草稿生成不可变快照并持久化存盘。
 * 草稿后续的修改、重命名或删除绝不会影响已保存的任务快照。
 */
class BurstTaskStore(private val rootDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "burst_tasks"))

    init {
        if (!rootDir.exists()) rootDir.mkdirs()
    }

    private val snapshotsDir = File(rootDir, "snapshots").apply { if (!exists()) mkdirs() }

    /**
     * 一把按目录分的进程级锁。
     *
     * 这个类每一个用到它的位置都会 new 一个（界面、抽屉、前台服务、活动各一份），各自持锁
     * 等于没锁：一处「读-改-写」被另一处插进来，后写的那份就把先写的进度盖掉，界面上表现为
     * 进度条回退。锁跟着目录走，同一个 tasks 目录下的所有实例共用一把。
     */
    private val lock: Any = locks.computeIfAbsent(rootDir.absolutePath) { Any() }

    private companion object {
        private val locks = ConcurrentHashMap<String, Any>()
    }

    fun saveSnapshot(snapshot: BurstTaskSnapshot) = synchronized(lock) {
        val file = File(snapshotsDir, "${snapshot.taskId}.json")
        val temp = File(snapshotsDir, "${snapshot.taskId}.json.tmp")
        temp.writeText(BurstProjectJson.serializeSnapshot(snapshot), Charsets.UTF_8)
        AtomicSwap.move(temp, file)
    }

    fun loadSnapshot(taskId: String): BurstTaskSnapshot? = synchronized(lock) {
        val file = File(snapshotsDir, "$taskId.json")
        if (!file.exists()) return null
        runCatching {
            BurstProjectJson.parseSnapshot(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun getSnapshot(taskId: String): BurstTaskSnapshot? = loadSnapshot(taskId)

    /**
     * 在锁里读一份、改一处、写回去。
     *
     * 调用方自己 getSnapshot + saveSnapshot 是两步：中间被别处写一次，这一次读数就作废了，
     * 写回去等于把别人的改动抹掉。轮询、控制、归档都只改自己关心的那几个字段，走这里。
     */
    fun updateSnapshot(
        taskId: String,
        transform: (BurstTaskSnapshot) -> BurstTaskSnapshot
    ): BurstTaskSnapshot? = synchronized(lock) {
        val current = loadSnapshot(taskId) ?: return null
        val updated = transform(current)
        if (updated == current) return current
        saveSnapshot(updated)
        updated
    }

    private var unreadable: List<String> = emptyList()

    /** 读不出来的记录文件名。列表照旧显示其余的，但这些不能悄悄消失。 */
    fun problems(): List<String> = synchronized(lock) { unreadable }

    fun listSnapshots(): List<BurstTaskSnapshot> = synchronized(lock) {
        val files = snapshotsDir.listFiles { f -> f.extension == "json" } ?: return emptyList()
        val list = mutableListOf<BurstTaskSnapshot>()
        val broken = mutableListOf<String>()
        for (f in files) {
            runCatching {
                list.add(BurstProjectJson.parseSnapshot(f.readText(Charsets.UTF_8)))
            }.onFailure { broken.add(f.name) }
        }
        unreadable = broken
        list.sortedByDescending { it.submittedAt }
    }

    fun removeSnapshot(taskId: String): Boolean = synchronized(lock) {
        val file = File(snapshotsDir, "$taskId.json")
        if (file.exists()) file.delete() else false
    }

    fun deleteSnapshot(taskId: String): Boolean = removeSnapshot(taskId)
}
