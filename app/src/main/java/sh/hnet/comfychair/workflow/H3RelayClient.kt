package sh.hnet.comfychair.workflow

import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.ComfyUIClient
import sh.hnet.comfychair.connection.ConnectionManager

/**
 * Reads the server-side relay plugin.
 *
 * 连拍 is not something the phone can do on its own any more: the whole chain runs inside
 * ComfyUI, so a phone-only switch would promise chains nothing is going to run. Everything
 * here answers one question — is there a plugin that will take this chain, and how many
 * pictures does the template it drives really hold.
 */
object H3RelayClient {

    /**
     * The oldest plugin this app will chain against. It is 1.1.0, not 1.0.0: every chain this app
     * sends carries `plan[i].graph`, and a plugin that predates caller-built graphs answers
     * `template_unknown` to exactly that request. Accepting 1.0.0 here would let the user stage a
     * whole chain and only be told it cannot run after pressing start.
     */
    const val MIN_VERSION = "1.1.0"

    /**
     * The first plugin that runs a caller-built graph (`plan[i].graph`) instead of rebuilding
     * every segment from its own template. Below this one a chain is built from the plugin's
     * bundled model and LoRA, so a phone that paints its own graph must not send one.
     */
    const val GRAPH_MIN_VERSION = "1.1.0" // keep equal to MIN_VERSION: nothing below 1.1.0 runs a chain

    /**
     * The first plugin whose `stop` takes `cancelCurrent`: it interrupts the prompt that is
     * running right now instead of letting it finish. Older plugins ignore the field, so the
     * body is only ever sent to one that admits to this version.
     */
    const val CANCEL_MIN_VERSION = "1.2.0"

    /**
     * The first plugin that takes `policy.segmentTimeoutSec` on a chain: it cancels a segment
     * that runs past the wait instead of letting it hold the queue all night. An older one does
     * not know the field, so it is only sent to a plugin that admits to this version.
     */
    const val POLICY_MIN_VERSION = "1.2.1"

    /**
     * The first plugin that counts queueing and generating separately, and that answers
     * `/h3relay/system`. Both arrived together, so one version names both; a plugin that
     * publishes `capabilities` is asked for the name instead of the version.
     */
    const val SPLIT_TIMER_MIN_VERSION = "1.3.8"

    private const val INFO_ROUTE = "/h3relay/info"

    /** RAM and graphics-card readings; absent on any plugin older than 1.3.8. */
    private const val SYSTEM_ROUTE = "/h3relay/system"
    /**
     * Where a caller-built graph wants the previous segment's last frame. It cannot name a
     * socket, because that is its own template's business, so it writes this string in the
     * image slot and the plugin swaps the real filename in before submitting.
     */
    const val TAIL_PLACEHOLDER = "h3relay_tail"

    private const val CHAINS_ROUTE = "/h3relay/chains"
    private const val CHAIN_ROUTE = "/h3relay/chain"
    private const val MAX_BYTES = 256L * 1024
    /** Ceiling on the pages [chains] will walk, so a server that always says "more" cannot spin. */
    private const val MAX_PAGES = 20

    /**
     * What the plugin says about itself. [reservedCapacity] is the node's own picture ceiling —
     * 9 on both reference templates — not how many sockets a template happens to wire.
     */
    data class Info(
        val version: String,
        val relayTemplates: List<String>,
        val refSlots: Map<String, Int>,
        val tailBackoffMs: List<Long>,
        /**
         * What this build says it can do. Asked instead of comparing version strings: a
         * feature can land in a patch that a guessed version range would miss, and the
         * list is additive, so an older plugin simply answers fewer names.
         */
        val capabilities: Set<String> = emptySet()
    ) {
        fun capacity(templateId: String): Int = refSlots[templateId] ?: 0

        fun can(name: String): Boolean = capabilities.contains(name)
    }

    /** The plugin, or null when this server has none, it is switched off, or it is too old. */
    suspend fun info(client: ComfyUIClient): Info? = when (
        val answer = client.getText(INFO_ROUTE, MAX_BYTES)
    ) {
        is ComfyUIClient.TextResult.Ok -> parse(answer.text)
        else -> null
    }

    fun parse(text: String): Info? = try {
        val root = JSONObject(text)
        val version = root.optString("version")
        when {
            root.optString("plugin") != "h3-relay" -> null
            !root.optBoolean("enabled", true) -> null
            !atLeast(version, MIN_VERSION) -> null
            else -> {
                val templates = root.relayTemplateIds()
                if (templates.isEmpty()) null else {
                    Info(
                        version = version,
                        relayTemplates = templates,
                        refSlots = root.optJSONObject("refSlots")?.toStringIntMap().orEmpty(),
                        tailBackoffMs = root.optJSONArray("tailBackoffMs")?.toLongList().orEmpty(),
                        capabilities = root.optJSONArray("capabilities")?.let { array ->
                            (0 until array.length()).mapNotNull { array.optString(it).ifBlank { null } }
                                .toSet()
                        }.orEmpty()
                    )
                }
            }
        }
    } catch (_: Exception) {
        null
    }

    /** Numeric comparison, so 1.10.0 is newer than 1.2.0 instead of alphabetically smaller. */
    fun atLeast(version: String, minimum: String): Boolean {
        val have = numbers(version)
        val need = numbers(minimum)
        if (have.isEmpty() || need.isEmpty()) return false
        for (index in 0 until maxOf(have.size, need.size)) {
            val a = have.getOrElse(index) { 0 }
            val b = need.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return true
    }

    /**
     * The numeric parts of a version string. A suffix (`1.3.15-dev`, `1.3.15+build7`) and a
     * leading `v` are dropped before splitting; splitting first turned `15-dev` into nothing,
     * so `1.3.15-dev` read as `1.3` and lost to `1.3.8`.
     */
    private fun numbers(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .mapNotNull { part -> part.trim().takeWhile { it.isDigit() }.toIntOrNull() }

    /** Where the current prompt is on the server: on the card, or in line for it. */
    const val SPOT_ON_CARD = "on_card"
    const val SPOT_IN_LINE = "in_line"

    /** Why a chain stopped, when the reason is one a client acts on differently. */
    object ErrorCode {
        /**
         * The queue never freed up inside `policy.queueTimeoutSec`. Nothing was generated,
         * so nothing was lost — the segment may simply be tried again.
         */
        const val QUEUE_TIMEOUT = "queue_timeout"
    }

    /** The states a chain reports in `state`. */
    object ChainState {
        const val QUEUED = "queued"
        const val RUNNING = "running"
        const val PAUSED = "paused"
        const val DONE = "done"
        const val FAILED = "failed"
        const val STOPPED = "stopped"
    }

    private val ENDED = setOf(ChainState.DONE, ChainState.FAILED, ChainState.STOPPED)

    /**
     * One segment as the caller describes it.
     *
     * [graph] is a whole workflow for this segment, and only a plugin that says so in its
     * `capabilities` applies it: `GRAPH_MIN_VERSION` is the version gate the client checks
     * before offering 整图提交 at all. A plugin older than that runs the chain from its own
     * template and silently ignores [graph] — which is why the gate exists rather than a
     * comment promising it works.
     */
    data class Segment(
        val prompt: String,
        val params: JSONObject,
        val references: List<String> = emptyList(),
        val seed: Long? = null,
        val startImage: String? = null,
        val graph: JSONObject? = null
    )

    /** What `POST /h3relay/chain` answers on acceptance. [project] is the deduped name. */
    data class Accepted(
        val chainId: String,
        /** The name the server actually files this chain under, after `-2`, `-3`… */
        val project: String,
        val segments: Int,
        val queuePosition: Int,
        val duplicate: Boolean
    )

    /**
     * Everything a chain says about itself, read on a poll. Mirrors `store.summary`, so the
     * progress bar, the queue sheet and the notification can all read one object.
     */
    data class Summary(
        val chainId: String,
        val prefix: String,
        val state: String,
        val segment: Int,
        val of: Int,
        val done: Int,
        /** The running segment's own state; null when nothing is running. */
        val stage: String?,
        val pauseRequested: Boolean,
        val templateId: String?,
        val claimed: Boolean,
        val error: String?,
        val failedAt: Int?,
        val startedAt: Long,
        val updatedAt: Long,
        /** A stop asked for while a segment is still generating; it finishes that one first. */
        val stopRequested: Boolean = false,
        /** A hard stop whose prompt is not yet confirmed gone. */
        val cancelRequested: Boolean = false,
        /**
         * Set when the plugin has asked for the prompt to be cancelled but the queue has not
         * confirmed it is gone: "stopping", not "stopped". Reading the state here instead of
         * trusting [state] is what keeps a finished chain from looking like a live one.
         */
        val cancelState: String? = null,
        /** The last segment's outcome could not be established; nobody may guess it. */
        val needsReview: Boolean = false,
        /** The chain stopped because its own record could not be written. */
        val storageFailed: Boolean = false,
        /** Some segment's local file is missing or changed on disk since it was recorded. */
        val needsReconcile: Boolean = false,
        /** Segments whose video has been checked and is intact. */
        val checked: Int = 0,
        /** Segments whose video is recorded but unreadable. */
        val broken: Int = 0,
        /** Segments whose tail was cut from a version that has since changed. */
        val stale: Int = 0,
        val archived: Boolean = false,
        val priority: Int = 0,
        val promptId: String? = null,
        /**
         * Why the chain stopped, when the reason is not a broken render. `queue_timeout`
         * means the queue never freed up and nothing was generated at all — a retry is the
         * right offer for that, and only that.
         */
        val errorCode: String? = null,
        /** "on_card" / "in_line" / null: where the current prompt is, as the server sees it. */
        val spot: String? = null,
        /** Seconds the current segment has waited for the card, and seconds it has been on it. */
        val queuedSec: Int = 0,
        val runningSec: Int = 0
    ) {
        /** No further segment will start on its own. */
        val ended: Boolean get() = state in ENDED
        val running: Boolean get() = state == ChainState.RUNNING

        /**
         * Waiting for the card, not working on it.
         *
         * Read from [spot] where the plugin says so; a plugin that predates the field reports
         * only `running`, so a live chain there is assumed to be generating — the old answer,
         * not a new guess.
         */
        val queued: Boolean get() = !ended && spot == SPOT_IN_LINE

        /** On the card: this is the segment whose progress the phone may show. */
        val generating: Boolean get() = !ended && (spot == null || spot == SPOT_ON_CARD)

        /** 1-based number of the segment being worked on, for "第 n / N 段". */
        val current: Int get() = segment.coerceIn(1, of.coerceAtLeast(1))
    }

    /** Why a chain was refused; the caller turns this into a localized sentence. */
    enum class Failure(val wire: String) {
        TEMPLATE_UNKNOWN("template_unknown"),
        TEMPLATE_NO_RELAY("template_no_relay"),
        TEMPLATE_BROKEN("template_broken"),
        TEMPLATE_MISMATCH("template_mismatch"),
        BAD_SEGMENTS("bad_segments"),
        BAD_PLAN("bad_plan"),
        REFERENCE_MISSING("reference_missing"),
        BAD_REFERENCES("bad_references"),
        TOO_MANY_REFERENCES("too_many_references"),
        START_MISSING("start_missing"),
        DISK_FULL("disk_full"),
        BAD_NUMBERING("bad_numbering"),
        BAD_PROJECT("bad_project"),
        BAD_JSON("bad_json"),
        BAD_CHAIN_ID("bad_chain_id"),
        UNKNOWN_CHAIN("unknown_chain"),
        /** The same chain id is already on the server: an earlier attempt landed. */
        DUPLICATE_CHAIN("duplicate_chain"),
        /**
         * The id is taken by a different plan.
         *
         * Not the same thing as [DUPLICATE_CHAIN]: there the earlier attempt is this plan
         * and can be adopted, here the server is holding a chain this request does not
         * describe — a retry that rebuilt the graphs after the settings changed, most
         * often. Adopting it would show one chain while the phone believes another.
         */
        DUPLICATE_MISMATCH("duplicate_mismatch"),
        DISABLED("disabled"),
        /** 重跑那一段时：它自己正在被跑，插件要的是先停下来。 */
        NOT_IDLE("still_running"),
        /** 归档的链不参与调度，重跑会排在队列里却永远不跑。 */
        ARCHIVED("archived"),
        /** 等人工确认的链：重跑会抹掉旧提示词留下的唯一线索。 */
        PROTECTED("protected"),
        BAD_SEGMENT("bad_segment"),
        /** 后面还有已完成的段，必须说明只重本段还是连带重跑。 */
        MODE_REQUIRED("mode_required"),
        UNKNOWN("");

        companion object {
            fun of(code: String?): Failure =
                entries.firstOrNull { it != UNKNOWN && it.wire == code } ?: UNKNOWN
        }
    }

    /** A refusal carries the plugin's own text and, for a reference ceiling, the slot count. */
    data class Refused(val failure: Failure, val message: String?, val slots: Int?)

    sealed interface Answer<out T> {
        data class Ok<T>(val value: T) : Answer<T>
        data class Rejected(val refused: Refused) : Answer<Nothing>
        /** The chain is gone: the plugin restarted or the record was pruned. */
        data object Gone : Answer<Nothing>
        data class Unreachable(val message: String?) : Answer<Nothing>
    }

    // ---- wire -------------------------------------------------------------------------

    /**
     * Builds the body `POST /h3relay/chain` expects; [project] is the user's chain name.
     *
     * The id is the chain's identity from before the first byte goes out: the plugin refuses a
     * submission without one, and it is what makes a retry land on the same chain instead of a
     * second copy. Whoever calls this owns keeping [chainId] stable across attempts.
     */
    fun chainBody(
        chainId: String,
        templateId: String,
        project: String,
        segments: List<Segment>,
        segmentTimeoutSec: Int? = null,
        /**
         * How long a segment may wait for the card. `null` sends nothing (the plugin's own
         * default), `0` sends "no limit", a positive number sends seconds.
         */
        queueTimeoutSec: Int? = null,
        /**
         * This app's own WebSocket id, so the plugin hands each segment to the queue under
         * it. ComfyUI addresses every per-prompt event — `execution_start`, `executing`,
         * `progress`, `executed`, `execution_error`, and the preview node's frames — to the
         * socket named in the graph's `client_id`, and drops them when no socket carries
         * that id. A chain submitted under the plugin's own name therefore ran with nobody
         * watching: the phone saw a percentage and nothing else. `null` sends nothing, which
         * is what a plugin older than 1.3.13 does anyway.
         */
        notifyClientId: String? = null,
        /** 所属剧集与章节：插件 1.3.17 起按它把视频放进 剧集/章节/项目 三层文件夹，老插件忽略。 */
        seriesId: String = "",
        seriesName: String = "",
        chapterId: String = "",
        chapterName: String = ""
    ): JSONObject {
        val plan = JSONArray()
        segments.forEach { segment ->
            plan.put(
                JSONObject()
                    .put("prompt", segment.prompt)
                    .put("params", segment.params)
                    .put("references", JSONArray(segment.references))
                    .apply {
                        segment.seed?.let { put("seed", it) }
                        segment.startImage?.let { put("startImage", it) }
                        // Only a plugin that understands a whole graph gets one; an older one
                        // would ignore it and apply its own template instead.
                        segment.graph?.let { put("graph", it) }
                    }
            )
        }
        return JSONObject()
            .put("chainId", chainId)
            .put("templateId", templateId)
            .put("segments", segments.size)
            .put("plan", plan)
            .put("numbering", JSONObject().put("prefix", project).apply {
                if (seriesId.isNotBlank() && chapterId.isNotBlank()) {
                    put("seriesId", seriesId)
                    put("series", seriesName)
                    put("chapterId", chapterId)
                    put("chapter", chapterName)
                }
            })
            .apply {
                // 单段最长等待由手机端发：插件按它掐掉卡住的段。不发就由插件用自己的默认值。
                // 排队兜底同一个 policy，0 表示不限制；两个字段互不影响，插件分开计时。
                val policy = JSONObject()
                if (segmentTimeoutSec != null && segmentTimeoutSec > 0) {
                    policy.put("segmentTimeoutSec", segmentTimeoutSec)
                }
                if (queueTimeoutSec != null && queueTimeoutSec >= 0) {
                    policy.put("queueTimeoutSec", queueTimeoutSec)
                }
                if (policy.length() > 0) put("policy", policy)
                if (!notifyClientId.isNullOrBlank()) put("notifyClientId", notifyClientId)
            }
    }

    suspend fun submitChain(client: ComfyUIClient, body: JSONObject): Answer<Accepted> =
        when (val answer = client.postJson(CHAIN_ROUTE, body.toString(), MAX_BYTES)) {
            is ComfyUIClient.TextResult.Ok -> parseAccepted(answer.text)
            // The refusal carries the reason ("duplicate_chain", "graph_broken", …). Dropping
            // it made every 409 look the same, so a chain the server had already accepted
            // could not be told apart from one it was rejecting.
            is ComfyUIClient.TextResult.HttpError -> Answer.Rejected(refusalOf(answer))
            is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
            is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
        }

    suspend fun chain(client: ComfyUIClient, chainId: String): Answer<Summary> =
        when (val answer = get(client, "$CHAIN_ROUTE/${quote(chainId)}") { it }) {
            is Answer.Ok -> parseSummary(answer.value)
            is Answer.Rejected -> answer
            is Answer.Gone -> Answer.Gone
            is Answer.Unreachable -> answer
        }

    private data class Page(val rows: List<Summary>, val more: Boolean)

    /**
     * Every chain the plugin remembers, newest first, collected a page at a time.
     *
     * 1.2.0 pages with `limit` / `offset` and answers `more`; an older plugin ignores both and
     * sends the whole list without a `more` key, which reads as a last page here. So the same
     * call works against either, and a server that keeps claiming there is more cannot spin
     * forever: [MAX_PAGES] caps the walk.
     */
    suspend fun chains(client: ComfyUIClient, pageSize: Int = 50): Answer<List<Summary>> {
        val collected = mutableListOf<Summary>()
        var offset = 0
        repeat(MAX_PAGES) {
            val page = offset
            val answer = get(client, "$CHAINS_ROUTE?limit=$pageSize&offset=$page") { text ->
                val root = JSONObject(text)
                val list = root.optJSONArray("chains") ?: JSONArray()
                val rows = (0 until list.length()).mapNotNull { list.optJSONObject(it)?.toSummary() }
                val total = if (root.has("total")) root.optInt("total", 0) else null
                Page(rows, more = root.optBoolean("more", total != null && page + rows.size < total))
            }
            when (answer) {
                is Answer.Ok -> {
                    val (rows, more) = answer.value
                    collected += rows
                    if (!more || rows.isEmpty()) return Answer.Ok(collected)
                    offset = page + rows.size
                }
                is Answer.Rejected -> return answer
                is Answer.Gone -> return Answer.Gone
                is Answer.Unreachable -> return answer
            }
        }
        return Answer.Ok(collected)
    }

    /** The files a chain has written so far, and whether they were already taken. */
    data class Files(val chainId: String, val claimed: Boolean, val files: List<FileRef>)

    data class FileRef(
        val index: Int,
        val kind: String,
        val path: String,
        val bytes: Long,
        val promptId: String? = null
    )

    suspend fun results(client: ComfyUIClient, chainId: String): Answer<Files> =
        get(client, "$CHAIN_ROUTE/${quote(chainId)}/results") { text ->
            val root = JSONObject(text)
            val list = root.optJSONArray("files") ?: JSONArray()
            Files(
                chainId = root.optString("chainId"),
                claimed = root.optBoolean("claimed"),
                files = (0 until list.length()).mapNotNull { position ->
                    val item = list.optJSONObject(position) ?: return@mapNotNull null
                    val path = item.optString("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    FileRef(
                        index = item.optInt("index", 0),
                        kind = item.optString("kind", "video"),
                        path = path,
                        bytes = item.optLong("bytes", 0L),
                        promptId = item.optString("promptId").takeIf { it.isNotBlank() && it != "null" }
                    )
                }
            )
        }

    /**
     * Marks the results as taken, so a second phone in the same account never imports the same
     * clip twice. Claiming is the last step: a chain claimed before its files are downloaded
     * would have no way back to them.
     */
    suspend fun claim(client: ComfyUIClient, chainId: String): Answer<Unit> =
        when (val answer = client.postJson("$CHAIN_ROUTE/${quote(chainId)}/claimed", "{}", MAX_BYTES)) {
            is ComfyUIClient.TextResult.Ok -> Answer.Ok(Unit)
            is ComfyUIClient.TextResult.HttpError ->
                httpRefusal(answer)
            is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
            is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
        }

    /**
     * pause / resume / stop.
     *
     * [cancelCurrent] turns `stop` from "let the running segment finish" into "interrupt it now,
     * the clip is lost". Only a 1.2.0+ plugin honours it, so the field is dropped for anything
     * older rather than sent and hoped for.
     */
    suspend fun control(
        client: ComfyUIClient,
        chainId: String,
        action: String,
        cancelCurrent: Boolean = false
    ): Answer<Summary> {
        val body = JSONObject()
        if (cancelCurrent && action == "stop" && supportsCancel(client)) body.put("cancelCurrent", true)
        return when (
            val answer = client.postJson("$CHAIN_ROUTE/${quote(chainId)}/$action", body.toString(), MAX_BYTES)
        ) {
            is ComfyUIClient.TextResult.Ok -> parseSummary(answer.text)
            is ComfyUIClient.TextResult.HttpError ->
                httpRefusal(answer)
            is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
            is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
        }
    }

    /** One segment's row out of `/h3relay/chain/{id}`, which is the only route that carries them. */
    data class SegmentRow(
        val index: Int,
        val state: String,
        val note: String?,
        val attempts: Int,
        val video: String?,
        val tailError: String?,
        val integrity: String?,
        val segmentMs: Long?,
        /**
         * 这一段的结果是从一个已经变了的起点出来的。
         *
         * 只重跑中间某一段时，插件会把它后面已完成的段原样保留、但打上这个标记：文件还在，
         * 只是接的那个尾帧已经不是现在这个了。链级摘要只给总数，具体是哪几段只有这里说得清。
         */
        val stale: Boolean = false,
        /** 这一段现在用哪个种子画。重跑会换一个，这里是唯一能看出来的地方。 */
        val seed: Long? = null
    )

    data class Detail(val archived: Boolean, val rows: List<SegmentRow>)

    /** What a chain looks like segment by segment: the rows the 明细 sheet shows. */
    // ---- hardware readings (plugin 1.3.8) ------------------------------------------------

    /** One graphics card, as far as the server could measure it. Missing fields stay null. */
    data class Card(
        val index: Int,
        val name: String,
        val util: Int? = null,
        val vramUsed: Long? = null,
        val vramTotal: Long? = null,
        val vramPercent: Float? = null,
        val temperature: Float? = null
    )

    /**
     * RAM and the graphics cards of the machine running ComfyUI.
     *
     * Nothing here is invented: a server without a GPU answers with no cards, and a binding
     * that cannot read a temperature leaves it out. [any] is what decides whether the panel
     * has a row to draw at all.
     */
    data class SystemReadings(
        val at: Long = 0L,
        val ramUsed: Long? = null,
        val ramTotal: Long? = null,
        val ramPercent: Float? = null,
        val cards: List<Card> = emptyList()
    ) {
        val any: Boolean get() = ramPercent != null || cards.isNotEmpty()
        val card: Card? get() = cards.firstOrNull()
    }

    /** Null when this server has no plugin new enough to answer, or it cannot be read. */
    suspend fun system(client: ComfyUIClient): SystemReadings? =
        when (val answer = client.getText(SYSTEM_ROUTE, MAX_BYTES)) {
            is ComfyUIClient.TextResult.Ok -> parseSystem(answer.text)
            else -> null
        }

    fun parseSystem(text: String): SystemReadings? = try {
        val root = JSONObject(text)
        if (root.optString("error").isNotBlank()) null else {
            val ram = root.optJSONObject("ram")
            val cards = root.optJSONArray("gpus")?.let { array ->
                (0 until array.length()).mapNotNull { position ->
                    val item = array.optJSONObject(position) ?: return@mapNotNull null
                    Card(
                        index = item.optInt("index", position),
                        name = item.optString("name").ifBlank { "GPU $position" },
                        util = item.numberOrNull("util")?.toInt(),
                        vramUsed = item.numberOrNull("vramUsed")?.toLong(),
                        vramTotal = item.numberOrNull("vramTotal")?.toLong(),
                        vramPercent = item.numberOrNull("vramPercent")?.toFloat(),
                        temperature = item.numberOrNull("temperature")?.toFloat()
                    )
                }
            }.orEmpty()
            SystemReadings(
                at = root.optLong("at", 0L),
                ramUsed = ram?.numberOrNull("used")?.toLong(),
                ramTotal = ram?.numberOrNull("total")?.toLong(),
                ramPercent = ram?.numberOrNull("percent")?.toFloat(),
                cards = cards
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun JSONObject.numberOrNull(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }

    suspend fun detail(client: ComfyUIClient, chainId: String): Answer<Detail> =
        when (val answer = get(client, "$CHAIN_ROUTE/${quote(chainId)}") { parseDetail(it) }) {
            is Answer.Ok -> answer
            is Answer.Rejected -> answer
            is Answer.Gone -> Answer.Gone
            is Answer.Unreachable -> answer
        }

    /**
     * The same reading, for the tests: what a row says about re-runs is worth pinning down —
     * 「起点已变」and the seed are the only two things that tell a re-run row from an untouched one.
     */
    fun parseDetailText(text: String): Detail = parseDetail(text)

    /**
     * Runs one segment again.
     *
     * `target_only` redoes just that segment; `target_and_following` takes everything after it too.
     * The plugin refuses the second shape for a chain that has nothing after the target, and asks
     * for a mode when the segments behind the target already have results — redoing them is GPU
     * time the caller has to agree to.
     */
    suspend fun retrySegment(
        client: ComfyUIClient,
        chainId: String,
        index: Int,
        mode: String? = null
    ): Answer<Summary> {
        val body = JSONObject()
        if (!mode.isNullOrBlank()) body.put("mode", mode)
        return when (
            val answer = client.postJson(
                "$CHAIN_ROUTE/${quote(chainId)}/segment/$index/retry", body.toString(), MAX_BYTES
            )
        ) {
            is ComfyUIClient.TextResult.Ok -> parseSummary(answer.text)
            is ComfyUIClient.TextResult.HttpError ->
                httpRefusal(answer)
            is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
            is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
        }
    }

    suspend fun archive(client: ComfyUIClient, chainId: String, archived: Boolean = true): Answer<Summary> =
        when (
            val answer = client.postJson(
                "$CHAIN_ROUTE/${quote(chainId)}/archive",
                JSONObject().put("archived", archived).toString(), MAX_BYTES
            )
        ) {
            is ComfyUIClient.TextResult.Ok -> parseSummary(answer.text)
            is ComfyUIClient.TextResult.HttpError ->
                httpRefusal(answer)
            is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
            is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
        }

    /**
     * What a delete actually did.
     *
     * Two separate answers: the record is gone either way, and [kept] lists the files the
     * plugin refused to remove — one held open by another program, a file another chain also
     * names, a result from before the plugin recorded where it lived. Reporting only [files]
     * told the user a delete had finished when half of it had not run.
     */
    data class Removed(
        val files: Int,
        val kept: List<String> = emptyList(),
        val keptBecause: List<String> = emptyList()
    ) {
        /** True when the record was deleted but some of its files were not. */
        val partial: Boolean get() = kept.isNotEmpty()
    }

    /**
     * Deletes the chain on the server, and — when asked — the videos it wrote.
     *
     * The plugin refuses a chain that is still queued or running, because its record is the only
     * place that says what is on the card.
     */
    /**
     * Reads a successful delete. Also the seam the tests use: the interesting part is what
     * the answer says about the files that stayed behind.
     */
    fun parseRemoved(text: String): Removed = parseRemoved(JSONObject(text))

    private fun parseRemoved(root: JSONObject): Removed {
        val skipped = root.optJSONArray("skipped") ?: JSONArray()
        val rows = (0 until skipped.length()).mapNotNull { skipped.optJSONObject(it) }
        return Removed(
            files = root.optJSONArray("files")?.length() ?: 0,
            kept = rows.mapNotNull { row -> row.optString("file").ifBlank { null } },
            keptBecause = rows.mapNotNull { row -> row.optString("reason").ifBlank { null } }
        )
    }

    suspend fun deleteChain(
        client: ComfyUIClient,
        chainId: String,
        withOutputs: Boolean = false
    ): Answer<Removed> {
        val path = "$CHAIN_ROUTE/${quote(chainId)}" + if (withOutputs) "?outputs=1" else ""
        return when (val answer = client.deleteText(path, MAX_BYTES)) {
            is ComfyUIClient.TextResult.Ok -> {
                val root = try {
                    JSONObject(answer.text)
                } catch (_: Exception) {
                    null
                }
                when {
                    root == null -> Answer.Unreachable("unreadable answer")
                    root.errorCode().isNotBlank() ->
                        if (Failure.of(root.errorCode()) == Failure.UNKNOWN_CHAIN) Answer.Gone
                        else Answer.Rejected(Refused(
                            Failure.of(root.errorCode()),
                            root.optString("message").ifBlank { null },
                            null
                        ))
                    else -> Answer.Ok(parseRemoved(root))
                }
            }
            is ComfyUIClient.TextResult.HttpError ->
                httpRefusal(answer)
            is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
            is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
        }
    }

    private fun parseDetail(text: String): Detail {
        val root = JSONObject(text)
        val rows = root.optJSONArray("segments") ?: JSONArray()
        return Detail(
            archived = root.optBoolean("archived"),
            rows = (0 until rows.length()).mapNotNull { position ->
                val row = rows.optJSONObject(position) ?: return@mapNotNull null
                val timings = row.optJSONObject("timings") ?: JSONObject()
                SegmentRow(
                    index = row.optInt("index", position + 1),
                    state = row.optString("state"),
                    note = row.optString("note").takeIf { it.isNotBlank() && it != "null" },
                    attempts = row.optJSONArray("attempts")?.length() ?: 0,
                    video = row.optString("videoName").takeIf { it.isNotBlank() && it != "null" },
                    tailError = row.optString("tailError").takeIf { it.isNotBlank() && it != "null" },
                    integrity = row.optJSONObject("integrity")
                        ?.optString("status")
                        ?.takeIf { it.isNotBlank() && it != "null" },
                    segmentMs = timings.optLong("segmentMs", 0L).takeIf { it > 0 },
                    stale = row.optBoolean("stale", false),
                    // 老插件没有这个字段：读出来是 0，界面上就不显示种子这一行。
                    seed = row.optLong("seed", 0L).takeIf { it > 0 }
                )
            }
        )
    }

    /**
     * True when the plugin on the current server is new enough to cut a running prompt. Uses the
     * cached probe of that same server, and asks once when there is none — a stop that quietly
     * degrades to the soft kind is worse than one extra round trip.
     */
    private suspend fun supportsCancel(client: ComfyUIClient): Boolean {
        val known = H3RelayState.forServer(ConnectionManager.currentServerId) ?: info(client)
        return known?.version?.let { atLeast(it, CANCEL_MIN_VERSION) } == true
    }

    /**
     * True when the plugin understands `policy.segmentTimeoutSec`. Same caching as
     * [supportsCancel]: the last probe of this server, or one round trip when there is none.
     */
    suspend fun supportsSegmentTimeout(client: ComfyUIClient): Boolean {
        val known = H3RelayState.forServer(ConnectionManager.currentServerId) ?: info(client)
        return known?.version?.let { atLeast(it, POLICY_MIN_VERSION) } == true
    }

    /**
     * True when the plugin takes `policy.queueTimeoutSec` and publishes the two clocks.
     *
     * Asked by capability name first: that list is what a plugin writes when it means it,
     * and a version comparison is only the fallback for builds that predate the list.
     */
    suspend fun supportsSplitTimers(client: ComfyUIClient): Boolean {
        val known = H3RelayState.forServer(ConnectionManager.currentServerId) ?: info(client)
        return known?.let { it.can("splitTimers") || atLeast(it.version, SPLIT_TIMER_MIN_VERSION) } == true
    }

    /** True when `/h3relay/system` exists on this server. */
    suspend fun supportsSystem(client: ComfyUIClient): Boolean {
        val known = H3RelayState.forServer(ConnectionManager.currentServerId) ?: info(client)
        return known?.let { it.can("systemStats") || atLeast(it.version, SPLIT_TIMER_MIN_VERSION) } == true
    }

    // ---- parsing ----------------------------------------------------------------------

    fun parseSummary(text: String): Answer<Summary> = try {
        val root = JSONObject(text)
        val code = root.errorCode()
        if (code.isNotBlank() && !root.isChainReading()) {
            if (code == Failure.UNKNOWN_CHAIN.wire) Answer.Gone
            else Answer.Rejected(Refused(Failure.of(code), root.optString("message").ifBlank { null },
                if (root.has("slots")) root.optInt("slots", 0) else null))
        } else {
            Answer.Ok(root.toSummary())
        }
    } catch (_: Exception) {
        Answer.Unreachable("unreadable answer")
    }

    /**
     * A refusal whose body could not be read as JSON still has a status code worth keeping.
     *
     * `duplicate_chain` arrives as a 409 with a JSON body; a 400 from something in front of
     * the plugin arrives as plain text. Both must reach the caller as their own reason.
     */
    fun refusalOf(error: ComfyUIClient.TextResult.HttpError): Refused {
        val body = error.body.orEmpty()
        val code = try {
            if (body.isBlank()) "" else JSONObject(body).errorCode()
        } catch (_: Exception) {
            ""
        }
        val message = try {
            if (body.isBlank()) null else JSONObject(body).optString("message").ifBlank { null }
        } catch (_: Exception) {
            body.trim().take(200).ifBlank { null }
        }
        return Refused(Failure.of(code), message, null)
    }

    /**
     * 一条路由说「没有这条链」，就按「这条链已经不在了」处理，不看它挂在哪个状态码上。
     *
     * 插件平时答 404，但重启中的插件、反向代理、以及把拒绝塞进 200 的分支都可能让同一句话
     * 从别的口子回来。以前只有 404 被认成「链没了」，其余一路走到界面上，弹出来的是那串
     * 英文码 `unknown_chain`——用户看到的正是这个。链没了不是拒绝，是一次谁都没做错的事实。
     */
    private fun goneIfMissing(answer: Answer<Nothing>): Answer<Nothing> =
        if (answer is Answer.Rejected && answer.refused.failure == Failure.UNKNOWN_CHAIN) Answer.Gone
        else answer

    /** 一次 POST/GET 的失败回答，认「没有这条链」为 Gone，其余照旧带回拒绝理由。 */
    private fun httpRefusal(error: ComfyUIClient.TextResult.HttpError): Answer<Nothing> =
        if (error.code == 404) Answer.Gone else goneIfMissing(Answer.Rejected(refusalOf(error)))

    private fun bodyRefusal(error: ComfyUIClient.TextResult.HttpError): Answer<Nothing> =
        if (error.code == 404) Answer.Gone
        else goneIfMissing(error.body?.let { parseError(it) }
            ?: Answer.Rejected(Refused(Failure.UNKNOWN, "HTTP ${error.code}", null)))

    fun parseAccepted(text: String): Answer<Accepted> = try {
        val root = JSONObject(text)
        val code = root.errorCode()
        when {
            code.isNotBlank() -> if (Failure.of(code) == Failure.UNKNOWN_CHAIN) Answer.Gone
            else Answer.Rejected(Refused(
                Failure.of(code), root.optString("message").ifBlank { null },
                if (root.has("slots")) root.optInt("slots", 0) else null
            ))
            !root.optBoolean("accepted") -> Answer.Rejected(Refused(Failure.UNKNOWN, null, null))
            else -> Answer.Ok(Accepted(
                chainId = root.optString("chainId"),
                // Echoed back because the plugin is the one that knows whether the name was
                // free; the phone never invents a `-2` of its own.
                project = root.optString("project"),
                segments = root.optInt("segments", 0),
                queuePosition = root.optInt("queuePosition", 0),
                duplicate = root.optBoolean("duplicate")
            ))
        }
    } catch (_: Exception) {
        Answer.Unreachable("unreadable answer")
    }

    private fun JSONObject.toSummary(): Summary = Summary(
        chainId = optString("chainId"),
        prefix = optString("prefix"),
        state = optString("state"),
        segment = optInt("segment", 0),
        of = optInt("of", 0),
        done = optInt("done", 0),
        stage = optString("stage").takeIf { it.isNotBlank() && it != "null" },
        pauseRequested = optBoolean("pauseRequested"),
        templateId = optString("templateId").takeIf { it.isNotBlank() },
        claimed = optBoolean("claimed"),
        error = optString("error").takeIf { it.isNotBlank() && it != "null" },
        failedAt = if (isNull("failedAt")) null else optInt("failedAt", 0),
        startedAt = optLong("startedAt", 0L),
        updatedAt = optLong("updatedAt", 0L),
        // 下面这些字段一直都在回答里，只是以前没人读：结果是「正在停止」看着像还在跑，
        // 「需人工确认」看着像普通失败，坏掉的旧段也无从得知。
        stopRequested = optBoolean("stopRequested"),
        cancelRequested = optBoolean("cancelRequested"),
        cancelState = optString("cancelState").takeIf { it.isNotBlank() && it != "null" },
        needsReview = optBoolean("needsReview"),
        storageFailed = optBoolean("storageFailed"),
        needsReconcile = optBoolean("needsReconcile"),
        checked = optInt("checked", 0),
        broken = optInt("broken", 0),
        stale = optInt("stale", 0),
        archived = optBoolean("archived"),
        priority = optInt("priority", 0),
        promptId = optString("promptId").takeIf { it.isNotBlank() && it != "null" },
        errorCode = optString("errorCode").takeIf { it.isNotBlank() && it != "null" },
        spot = optString("spot").takeIf { it.isNotBlank() && it != "null" },
        queuedSec = optInt("queuedSec", 0),
        runningSec = optInt("runningSec", 0)
    )

    private suspend fun <T> get(
        client: ComfyUIClient,
        path: String,
        read: (String) -> T
    ): Answer<T> = when (val answer = client.getText(path, MAX_BYTES)) {
        is ComfyUIClient.TextResult.Ok -> when (val refusal = parseError(answer.text)) {
            null -> try {
                Answer.Ok(read(answer.text))
            } catch (_: Exception) {
                Answer.Unreachable("unreadable answer")
            }
            // 「没有这条链」在 200 里回来的时候也是同一种事实，不是一次拒绝。
            else -> goneIfMissing(refusal)
        }
        is ComfyUIClient.TextResult.HttpError -> bodyRefusal(answer)
        is ComfyUIClient.TextResult.TooLarge -> Answer.Unreachable("answer too large")
        is ComfyUIClient.TextResult.Failed -> Answer.Unreachable(answer.message)
    }

    /**
     * The refusal code in a body, or "" when the body is not a refusal.
     *
     * Two runtimes, two behaviours, and only one of them was ever tested. A chain summary always
     * carries an `error` key — null when nothing went wrong. On a phone, android's org.json turns
     * that JSON null into the four-character string "null", so [optString] came back non-blank and
     * every healthy chain read as a refusal: the progress bar never moved off 0%. On the JVM the
     * real org.json library returns "" instead, so no unit test could ever have caught it.
     *
     * Hence both checks: `isNull` for the JVM, the literal "null" for the phone.
     */
    private fun JSONObject.errorCode(): String {
        if (!has("error") || isNull("error")) return ""
        val raw = optString("error")
        return if (raw == "null") "" else raw
    }

    /**
     * 这一份答复是一条链的读数，而不是一次拒绝。
     *
     * 链的摘要和明细都带一个 `error` 栏：正常是空值，停止或某段失败后写进去的是给人看的原因文字
     * （"stopped by the phone" 之类）。真正的拒绝只有代号，从来没有链编号。以前只看 `error` 有没有
     * 内容，于是在电脑端按过停止，手机上这条链的每次读数都被当成拒绝：卡片停在停止前那一刻，
     * 暂停、停止换来的都是「操作被服务器拒绝：」加一片空白。带链编号的就是读数，那句话只当
     * 失败原因用。
     */
    private fun JSONObject.isChainReading(): Boolean = has("chainId")

    /** A GET that came back 200 with an `error` body is still a refusal. */
    private fun parseError(text: String): Answer.Rejected? = try {
        val root = JSONObject(text)
        val code = root.errorCode()
        if (code.isBlank() || root.isChainReading()) null else Answer.Rejected(Refused(
            Failure.of(code), root.optString("message").ifBlank { null },
            if (root.has("slots")) root.optInt("slots", 0) else null
        ))
    } catch (_: Exception) {
        null
    }

    /** Chain ids are 1-64 safe characters; only what is already safe is put on the path. */
    private fun quote(chainId: String): String =
        java.net.URLEncoder.encode(chainId, "UTF-8")

    /**
     * Which templates may be chained. The plugin answers with `{id: digest}` so the phone can
     * also see which fingerprint a chain would be accepted against; an older one answered with a
     * plain list. Read both, because a probe that only understands one shape reports "no plugin"
     * against a server that is in fact ready.
     */
    private fun JSONObject.relayTemplateIds(): List<String> =
        optJSONArray("relayTemplates")?.toStringList()
            ?: optJSONObject("relayTemplates")
                ?.let { table -> table.keys().asSequence().toList() }
                .orEmpty()

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).mapNotNull { optString(it).takeIf { value -> value.isNotBlank() } }

    private fun JSONArray.toLongList(): List<Long> =
        (0 until length()).mapNotNull { optLong(it, -1L).takeIf { value -> value > 0 } }

    private fun JSONObject.toStringIntMap(): Map<String, Int> =
        keys().asSequence()
            .mapNotNull { key -> optInt(key, 0).takeIf { it > 0 }?.let { key to it } }
            .toMap()
}

/**
 * The last successful probe, kept so later screens do not have to ask again and so a chain
 * built from a stale answer can be told apart from one built against this server.
 */
object H3RelayState {
    @Volatile
    var info: H3RelayClient.Info? = null

    @Volatile
    var serverId: String? = null

    fun remember(serverId: String?, info: H3RelayClient.Info?) {
        this.serverId = serverId
        this.info = info
    }

    /** The probe result for [serverId], or null when it belongs to another server. */
    fun forServer(serverId: String?): H3RelayClient.Info? =
        info.takeIf { this.serverId != null && this.serverId == serverId }
}
