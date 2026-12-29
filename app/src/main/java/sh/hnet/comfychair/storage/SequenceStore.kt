package sh.hnet.comfychair.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.util.DebugLogger
import java.io.File

/**
 * Which submissions belong to a 连拍 chain.
 *
 * The server only knows filenames, and a user may rename the prefix, so the tag is kept here on
 * the phone: promptId -> chain, project name and position. The gallery's 连拍 tab groups on this
 * file, which means a chain stays recognisable even if its files were named by hand.
 */
object SequenceStore {

    private const val TAG = "SequenceStore"
    private const val FILE_NAME = "h3_sequences.json"
    private const val MAX_ENTRIES = 500

    data class Entry(
        val promptId: String,
        /** The chain this take came from. Old records only carried a name; it stands in then. */
        val chainId: String,
        val name: String,
        val position: Int,
        val at: Long,
        /** 提交那一刻的剧集与章节：图库按它分层，之后改名、移动都不动旧视频的位置。 */
        val seriesId: String = "",
        val chapterId: String = "",
        val seriesName: String = "",
        val chapterName: String = ""
    )

    /** One project's takes, in segment order. What the 连拍 tab shows as a folder. */
    data class Group(
        val chainId: String,
        val name: String,
        val at: Long,
        val entries: List<Entry>,
        val seriesId: String = "",
        val chapterId: String = "",
        val seriesName: String = "",
        val chapterName: String = ""
    ) {
        /** 记了剧集和章节的链才进分层；老记录与独立项目在第一层平列。 */
        val grouped: Boolean get() = seriesId.isNotBlank() && chapterId.isNotBlank()
    }

    private var loaded: MutableList<Entry>? = null

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    private fun all(context: Context): MutableList<Entry> {
        loaded?.let { return it }
        val out = mutableListOf<Entry>()
        try {
            val f = file(context)
            if (f.exists()) {
                val array = JSONArray(f.readText())
                for (i in 0 until array.length()) {
                    val row = array.optJSONObject(i) ?: continue
                    val id = row.optString("promptId")
                    if (id.isBlank()) continue
                    val name = row.optString("name")
                    // Written before chains were named separately: the project name was the
                    // only key, so two same-named projects shared a folder. Reading it as the
                    // chain id keeps those entries visible instead of dropping them.
                    val chain = row.optString("chainId").takeIf { it.isNotBlank() } ?: name
                    out.add(
                        Entry(
                            id, chain, name, row.optInt("position"), row.optLong("at"),
                            seriesId = row.optString("seriesId"),
                            chapterId = row.optString("chapterId"),
                            seriesName = row.optString("seriesName"),
                            chapterName = row.optString("chapterName")
                        )
                    )
                }
            }
        } catch (error: Exception) {
            DebugLogger.w(TAG, "Read failed: ${error.javaClass.simpleName}")
        }
        loaded = out
        return out
    }

    private fun persist(context: Context, entries: List<Entry>) {
        try {
            val array = JSONArray()
            entries.takeLast(MAX_ENTRIES).forEach {
                val row = JSONObject().put("promptId", it.promptId).put("chainId", it.chainId)
                    .put("name", it.name).put("position", it.position).put("at", it.at)
                if (it.seriesId.isNotBlank()) row.put("seriesId", it.seriesId)
                if (it.chapterId.isNotBlank()) row.put("chapterId", it.chapterId)
                if (it.seriesName.isNotBlank()) row.put("seriesName", it.seriesName)
                if (it.chapterName.isNotBlank()) row.put("chapterName", it.chapterName)
                array.put(row)
            }
            file(context).writeText(array.toString())
        } catch (error: Exception) {
            DebugLogger.w(TAG, "Write failed: ${error.javaClass.simpleName}")
        }
    }

    fun record(
        context: Context,
        promptId: String,
        chainId: String,
        name: String,
        position: Int,
        seriesId: String = "",
        chapterId: String = "",
        seriesName: String = "",
        chapterName: String = ""
    ) {
        if (promptId.isBlank()) return
        val entries = all(context)
        entries.removeAll { it.promptId == promptId }
        entries.add(
            Entry(
                promptId, chainId.ifBlank { name }, name, position, System.currentTimeMillis(),
                seriesId = seriesId, chapterId = chapterId,
                seriesName = seriesName, chapterName = chapterName
            )
        )
        persist(context, entries)
    }

    fun ids(context: Context): Set<String> = all(context).map { it.promptId }.toSet()

    fun entry(context: Context, promptId: String): Entry? = all(context).firstOrNull { it.promptId == promptId }

    /** True when this chain already has a take on record, so it needs no backfill. */
    fun hasChain(context: Context, chainId: String): Boolean =
        all(context).any { it.chainId == chainId }

    /** Every chain that has at least one take, newest first. */
    fun groups(context: Context): List<Group> =
        all(context)
            .groupBy { it.chainId }
            .map { (chainId, rows) ->
                Group(
                    chainId = chainId,
                    name = rows.lastOrNull { it.name.isNotBlank() }?.name.orEmpty(),
                    at = rows.maxOf { it.at },
                    entries = rows.sortedBy { it.position },
                    seriesId = rows.lastOrNull { it.seriesId.isNotBlank() }?.seriesId.orEmpty(),
                    chapterId = rows.lastOrNull { it.chapterId.isNotBlank() }?.chapterId.orEmpty(),
                    seriesName = rows.lastOrNull { it.seriesName.isNotBlank() }?.seriesName.orEmpty(),
                    chapterName = rows.lastOrNull { it.chapterName.isNotBlank() }?.chapterName.orEmpty()
                )
            }
            .sortedByDescending { it.at }

    /** Next position for a chain, so a resumed chain continues numbering instead of restarting. */
    fun nextPosition(context: Context, name: String): Int =
        (all(context).filter { it.name == name }.maxOfOrNull { it.position } ?: 0) + 1

    fun forget(context: Context, promptId: String) {
        val entries = all(context)
        if (entries.removeAll { it.promptId == promptId }) persist(context, entries)
    }

    /** Drops every take of one chain, for when the chain itself was deleted. */
    fun forgetChain(context: Context, chainId: String) {
        val entries = all(context)
        if (entries.removeAll { it.chainId == chainId }) persist(context, entries)
    }
}
