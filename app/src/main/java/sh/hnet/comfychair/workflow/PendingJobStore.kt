package sh.hnet.comfychair.workflow

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Survives process death: the only way to find a job again after Android kills the app or the
 * WebSocket stays down long enough to drop the in-memory task.
 *
 * Keyed by promptId so a reconnect can ask `/history` for exactly the jobs this device started —
 * other clients' queue entries are never adopted.
 */
class PendingJobStore(context: Context) {

    data class PendingJob(
        val promptId: String,
        val serverId: String,
        val workflowName: String,
        val submittedAt: Long,
        val state: String
    )

    private val prefs = context.applicationContext
        .getSharedPreferences("h3_pending_jobs", Context.MODE_PRIVATE)

    fun save(job: PendingJob) = synchronized(LOCK) {
        val all = load().toMutableMap()
        all[job.promptId] = job
        write(prune(all.values, System.currentTimeMillis(), job.promptId))
    }

    fun updateState(promptId: String, state: String) = synchronized(LOCK) {
        val all = load().toMutableMap()
        val existing = all[promptId] ?: return@synchronized
        all[promptId] = existing.copy(state = state)
        write(all.values)
    }

    fun remove(promptId: String) = synchronized(LOCK) {
        val all = load().toMutableMap()
        all.remove(promptId)
        write(all.values)
    }

    /**
     * Jobs that still need a `/history` check, oldest first.
     *
     * Expired rows (older than [MAX_AGE_MS]) and rows of finished/failed states are left out on
     * read as well: pruning only on save() meant a ledger with two stale rows kept counting and
     * waking the background watch until the next H3 submission happened.
     */
    fun pending(): List<PendingJob> =
        prune(load().values, System.currentTimeMillis())
            .filter { it.state in LIVE_STATES }
            .sortedBy { it.submittedAt }

    fun load(): Map<String, PendingJob> {
        val raw = prefs.getString(KEY, "[]").orEmpty()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, PendingJob>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("promptId")
            if (id.isEmpty()) continue
            out[id] = PendingJob(
                promptId = id,
                serverId = o.optString("serverId"),
                workflowName = o.optString("workflowName"),
                submittedAt = o.optLong("submittedAt"),
                state = o.optString("state", "QUEUED")
            )
        }
        return out
    }

    private fun write(jobs: Collection<PendingJob>) {
        val arr = JSONArray()
        jobs.forEach { job ->
            arr.put(
                JSONObject()
                    .put("promptId", job.promptId)
                    .put("serverId", job.serverId)
                    .put("workflowName", job.workflowName)
                    .put("submittedAt", job.submittedAt)
                    .put("state", job.state)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).commit()
    }

    companion object {
        private val LOCK = Any()
        private const val KEY = "jobs"

        /** 还在等结果的两种状态；其余都是终态，留着没有用处。 */
        val LIVE_STATES = setOf("QUEUED", "RUNNING")

        /** 超过这么久还没等到结果的记录，再怎么查也不会再变成有用的东西。 */
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        /**
         * 清掉不再需要查的记录：已到终态（完成或失败）的、以及放了超过 [MAX_AGE_MS] 的。
         * 以前只把状态改成完成/失败、从不删除，这个本地账本只涨不减，越用越大。
         */
        internal fun prune(
            jobs: Collection<PendingJob>,
            now: Long,
            keepId: String? = null
        ): List<PendingJob> = jobs.filter { job ->
            job.promptId == keepId || (job.state in LIVE_STATES && now - job.submittedAt <= MAX_AGE_MS)
        }
    }
}
