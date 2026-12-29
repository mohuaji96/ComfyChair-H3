package sh.hnet.comfychair.burst.storage

import android.content.Context
import sh.hnet.comfychair.burst.model.BurstChapter
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstSeries
import sh.hnet.comfychair.storage.AtomicSwap
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 剧集与章节的持久化。整份存在 `files/burst_series/series.json`，写盘走原子换。
 *
 * 与项目存储同一种锁法：锁跟着目录走，同一目录下的多个实例共用一把。
 */
class BurstSeriesStore(private val rootDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "burst_series"))

    init {
        if (!rootDir.exists()) rootDir.mkdirs()
    }

    private val file = File(rootDir, "series.json")
    private val lock: Any = locks.computeIfAbsent(rootDir.absolutePath) { Any() }
    @Volatile
    private var unreadable: Boolean = false

    private companion object {
        private val locks = ConcurrentHashMap<String, Any>()
    }

    fun problems(): List<String> = synchronized(lock) {
        if (unreadable) listOf("series.json") else emptyList()
    }

    fun loadAll(): List<BurstSeries> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        runCatching {
            BurstSeriesJson.parseAll(file.readText(Charsets.UTF_8))
        }.getOrElse {
            unreadable = true
            emptyList()
        }
    }

    fun saveAll(list: List<BurstSeries>) = synchronized(lock) {
        val temp = File(rootDir, "series.json.tmp")
        temp.writeText(BurstSeriesJson.serializeAll(list), Charsets.UTF_8)
        AtomicSwap.move(temp, file)
        unreadable = false
    }

    fun createSeries(
        name: String,
        workflowId: String = "",
        defaultParams: BurstDefaultParams = BurstDefaultParams()
    ): BurstSeries = synchronized(lock) {
        val now = System.currentTimeMillis()
        val series = BurstSeries(
            id = UUID.randomUUID().toString(),
            name = name,
            createdAt = now,
            updatedAt = now,
            workflowId = workflowId,
            defaultParams = defaultParams
        )
        saveAll(loadAll() + series)
        series
    }

    fun updateSeries(id: String, transform: (BurstSeries) -> BurstSeries): BurstSeries? = synchronized(lock) {
        val list = loadAll().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = transform(list[idx]).copy(updatedAt = System.currentTimeMillis())
        list[idx] = updated
        saveAll(list)
        updated
    }

    fun deleteSeries(id: String) = synchronized(lock) {
        saveAll(loadAll().filterNot { it.id == id })
    }

    fun addChapter(seriesId: String, name: String): BurstChapter? = synchronized(lock) {
        val chapter = BurstChapter(id = UUID.randomUUID().toString(), name = name)
        val updated = updateSeries(seriesId) { it.copy(chapters = it.chapters + chapter) }
        if (updated == null) null else chapter
    }

    fun updateChapter(seriesId: String, chapterId: String, transform: (BurstChapter) -> BurstChapter): BurstChapter? =
        synchronized(lock) {
            var out: BurstChapter? = null
            val updated = updateSeries(seriesId) { series ->
                val chapters = series.chapters.map { ch ->
                    if (ch.id == chapterId) transform(ch).also { out = it } else ch
                }
                series.copy(chapters = chapters)
            }
            if (updated == null) null else out
        }

    fun deleteChapter(seriesId: String, chapterId: String) = synchronized(lock) {
        updateSeries(seriesId) { series ->
            series.copy(chapters = series.chapters.filterNot { it.id == chapterId })
        }
        Unit
    }
}
