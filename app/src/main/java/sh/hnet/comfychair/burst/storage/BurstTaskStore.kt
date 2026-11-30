package sh.hnet.comfychair.burst.storage

import android.content.Context
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.storage.AtomicSwap
import java.io.File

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
    private val lock = Any()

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
