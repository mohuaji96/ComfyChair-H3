package sh.hnet.comfychair.queue

import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.workflow.NodeTypeRegistry

/**
 * The server queue as /queue returns it, reduced to job ids in order. The response also carries every job's full
 * workflow; of it only the jobs' prompts are kept, for the queue sheet ([parseWithPrompts]), never logged.
 *
 * @param running Jobs running now (normally one)
 * @param pending Waiting jobs in the order they will run
 * @param prompts Jobs' positive prompts, where found (only from [parseWithPrompts])
 * @param clients The `client_id` each job was submitted under. The phone knows its own id, so this is how a job
 *   that is not in the on-screen registries — a burst chain the plugin took over, say — is still recognised as ours
 *   instead of being reported as another client's work.
 */
data class QueueSnapshot(
    val running: List<String>,
    val pending: List<String>,
    val prompts: Map<String, String> = emptyMap(),
    val clients: Map<String, String> = emptyMap()
) {

    /** Whether a job is still on the server: running or waiting. */
    operator fun contains(promptId: String): Boolean = promptId in running || promptId in pending

    /** Position of a waiting job, 1 = next to run; null if it doesn't wait. */
    fun positionOf(promptId: String): Int? = pending.indexOf(promptId).takeIf { it >= 0 }?.plus(1)

    companion object {
        /** Entries are `[number, prompt_id, prompt, extra_data, outputs…]`; the number orders the queue. */
        fun parse(queueJson: JSONObject): QueueSnapshot =
            QueueSnapshot(
                running = ids(queueJson.optJSONArray("queue_running")),
                pending = ids(queueJson.optJSONArray("queue_pending")),
                clients = clients(queueJson)
            )

        /** [parse] with every job's prompt ([JobPrompts]), for the queue sheet; off the main thread (it parses). */
        fun parseWithPrompts(queueJson: JSONObject, registry: NodeTypeRegistry? = null): QueueSnapshot {
            val prompts = mutableMapOf<String, String>()
            for (key in listOf("queue_running", "queue_pending")) {
                val entries = queueJson.optJSONArray(key) ?: continue
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONArray(i) ?: continue
                    val id = entry.optString(1).takeIf { it.isNotEmpty() } ?: continue
                    val workflow = entry.optJSONObject(2)
                    (if (registry != null) JobPrompts.of(id, workflow, registry) else JobPrompts.of(id, workflow))?.let { prompts[id] = it }
                }
            }
            return parse(queueJson).copy(prompts = prompts)
        }

        /**
         * `prompt_id` -> `client_id`, for both halves of the queue. `extra_data` is the entry's fourth field; a job
         * queued without one simply has no entry here.
         */
        private fun clients(queueJson: JSONObject): Map<String, String> {
            val found = mutableMapOf<String, String>()
            for (key in listOf("queue_running", "queue_pending")) {
                val entries = queueJson.optJSONArray(key) ?: continue
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONArray(i) ?: continue
                    val id = entry.optString(1).takeIf { it.isNotEmpty() } ?: continue
                    val owner = entry.optJSONObject(3)?.optString("client_id")?.takeIf { it.isNotEmpty() }
                        ?: continue
                    found[id] = owner
                }
            }
            return found
        }

        private fun ids(entries: JSONArray?): List<String> {
            if (entries == null) return emptyList()
            return (0 until entries.length())
                .mapNotNull { entries.optJSONArray(it) }
                .mapNotNull { entry ->
                    val id = entry.optString(1).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    entry.optDouble(0, Double.MAX_VALUE) to id
                }
                .sortedBy { it.first }
                .map { it.second }
        }

        /** The workflow of a waiting job, to submit it again (moving it to the front). */
        fun pendingPrompt(queueJson: JSONObject, promptId: String): JSONObject? {
            val pending = queueJson.optJSONArray("queue_pending") ?: return null
            for (i in 0 until pending.length()) {
                val entry = pending.optJSONArray(i) ?: continue
                if (entry.optString(1) == promptId) return entry.optJSONObject(2)
            }
            return null
        }
    }
}
