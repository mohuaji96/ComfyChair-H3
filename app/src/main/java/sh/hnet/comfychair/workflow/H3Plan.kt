package sh.hnet.comfychair.workflow

import android.content.Context
import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.R

/**
 * A user-facing message: the string resource plus the arguments for its placeholders.
 *
 * Workflow code has no Context, so it carries the resource and the interface resolves it —
 * the same contract [H3Plan.Extra] uses for its labels.
 */
data class H3Message(@StringRes val resId: Int, val args: List<Any>) {
    constructor(@StringRes resId: Int, vararg args: Any) : this(resId, args.toList())

    /** Resolve against [context]; [H3Res] arguments are resolved first. */
    fun format(context: Context): String {
        if (args.isEmpty()) return context.getString(resId)
        val resolved = args.map { if (it is H3Res) context.getString(it.resId) else it }
        return context.getString(resId, *resolved.toTypedArray())
    }
}

/** A string resource passed as a placeholder argument of another [H3Message]. */
@JvmInline
value class H3Res(@StringRes val resId: Int)

/** An edit that cannot be applied; the interface renders [notice]. */
class H3EditException(val notice: H3Message) : IllegalArgumentException()

/**
 * Mode-driven binding plan for one H3 workflow.
 *
 * Everything is discovered from the file itself: node ids are never hardcoded, and a parameter is
 * only exposed when a unique, editable source can be proven by following real links. The two
 * shipped templates are therefore just data, and a user workflow with different ids resolves the
 * same way.
 *
 * T2V / I2V / FL2V share one template: the mode decides which optional frame inputs are wired
 * into the *submission copy*. The stored workflow is never rewritten by a mode switch, so images
 * uploaded for another mode stay available.
 */
object H3Plan {

    /**
     * Workspace grouping. T2V / I2V / FL2V are one window because the model treats them as a single
     * node with two optional keyframes (`MiniMaxH3ImageToVideo`), so the concrete mode is a
     * submission-time decision, never a separate file or a separate tab.
     */
    enum class Area(val label: String, @StringRes val labelRes: Int) {
        FRAMES("文生 · 图生 · 首尾帧", R.string.h3_area_frames),
        R2V("参考生视频", R.string.h3_area_r2v)
    }

    enum class Mode(val label: String, @StringRes val labelRes: Int) {
        T2V("文生视频", R.string.h3_mode_t2v),
        I2V("图生视频", R.string.h3_mode_i2v),
        FL2V("首尾帧视频", R.string.h3_mode_fl2v),
        R2V("参考生视频", R.string.h3_mode_r2v);

        val area: Area get() = if (this == R2V) Area.R2V else Area.FRAMES

        companion object {
            /** The frames window only has to look at which keyframes are filled. */
            fun forFrames(first: String?, last: String?): Mode = when {
                !last.isNullOrBlank() -> FL2V
                !first.isNullOrBlank() -> I2V
                else -> T2V
            }
        }
    }

    data class TextTarget(val nodeId: String, val input: String, val value: String)
    data class ResolutionTarget(
        val nodeId: String,
        val aspectRatio: String,
        val megapixels: Double,
        val multiple: Int
    )
    /** [expression] is the ComfyMathExpression that turns seconds into frames, when present. */
    data class DurationTarget(val nodeId: String, val input: String, val seconds: Double, val expression: String?)
    data class StepsTarget(val nodeId: String, val input: String, val steps: Int)

    /**
     * The template's own standalone-audio socket: `ref_audios.ref_audio_<n>` fed by one loader.
     * [fileInput] is the loader's filename cell (`VHS_LoadAudioUpload.audio`) — the only thing an
     * upload replaces; the link into the core node is already there and never changes.
     */
    data class AudioRef(
        val coreInput: String,
        val nodeId: String,
        val nodeClass: String,
        val fileInput: String,
        val output: Int
    )

    /**
     * A reference-video socket (`ref_videos.ref_video_0`) and the loader that feeds it.
     *
     * Same shape as [AudioRef]: [fileInput] is the loader's filename cell (`LoadVideo.file`,
     * `VHS_LoadVideo.video`), so submitting a clip only replaces that name — the wire into the core
     * node is the file's own and never rewritten.
     */
    data class VideoRef(
        val coreInput: String,
        val nodeId: String,
        val nodeClass: String,
        val fileInput: String,
        val output: Int
    )

    /** A model file cell (`UNETLoader.unet_name`, `CLIPLoader.clip_name`, `VAELoader.vae_name`). */
    data class ModelRef(
        val nodeId: String,
        val input: String,
        val value: String,
        /** The class that declared the cell; the interface asks the server for its option list. */
        val nodeClass: String = ""
    ) {
        val key: String get() = "$nodeId:$input"
        val fileName: String get() = value.substringAfterLast('\\').substringAfterLast('/')
    }

    /**
     * One independently adjustable LoRA.
     * [entryKey] is null for a plain loader and set (e.g. `lora_1`) for a multi-slot loader.
     */
    data class LoraSlot(
        val nodeId: String,
        val entryKey: String?,
        val file: String,
        val strength: Double,
        val enabled: Boolean,
        val clipStrength: Double? = null
    ) {
        val id: String get() = if (entryKey == null) nodeId else "$nodeId/$entryKey"
        val isPowerSlot: Boolean get() = entryKey != null
    }

    /**
     * A parameter the workflow really exposes but that is not part of the everyday page:
     * scheduler, sampler, denoise, seed, output fps and so on. Values are read from the file and
     * written back to the same cell, never merged into another sampling path.
     */
    data class Extra(
        val nodeId: String,
        val input: String,
        val label: String,
        val value: Any,
        val combo: Boolean,
        val hidden: Boolean = false,
        @StringRes val labelRes: Int = 0,
        /** The class that declared this cell; the interface asks the server for its option list. */
        val nodeClass: String = "",
        /** Shown on the acceleration board instead of the plain advanced list. */
        val accel: Boolean = false,
        /**
         * 一行小字，说清这个开关的取舍。开关比数字更需要解释「关掉会怎样」，
         * 所以带说明的格子单独占一整行，不跟下拉框挤在一起。
         */
        @StringRes val hintRes: Int = 0
    ) {
        val key: String get() = "$nodeId:$input"
        /** A two-state cell renders as a switch rather than as text the user has to type. */
        val isSwitch: Boolean get() = value is Boolean
        /** The value the workflow's author shipped; the reset button returns to it. */
        val resetValue: String get() = value.toString()
    }

    /** One cell a class exposes, and whether it belongs on the acceleration board. */
    private data class ExtraField(
        val input: String,
        val label: String,
        @StringRes val labelRes: Int,
        val combo: Boolean = false,
        val accel: Boolean = false
    )

    /**
     * 释放显存与清理缓存。`VRAM_Debug` 读同一颗布尔进 `empty_cache`、`gc_collect`、
     * `unload_all_models` 三格，所以界面上只有一个开关，而不是三个各拨各的。
     * [boolId] 非空表示三格都挂在同一颗专用布尔上，改那颗即可；为空表示只能直接写三格。
     */
    data class VramControl(val nodeId: String, val boolId: String?, val enabled: Boolean)

    data class Spec(
        val coreId: String,
        val coreClass: String,
        val modes: List<Mode>,
        val prompt: TextTarget?,
        val resolution: ResolutionTarget?,
        val duration: DurationTarget?,
        val steps: StepsTarget?,
        val unet: ModelRef?,
        val clip: ModelRef?,
        val videoVae: ModelRef?,
        val audioVae: ModelRef?,
        val loras: List<LoraSlot>,
        val refIndices: List<Int>,
        val maxRefSlots: Int,
        val audioSlots: List<AudioRef>,
        /** `ref_videos.ref_video_N` sockets the file actually wires, in slot order. */
        val videoSlots: List<VideoRef> = emptyList(),
        val fps: Int,
        val outputNodeId: String?,
        val format: String,
        val extras: List<Extra>,
        /**
         * Model cells the workflow exposes beyond the four everyday ones (UNET, CLIP, video VAE,
         * audio VAE): the latent upscaler is the usual case, and every template names it
         * differently — `LatentUpscaleModelLoader` on the older pair, `MinimaxH3LatentUpscalerNode2D`
         * on the ErosMax pair. Read from the class, never from a node id.
         */
        val otherModels: List<ModelRef> = emptyList(),
        /** 释放显存与清理缓存的开关；模板没接 `VRAM_Debug` 时为空，界面也不显示这一行。 */
        val vram: VramControl? = null,
        val warnings: List<H3Message>
    ) {
        val supportsFrames: Boolean get() = Mode.T2V in modes
        val supportsReferences: Boolean get() = Mode.R2V in modes
        /** True only when the file itself wires a standalone `ref_audios` socket. */
        val supportsAudio: Boolean get() = audioSlots.isNotEmpty()
        /** True only when the file itself wires a standalone `ref_videos` socket. */
        val supportsVideo: Boolean get() = videoSlots.isNotEmpty()
        val frameCount: Int? get() = duration?.let { ComfyExpr.frames(it.expression, it.seconds) }
    }

    data class Request(
        val mode: Mode,
        val prompt: String? = null,
        /** `16:9` style label; matched against the server's own COMBO strings. */
        val ratio: String? = null,
        val megapixels: Double? = null,
        val customWidth: Int? = null,
        val customHeight: Int? = null,
        val seconds: Double? = null,
        val steps: Int? = null,
        /** Ordered reference images, index 0 is `ref_image_0`. */
        val references: List<String?> = emptyList(),
        /**
         * 参考图允许一张都不给。这类模板的参考节点本来就能断开，断光了就是纯文字生成——
         * 连拍里「这一段不带图」靠它放行；主屏的参考生视频仍要求至少一张。
         */
        val allowNoReferences: Boolean = false,
        /** Uploaded standalone reference audio, in slot order; each one not given is pruned. */
        val refAudios: List<String?> = emptyList(),
        /** Uploaded reference videos, in slot order; each one not given is pruned. */
        val refVideos: List<String?> = emptyList(),
        val firstFrame: String? = null,
        val lastFrame: String? = null,
        val clearFirstFrame: Boolean = false,
        val clearLastFrame: Boolean = false,
        val loras: List<LoraEdit> = emptyList(),
        /** `nodeId:input` -> literal, for parameters shown under advanced settings. */
        val extras: Map<String, Any> = emptyMap(),
        /** Reference ceiling read live from the server; null falls back to the workflow's own slots. */
        val maxReferences: Int? = null,
        /** `ResolutionSelector.multiple`; null keeps the workflow's value. */
        val multiple: Int? = null,
        /** Extra LoRA chain appended after the workflow's own loaders (0–5 entries). */
        val extraLoras: List<LoraAdd> = emptyList()
    )

    /** One entry of the extra LoRA chain; same shape as ComfyChair's own `LoraSelection`. */
    data class LoraAdd(val name: String, val strength: Double) {
        companion object {
            const val MAX_ENTRIES = 5
            const val MIN_STRENGTH = 0.0
            const val MAX_STRENGTH = 2.0
        }
    }

    data class LoraEdit(val id: String, val file: String? = null, val strength: Double? = null,
                        val enabled: Boolean? = null)

    data class Result(val json: String, val notes: List<H3Message>, val errors: List<H3Message>) {
        val ok: Boolean get() = errors.isEmpty()
    }

    private val CORES = setOf("MiniMaxH3ImageToVideo", "MiniMaxH3ReferenceToVideo")
    private val REF_PREFIX = "ref_images.ref_image_"
    /** The core that owns the reference sockets; a file may keep them while running first/last-frame. */
    private const val REF_CORE = "MiniMaxH3ReferenceToVideo"
    private const val REF_RE = "^ref_images\\.ref_image_(\\d{1,2})$"
    private const val AUDIO_RE = "^ref_audios\\.ref_audio_(\\d{1,2})$"
    private const val VIDEO_PREFIX = "ref_videos.ref_video_"
    private const val VIDEO_RE = "^ref_videos\\.ref_video_(\\d{1,2})$"

    /** Loader classes that carry a filename cell, and the name of that cell. */
    private val AUDIO_FILE_INPUTS = mapOf(
        "VHS_LoadAudioUpload" to "audio",
        "LoadAudio" to "audio",
        "VHS_LoadVideo" to "video"
    )

    /** Video loader classes that carry a filename cell, and the name of that cell. */
    private val VIDEO_FILE_INPUTS = mapOf(
        "LoadVideo" to "file",
        "VHS_LoadVideo" to "video",
        "VHS_LoadVideoPath" to "video"
    )

    /**
     * Loaders that hold a model file beyond the four everyday cells, and the input that holds it.
     *
     * Listed by class so a renamed or re-authored template still reports the cell: the older H3
     * pair loads the latent upscaler through `LatentUpscaleModelLoader`, the ErosMax pair through
     * `MinimaxH3LatentUpscalerNode2D`, and both call the cell `model_name`. The input name alone
     * is not enough to recognise one — `UpscaleModelLoader` and several third-party nodes also
     * use `model_name` for unrelated lists.
     */
    private val OTHER_MODEL_INPUTS = mapOf(
        "LatentUpscaleModelLoader" to "model_name",
        "MinimaxH3LatentUpscalerNode2D" to "model_name",
        "UpscaleModelLoader" to "model_name"
    )

    /** 显存清理节点，以及它三格共用的那组输入名。 */
    private const val VRAM_CLASS = "VRAM_Debug"
    private val VRAM_CELLS = listOf("empty_cache", "gc_collect", "unload_all_models")

    // ---------------------------------------------------------------- discovery

    fun nodes(document: JSONObject): JSONObject = document.optJSONObject("nodes") ?: document

    /** API JSON, or LiteGraph flattened through the existing converter. */
    private fun apiNodes(source: String): Pair<JSONObject, String>? {
        var doc = runCatching { JSONObject(source) }.getOrNull() ?: return null
        while (doc.optJSONObject("nodes") != null && doc.length() == 1) {
            val inner = doc.getJSONObject("nodes")
            if (inner.has("nodes") || inner.has("links") || inner.has("last_node_id")) {
                doc = inner
            } else {
                break
            }
        }
        if (doc.optJSONArray("nodes") != null || doc.has("links") || doc.has("last_node_id")) {
            val api = runCatching { H3LiteGraphAdapter.convert(doc) }.getOrNull() ?: return null
            return nodes(api) to "litegraph"
        }
        if (doc.optJSONObject("nodes") != null) return nodes(doc) to "api"
        // A bare API map also has no `nodes` array; accept it only when it holds an H3 core.
        return doc to "api"
    }

    fun resolve(source: String): Spec? {
        val rawDoc = runCatching { JSONObject(source) }.getOrNull()
        var rawCursor = rawDoc
        while (rawCursor != null && !rawCursor.has("modes") && rawCursor.optJSONObject("nodes") != null) {
            rawCursor = rawCursor.optJSONObject("nodes")
        }
        val declaredModes = rawCursor?.optJSONArray("modes")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                runCatching { Mode.valueOf(arr.getString(i)) }.getOrNull()
            }
        }?.takeIf { it.isNotEmpty() }
        val (n, format) = apiNodes(source) ?: return null
        val coreId = n.keys().asSequence().firstOrNull { n.optJSONObject(it)?.optString("class_type") in CORES }
            ?: return null
        val core = n.getJSONObject(coreId)
        val coreClass = core.optString("class_type")
        val ci = core.optJSONObject("inputs") ?: JSONObject()
        val warnings = mutableListOf<H3Message>()

        fun link(id: String, input: String): String? =
            (n.optJSONObject(id)?.optJSONObject("inputs")?.opt(input) as? JSONArray)
                ?.optString(0)?.takeIf { it.isNotEmpty() && n.has(it) }

        /** All distinct nodes of [target] classes reachable upstream from [id].[input]. */
        fun upTargets(id: String, input: String, targets: Set<String>): List<String> {
            val out = LinkedHashSet<String>()
            val seen = HashSet<String>()
            fun walk(nodeId: String, field: String) {
                val src = link(nodeId, field) ?: return
                if (!seen.add("$src|$field") && !seen.add(src)) return
                val node = n.optJSONObject(src) ?: return
                if (node.optString("class_type") in targets) { out.add(src); return }
                node.optJSONObject("inputs")?.keys()?.forEach { k -> walk(src, k) }
            }
            walk(id, input)
            return out.toList()
        }

        /** The first node reached from [id].[input], or null. */
        fun direct(id: String, input: String): String? = link(id, input)

        /** The literal string carried by a text-ish node, following one link deep. */
        fun textLiteral(id: String, input: String): TextTarget? {
            val node = n.optJSONObject(id) ?: return null
            val ins = node.optJSONObject("inputs") ?: return null
            val raw = ins.opt(input)
            if (raw is String) return TextTarget(id, input, raw)
            val nested = link(id, input) ?: return null
            val child = n.optJSONObject(nested) ?: return null
            val childInputs = child.optJSONObject("inputs") ?: return null
            for (key in listOf("text", "value", "string", "prompt")) {
                val v = childInputs.opt(key)
                if (v is String) return TextTarget(nested, key, v)
            }
            return null
        }

        // ---- prompt
        val promptTarget = run {
            val src = link(coreId, "prompt")
            if (src == null) {
                val v = ci.opt("prompt")
                if (v is String) TextTarget(coreId, "prompt", v) else null
            } else {
                val cands = mutableListOf<TextTarget>()
                fun walk(id: String, depth: Int) {
                    if (depth > 4) return
                    val node = n.optJSONObject(id) ?: return
                    val ins = node.optJSONObject("inputs") ?: return
                    var found = false
                    for (key in listOf("text", "value", "string", "prompt")) {
                        val v = ins.opt(key)
                        if (v is String) { cands.add(TextTarget(id, key, v)); found = true }
                    }
                    if (!found) ins.keys().forEach { k -> link(id, k)?.let { walk(it, depth + 1) } }
                }
                walk(src, 0)
                cands.distinctBy { it.nodeId to it.input }.singleOrNull() ?: run {
                    warnings.add(H3Message(R.string.plan_prompt_ambiguous, cands.size))
                    null
                }
            }
        }

        // ---- resolution
        val ratioNode = upTargets(coreId, "width", setOf("ResolutionSelector")).singleOrNull()
        val resolution = ratioNode?.let { id ->
            val ins = n.getJSONObject(id).getJSONObject("inputs")
            val mp = (ins.opt("megapixels") as? Number)?.toDouble()
            val ar = ins.opt("aspect_ratio") as? String
            if (mp == null || ar == null) {
                warnings.add(H3Message(R.string.plan_resolution_incomplete, id))
                null
            } else ResolutionTarget(id, ar, mp, (ins.opt("multiple") as? Number)?.toInt() ?: 32)
        }
        if (resolution == null) warnings.add(H3Message(R.string.plan_size_fixed))

        // ---- duration (seconds -> frames)
        val duration = run {
            val lengthSrc = link(coreId, "length")
            if (lengthSrc == null) {
                val v = ci.opt("length")
                if (v is Number) DurationTarget(coreId, "length", v.toDouble() / 24.0, null) else null
            } else {
                // Walk up to the numeric leaf, remembering the math node closest to `length`.
                var exprNode: String? = null
                var cursor = lengthSrc
                var depth = 0
                while (depth < 8) {
                    val node = n.optJSONObject(cursor) ?: break
                    val cls = node.optString("class_type")
                    if (cls == "ComfyMathExpression") {
                        if (exprNode == null) exprNode = node.optJSONObject("inputs")?.optString("expression")
                        val feed = (node.optJSONObject("inputs")?.opt("values.a") as? JSONArray)?.optString(0)
                        if (feed.isNullOrEmpty()) break
                        cursor = feed
                    } else break
                    depth++
                }
                val leaf = n.optJSONObject(cursor)
                val value = (leaf?.optJSONObject("inputs")?.opt("value") as? Number)?.toDouble()
                if (leaf == null || value == null || leaf.optString("class_type") !in
                    setOf("PrimitiveFloat", "PrimitiveInt", "PrimitiveNumber")) {
                    warnings.add(H3Message(R.string.plan_duration_not_numeric))
                    null
                } else if (exprNode != null) {
                    DurationTarget(cursor, "value", value, exprNode)
                } else {
                    // No math node: the literal is a frame count, not seconds.
                    DurationTarget(cursor, "value", value / 24.0, null)
                }
            }
        }

        // ---- steps: the BasicScheduler feeding the sampler that consumes this core
        val steps = run {
            // 在包含两阶段调度器（#24 一采 + #102 二采）的 Turbo 工作流中，主界面基础步数精准绑定 #24（一采）
            if (n.has("24") && n.optJSONObject("24")?.optString("class_type") == "BasicScheduler") {
                val v = (n.getJSONObject("24").optJSONObject("inputs")?.opt("steps") as? Number)?.toInt()
                if (v != null) return@run StepsTarget("24", "steps", v)
            }
            val samplers = n.keys().asSequence().filter { n.optJSONObject(it)?.optString("class_type") == "SamplerCustomAdvanced" }.toList()
                .filter { s ->
                    val guider = link(s, "guider") ?: return@filter false
                    upTargets(guider, "conditioning", CORES).contains(coreId) || link(guider, "conditioning") == coreId
                }
            val scheds = samplers.mapNotNull { s ->
                upTargets(s, "sigmas", setOf("BasicScheduler")).singleOrNull()
            }.distinct()
            val primarySchedId = scheds.singleOrNull() ?: scheds.firstOrNull { sid ->
                val title = n.optJSONObject(sid)?.optString("_meta_title")
                    ?.takeIf { it.isNotBlank() }
                    ?: n.optJSONObject(sid)?.optString("title").orEmpty()
                title.contains("First Pass", ignoreCase = true) || title.contains("一采")
            } ?: scheds.firstOrNull()
            val node = primarySchedId?.let { n.optJSONObject(it) }
            val v = (node?.optJSONObject("inputs")?.opt("steps") as? Number)?.toInt()
            if (primarySchedId != null && v != null) StepsTarget(primarySchedId, "steps", v) else {
                // Legacy templates expose steps through a switch; read the branch that is live.
                val route = H3StepsRouting.routes(source).firstOrNull { it.switchValue != null && it.activeNodeId != null }
                if (route?.activeNodeId != null && route.activeSteps != null)
                    StepsTarget(route.activeNodeId, "value", route.activeSteps.toInt())
                else {
                    warnings.add(H3Message(R.string.plan_steps_missing))
                    null
                }
            }
        }

        // ---- base model and LoRA chain
        val guiderModel = n.keys().asSequence().firstOrNull { n.optJSONObject(it)?.optString("class_type") == "SamplerCustomAdvanced" }
            ?.let { s -> link(s, "guider") }
            ?.let { g -> link(g, "model") }
        val chainTargets = setOf("UNETLoader", "LoraLoaderModelOnly", "LoraLoader", "Power Lora Loader (rgthree)")
        val chain = if (guiderModel != null) {
            val out = LinkedHashSet<String>()
            val seen = HashSet<String>()
            fun walk(id: String) {
                if (!seen.add(id)) return
                val node = n.optJSONObject(id) ?: return
                val cls = node.optString("class_type")
                if (cls in chainTargets) out.add(id)
                node.optJSONObject("inputs")?.keys()?.forEach { k -> link(id, k)?.let { walk(it) } }
            }
            walk(guiderModel)
            out.toList()
        } else emptyList()
        fun modelRef(id: String?, input: String): ModelRef? {
            val node = id?.let { n.optJSONObject(it) }
            val value = node?.optJSONObject("inputs")?.opt(input) as? String
            return if (id != null && value != null) ModelRef(id, input, value, node.optString("class_type")) else null
        }

        val unet = modelRef(
            chain.firstOrNull { n.getJSONObject(it).optString("class_type") == "UNETLoader" }, "unet_name")
        val clip = modelRef(upTargets(coreId, "clip", setOf("CLIPLoader")).singleOrNull(), "clip_name")
        val videoVae = modelRef(upTargets(coreId, "vae", setOf("VAELoader")).singleOrNull(), "vae_name")
        // The audio VAE is either an input of the core or the VAE of the audio decoder.
        val audioVaeId = upTargets(coreId, "audio_vae", setOf("VAELoader")).singleOrNull()
            ?: n.keys().asSequence()
                .filter { n.optJSONObject(it)?.optString("class_type") == "VAEDecodeAudio" }
                .mapNotNull { upTargets(it, "vae", setOf("VAELoader")).singleOrNull() }
                .firstOrNull()
        val audioVae = modelRef(audioVaeId, "vae_name")
        // Extra model cells the workflow exposes. Recognised by class, so a template that swaps
        // the upscaler for a newer node still lists it without a code change.
        val ownedModelNodes = setOfNotNull(unet?.nodeId, clip?.nodeId, videoVae?.nodeId, audioVae?.nodeId)
        val otherModels = mutableListOf<ModelRef>()
        for (id in n.keys()) {
            val node = n.optJSONObject(id) ?: continue
            val cell = OTHER_MODEL_INPUTS[node.optString("class_type")] ?: continue
            if (id in ownedModelNodes) continue
            val value = node.optJSONObject("inputs")?.opt(cell) as? String ?: continue
            if (value.isBlank()) continue
            otherModels.add(ModelRef(id, cell, value, node.optString("class_type")))
        }
        val loras = mutableListOf<LoraSlot>()
        chain.forEach { id ->
            val node = n.getJSONObject(id)
            val ins = node.optJSONObject("inputs") ?: return@forEach
            when (node.optString("class_type")) {
                "LoraLoaderModelOnly", "LoraLoader" -> {
                    val file = ins.opt("lora_name") as? String ?: return@forEach
                    loras.add(LoraSlot(id, null, file,
                        (ins.opt("strength_model") as? Number)?.toDouble() ?: 1.0, true,
                        (ins.opt("strength_clip") as? Number)?.toDouble()))
                }
                "Power Lora Loader (rgthree)" -> {
                    // 模板可以带一条还没选文件的空条目：照样给一个槽，界面才有地方让用户挑。
                    ins.keys().asSequence().filter { Regex("^lora_\\d+$").matches(it) }.sortedBy { it.drop(5).toIntOrNull() ?: 0 }
                        .forEach { key ->
                            val entry = ins.optJSONObject(key) ?: return@forEach
                            loras.add(LoraSlot(id, key, entry.optString("lora"),
                                (entry.opt("strength") as? Number)?.toDouble() ?: 1.0,
                                entry.optBoolean("on", true)))
                        }
                }
            }
        }
         if (unet == null) warnings.add(H3Message(R.string.plan_unet_missing))

        // ---- images
        val hasAddGuide = n.keys().asSequence().any { n.optJSONObject(it)?.optString("class_type") == "MiniMaxH3AddGuide" }
        val refIndices = ci.keys().asSequence().mapNotNull { key ->
            Regex(REF_RE).find(key)?.groupValues?.get(1)?.toIntOrNull()
        }.sorted().toList()
        // The standalone audio sockets are whatever the file already wires, in slot order; nothing
        // is added here, because a socket with no loader would need a node the template lacks.
        val audioSlots = ci.keys().asSequence()
            .mapNotNull { key ->
                Regex(AUDIO_RE).find(key)?.groupValues?.get(1)?.toIntOrNull()?.let { it to key }
            }
            .sortedBy { it.first }
            .mapNotNull { (_, key) ->
                val link = ci.optJSONArray(key) ?: return@mapNotNull null
                val nodeId = link.optString(0).takeIf { it.isNotEmpty() && n.has(it) } ?: return@mapNotNull null
                val cls = n.optJSONObject(nodeId)?.optString("class_type").orEmpty()
                val fileInput = AUDIO_FILE_INPUTS[cls] ?: return@mapNotNull null
                AudioRef(key, nodeId, cls, fileInput, link.optInt(1, 0))
            }
             .toList()
        // Reference videos: same rule — only what the file already wires, nothing invented. A slot
        // whose loader isn't a known video loader is left out, so the page never offers a cell that
        // would post a name into a node the server can't read it from.
        val videoSlots = ci.keys().asSequence()
            .mapNotNull { key ->
                Regex(VIDEO_RE).find(key)?.groupValues?.get(1)?.toIntOrNull()?.let { it to key }
            }
            .sortedBy { it.first }
            .mapNotNull { (_, key) ->
                val link = ci.optJSONArray(key) ?: return@mapNotNull null
                val nodeId = link.optString(0).takeIf { it.isNotEmpty() && n.has(it) } ?: return@mapNotNull null
                val cls = n.optJSONObject(nodeId)?.optString("class_type").orEmpty()
                val fileInput = VIDEO_FILE_INPUTS[cls] ?: return@mapNotNull null
                VideoRef(key, nodeId, cls, fileInput, link.optInt(1, 0))
            }
            .toList()
        val modes = declaredModes ?: when {
            coreClass == "MiniMaxH3ReferenceToVideo" && hasAddGuide -> {
                if (refIndices.isNotEmpty()) listOf(Mode.R2V, Mode.T2V, Mode.I2V, Mode.FL2V)
                else listOf(Mode.T2V, Mode.I2V, Mode.FL2V)
            }
            coreClass == "MiniMaxH3ReferenceToVideo" -> listOf(Mode.R2V)
            else -> listOf(Mode.T2V, Mode.I2V, Mode.FL2V)
        }
        val fpsNode = n.keys().asSequence().firstOrNull { n.optJSONObject(it)?.optString("class_type") == "VHS_VideoCombine" }
        val fps = (fpsNode?.let { n.getJSONObject(it).optJSONObject("inputs")?.opt("frame_rate") as? Number }?.toInt())
            ?: 24
        val outputNodeId = n.keys().asSequence().firstOrNull {
            n.optJSONObject(it)?.optString("class_type") in setOf("VHS_VideoCombine", "SaveVideo", "SaveAnimatedWEBP", "SaveAnimatedPNG")
        }
        if (outputNodeId == null) warnings.add(H3Message(R.string.plan_output_missing))
        // The reference sockets are only unusable when the core cannot take them at all. A
        // first/last-frame template keeps them in its file and drives the same core, so warning
        // there was a false alarm on every Turbo template.
        if (refIndices.isNotEmpty() && coreClass != REF_CORE) warnings.add(H3Message(R.string.plan_refcore_mismatch))

        // ---- parameters that are real but not on the everyday page
        val taken = buildSet {
            steps?.let { add("${it.nodeId}:${it.input}") }
            resolution?.let { add("${it.nodeId}:aspect_ratio"); add("${it.nodeId}:megapixels") }
            duration?.let { add("${it.nodeId}:${it.input}") }
            listOfNotNull(unet, clip, videoVae, audioVae).forEach { add(it.key) }
            loras.forEach { add(it.id) }
            add("$coreId:prompt")
        }
        val extras = mutableListOf<Extra>()
        // Each entry carries both a plain label and a string resource: the plain one is only a
        // fallback for logs, the interface reads the resource so an English screen never shows the
        // Chinese node names this map used to hand straight to the UI.
        //
        // `accel` marks the cells that belong on the acceleration board. The two加速路线 share
        // the board but not the cells: ErosMax drives BlockSparseAttention + ModelAttentionBackend
        // + MiniMaxH3SigmaShift, the older Turbo pair drives ApplyMiniMaxH3FirstBlockCache +
        // LowVRAMAttention + ChunkFeedForward. A template only ever has one of the two, so the
        // board shows 10 cells on ErosMax and 10 on Turbo without either list being padded.
        val extraMap = mapOf(
            "BasicScheduler" to listOf(
                ExtraField("scheduler", "采样调度 Scheduler", R.string.h3_field_scheduler, combo = true),
                ExtraField("steps", "采样步数 Steps", R.string.h3_field_steps),
                ExtraField("denoise", "降噪强度 Denoise", R.string.h3_field_denoise)
            ),
            "KSamplerSelect" to listOf(
                ExtraField("sampler_name", "采样器 Sampler", R.string.h3_field_sampler, combo = true)
            ),
            "SamplerCustomAdvanced" to listOf(),
            "ResolutionSelector" to listOf(
                ExtraField("multiple", "分辨率对齐倍数", R.string.h3_field_res_multiple)
            ),
            "VHS_VideoCombine" to listOf(
                ExtraField("frame_rate", "输出帧率", R.string.h3_field_frame_rate),
                ExtraField("crf", "视频质量 CRF", R.string.h3_field_crf),
                ExtraField("format", "视频格式", R.string.h3_field_format, combo = true)
            ),
            "ModelPreviewOverrideKJ" to listOf(
                ExtraField("preview_fps", "预览帧率", R.string.h3_field_preview_fps),
                ExtraField("preview_frames", "预览帧数", R.string.h3_field_preview_frames)
            ),
            "PrimitiveBoolean" to listOf(ExtraField("value", "开关状态", R.string.h3_field_switch)),
            "PrimitiveFloat" to listOf(ExtraField("value", "浮点数值", R.string.h3_field_float)),
            "INTConstant" to listOf(
                ExtraField("value", "整型常量", R.string.h3_field_int, accel = true)
            ),
            "RTXVideoSuperResolution" to listOf(
                ExtraField("resize_type.scale", "RTX超分倍率", R.string.h3_field_rtx_scale, accel = true),
                ExtraField("quality", "RTX 超分质量", R.string.h3_field_rtx_quality, combo = true, accel = true),
                ExtraField("image_encoding", "图像编码", R.string.h3_field_rtx_encoding, combo = true, accel = true)
            ),
            // ---- 加速：ErosMax 路线
            "BlockSparseAttention" to listOf(
                ExtraField("selection", "稀疏注意力模式", R.string.h3_field_sparse_mode, combo = true, accel = true),
                // 三种方法吃的是两个不同参数：sol-attn 用阈值，sla 与 vsa 用保留比例。两格都在，
                // 界面按当前方法只显示对的那一格；模板里没有的那格按服务器默认值填出来，
                // 用户一改就照他填的写，切换方法不会把改过的值改回去。
                ExtraField("selection.tau", "稀疏阈值 τ", R.string.h3_field_sparse_tau, accel = true),
                ExtraField("selection.keep_percent", "稀疏保留比例", R.string.h3_field_sparse_keep, accel = true),
                ExtraField("start_percent", "稀疏起点", R.string.h3_field_sparse_start, accel = true),
                ExtraField("end_percent", "稀疏终点", R.string.h3_field_sparse_end, accel = true)
            ),
            "ModelAttentionBackend" to listOf(
                ExtraField("attention", "注意力后端", R.string.h3_field_attn_backend, combo = true, accel = true)
            ),
            "MiniMaxH3SigmaShift" to listOf(
                ExtraField("shift_video", "Sigma 位移（视频）", R.string.h3_field_shift_video, accel = true),
                ExtraField("shift_audio", "Sigma 位移（音频）", R.string.h3_field_shift_audio, accel = true)
            ),
            // ---- 加速：旧 Turbo 路线
            "ApplyMiniMaxH3FirstBlockCache" to listOf(
                ExtraField("mode", "块缓存档位", R.string.h3_field_blockcache_mode, combo = true, accel = true),
                ExtraField("threshold", "块缓存阈值", R.string.h3_field_blockcache_threshold, accel = true),
                ExtraField("start_percent", "块缓存起点", R.string.h3_field_blockcache_start, accel = true),
                ExtraField("end_percent", "块缓存终点", R.string.h3_field_blockcache_end, accel = true),
                ExtraField("max_consecutive_hits", "块缓存最大连中", R.string.h3_field_blockcache_hits, accel = true)
            ),
            "MiniMaxLowVRAMAttention" to listOf(
                ExtraField("head_chunks", "低显存注意力分块", R.string.h3_field_lowvram_chunks, accel = true)
            ),
            "MiniMaxChunkFeedForward" to listOf(
                ExtraField("chunks", "前馈分块数", R.string.h3_field_ff_chunks, accel = true),
                ExtraField("seq_threshold", "前馈序列阈值", R.string.h3_field_ff_threshold, accel = true)
            ),
            // ---- 编码质量：加速板上放不下，进普通高级设置
            "LokkenVideoPostProcessing" to listOf(
                ExtraField("crf", "视频质量 CRF", R.string.h3_field_crf),
                ExtraField("custom_batch_size", "编码批大小", R.string.h3_field_lokken_batch)
            )
        )
        nodeLoop@ for (id in n.keys()) {
            val node = n.optJSONObject(id) ?: continue@nodeLoop
            val cls = node.optString("class_type")
            val fields = extraMap[cls] ?: continue@nodeLoop
            val ins = node.optJSONObject("inputs") ?: continue@nodeLoop
            val nodeTitle = node.optString("_meta_title").takeIf { it.isNotBlank() }
                ?: node.optJSONObject("_meta")?.optString("title").orEmpty().takeIf { it.isNotBlank() }
                ?: node.optString("title").orEmpty()
            // Same-class nodes are told apart by what their author titled them. The shipped
            // templates' own ids stay as a fallback for files flattened before titles were kept.
            fun titled(vararg needles: String): Boolean =
                needles.any { nodeTitle.contains(it, ignoreCase = true) }
            val isFirstPass = titled("First Pass", "一采") || (nodeTitle.isBlank() && id == "24")
            val isSecondPass = titled("Second Pass", "二采") || (nodeTitle.isBlank() && id == "102")
            val isGrain = titled("grain", "颗粒") || (nodeTitle.isBlank() && id == "174")
            val isSecondMp = cls == "PrimitiveFloat" &&
                (titled("Megapixels", "像素") || (nodeTitle.isBlank() && id == "23"))
            val isSecondSkip = cls == "PrimitiveBoolean" &&
                (titled("skip second", "跳过二采") || (nodeTitle.isBlank() && id == "94"))

            for (field in fields) {
                val input = field.input
                val defaultLabel = field.label
                val defaultRes = field.labelRes
                val combo = field.combo
                val key = "$id:$input"
                if (key in taken) continue
                val raw = ins.opt(input)
                // The templates wire the preview node's frame count and rate from other nodes, but
                // this page overwrites both at submission time, so a linked cell is shown with the
                // number that will actually be written instead of being dropped.
                val value = if (cls == H3SamplingPreview.NODE_TYPE && input == "preview_frames")
                    H3SamplingPreview.ANIMATED_FRAMES
                else if (cls == H3SamplingPreview.NODE_TYPE && input == "preview_fps")
                    H3SamplingPreview.PREVIEW_FPS
                // 模板只带了当前方法用的那个参数，另一个参数在模板里不存在：不填出来这一格就整格
                // 消失，切到那个方法时就没有地方可改。默认值取服务器声明的那个。
                else if (cls == "BlockSparseAttention" && input == "selection.tau")
                    raw ?: H3SparseParams.TAU_DEFAULT
                else if (cls == "BlockSparseAttention" && input == "selection.keep_percent")
                    raw ?: H3SparseParams.KEEP_DEFAULT
                else raw
                if (value != null && value !== JSONObject.NULL && value !is JSONArray && value !is JSONObject) {
                    var labelRes = defaultRes
                    val label = when {
                        cls == "BasicScheduler" && isFirstPass -> when (input) {
                            "scheduler" -> { labelRes = R.string.h3_field_first_scheduler; "一采采样调度 Scheduler" }
                            "denoise" -> { labelRes = R.string.h3_field_first_denoise; "一采降噪强度 Denoise" }
                            "steps" -> { labelRes = R.string.h3_field_first_steps; "一采采样步数 Steps" }
                            else -> defaultLabel
                        }
                        cls == "BasicScheduler" && isSecondPass -> when (input) {
                            "scheduler" -> { labelRes = R.string.h3_field_second_scheduler; "二采采样调度 Scheduler" }
                            "denoise" -> { labelRes = R.string.h3_field_second_denoise; "二采降噪强度 Denoise" }
                            "steps" -> { labelRes = R.string.h3_field_second_steps; "二采采样步数 Steps" }
                            else -> defaultLabel
                        }
                        isGrain -> { labelRes = R.string.h3_field_grain; "胶片颗粒强度 (0=关闭)" }
                        isSecondMp -> { labelRes = R.string.h3_field_second_mp; "二采目标像素" }
                        isSecondSkip -> { labelRes = R.string.h3_field_second_skip; "二采跳过开关" }
                        cls == "INTConstant" -> { labelRes = R.string.h3_field_frame_gen; "插帧倍数" }
                        cls == "RTXVideoSuperResolution" && input == "resize_type.scale" ->
                            { labelRes = R.string.h3_field_rtx_video_scale; "RTX 视频超分倍率" }
                        else -> defaultLabel
                    }
                    val hidden = when {
                        // 加速板自己的一组，全部显示，只是不在普通高级设置里重复出现
                        field.accel -> false
                        // 胶片颗粒强度开放给用户手动在高级设置调整
                        isGrain -> false
                        // 步数由基础参数和二采卡片接管，不在高级设置列表重复出现
                        cls == "BasicScheduler" && input == "steps" -> true
                        // 专属于二采卡片的内部控制节点，不在高级设置列表展示
                        cls in setOf("PrimitiveBoolean", "INTConstant", "RTXVideoSuperResolution") -> true
                        isSecondMp || (cls == "PrimitiveFloat" && isSecondPass) -> true
                        else -> false
                    }
                    extras.add(Extra(id, input, label, value, combo, hidden, labelRes, cls, field.accel))
                }
            }
        }

        // Seeds are found by input name across the whole graph, the way the main client does it.
        // Keying on the node class only ever matched two of the four templates: the Turbo pair keeps
        // its seed on rgthree's `Seed (rgthree)`, so those two had no seed row at all, and an
        // imported workflow almost never matched. A cell that is fed by a link is skipped, because
        // the real number lives on whichever node feeds it.
        for (id in n.keys()) {
            val node = n.optJSONObject(id) ?: continue
            val ins = node.optJSONObject("inputs") ?: continue
            for (input in H3Seed.INPUTS) {
                if (ins.has(input).not()) continue
                val value = ins.opt(input)
                if (value == null || value === JSONObject.NULL || value is JSONArray || value is JSONObject) continue
                val key = "$id:$input"
                if (key in taken) continue
                if (extras.any { it.key == key }) continue
                extras.add(
                    Extra(
                        nodeId = id,
                        input = input,
                        label = "随机种子 Seed",
                        value = value,
                        combo = false,
                        hidden = false,
                        labelRes = R.string.h3_field_seed,
                        nodeClass = node.optString("class_type")
                    )
                )
            }
        }

        // ---- 释放显存与清理缓存
        // 四套二采模板把 empty_cache / gc_collect / unload_all_models 三格都挂在同一颗
        // PrimitiveBoolean 上，界面只给一个开关；那颗布尔只被这一处引用，改它不会波及别人。
        // 老模板（ttv_h3_mobile_frames）三格写的是字面量 true，没有布尔节点，同样一个开关，
        // 提交时把三格一起改。哪一种都只暴露一行，不会出现「关了一半」。
        val vramControl = run {
            val id = n.keys().asSequence()
                .firstOrNull { n.optJSONObject(it)?.optString("class_type") == VRAM_CLASS }
                ?: return@run null
            val ins = n.optJSONObject(id)?.optJSONObject("inputs") ?: return@run null
            var boolId: String? = null
            var enabled: Boolean? = null
            var allLinkedToOne = true
            for (cell in VRAM_CELLS) {
                val raw = ins.opt(cell)
                val src = (raw as? JSONArray)?.optString(0)
                val srcNode = src?.let { n.optJSONObject(it) }
                if (srcNode != null && srcNode.optString("class_type") == "PrimitiveBoolean") {
                    if (boolId == null) boolId = src else if (boolId != src) allLinkedToOne = false
                    if (enabled == null) enabled = srcNode.optJSONObject("inputs")?.opt("value") as? Boolean
                } else {
                    allLinkedToOne = false
                    if (raw is Boolean && enabled == null) enabled = raw
                }
            }
            // 那颗布尔还有别的消费者时，写字面量更安全：不替别人的节点改值。
            val exclusive = allLinkedToOne && boolId != null && n.keys().asSequence().none { other ->
                if (other == id) return@none false
                val oi = n.optJSONObject(other)?.optJSONObject("inputs") ?: return@none false
                oi.keys().asSequence().any { k -> (oi.opt(k) as? JSONArray)?.optString(0) == boolId }
            }
            val control = VramControl(id, boolId.takeIf { exclusive }, enabled ?: true)
            // 排在第一位：这一行管的是整次提交的资源动作，比单个加速模块更靠前。
            extras.add(
                0,
                Extra(
                    nodeId = id,
                    input = VRAM_CELLS.first(),
                    // 名字顺着模板作者的原标题（`Free VRAM after video processing`），
                    // 再补上它一并带走的 `unload_all_models`，不然只看名字会以为只是清缓存。
                    label = "视频处理后释放显存与缓存，并卸载模型",
                    value = control.enabled,
                    combo = false,
                    hidden = false,
                    labelRes = R.string.h3_field_vram,
                    nodeClass = VRAM_CLASS,
                    accel = true,
                    hintRes = R.string.h3_field_vram_hint
                )
            )
            control
        }

        return Spec(
            coreId = coreId, coreClass = coreClass, modes = modes,
            prompt = promptTarget, resolution = resolution, duration = duration, steps = steps,
            unet = unet, clip = clip, videoVae = videoVae, audioVae = audioVae,
            loras = loras, refIndices = refIndices,
            maxRefSlots = maxRefSlots(), audioSlots = audioSlots, videoSlots = videoSlots,
            fps = fps, outputNodeId = outputNodeId,
            format = format, extras = extras.distinctBy { it.key },
            otherModels = otherModels.distinctBy { it.key },
            vram = vramControl,
            warnings = warnings.distinct(),
        )
    }

    /**
     * Reference slots the server accepts for `ref_images`.
     * Read from the COMBO_AUTOGROW declaration (min/max) rather than assumed; 9 is the observed
     * ceiling of the installed MiniMax node, and a workflow may define fewer.
     */
    fun maxRefSlots(): Int = AutogrowLimits.max("MiniMaxH3ReferenceToVideo", "ref_images") ?: 0

    /** Where the next reference image goes, or a request for the server's declaration. */
    sealed class NextRef {
        data class Pick(val index: Int) : NextRef()
        data object AskServer : NextRef()
    }

    /**
     * The slots the workflow itself wires are always legal, so they are never gated on a server
     * probe — a cached node definition that never populated [AutogrowLimits] must not be able to
     * lock the page. Only going past those slots needs the declaration, and "not known yet" means
     * "ask", never "refuse".
     */
    fun nextRefSlot(usedTiles: Int, templateSlots: Int, knownCeiling: Int): NextRef = when {
        // 不再在这里补一个“至少 1 格”：工作流一格都没连的时候，补出来的那一格提交时会落空。
        usedTiles < templateSlots -> NextRef.Pick(usedTiles)
        knownCeiling > usedTiles -> NextRef.Pick(usedTiles)
        else -> NextRef.AskServer
    }

    /**
     * Slots a submission may use: the server's declared ceiling, or — before `/object_info` has
     * been read — the interfaces the workflow itself already defines. Never more than the server
     * allows, never fewer than the file needs.
     */
    private fun ceiling(spec: Spec): Int {
        // 节点声明 max 9，可工作流只连了 6 个 ref_image 槽（turbo 版就是从 1 到 6）。
        // 只认声明的 9 会让第七张图回落到槽 6，把第六张覆盖掉。
        val defined = spec.refIndices.size.coerceAtLeast(1)
        return if (spec.maxRefSlots > 0) minOf(spec.maxRefSlots, defined) else defined
    }

    /**
     * 界面能加到第几张，必须和提交时真正能带的张数是同一个数。
     * 以前界面按服务器声明的 9 格放行、提交按工作流实际的 2 格拒绝，于是“能选第三张，
     * 点生成才报超出上限”。两处都读这里。
     */
    fun refLimit(spec: Spec): Int = ceiling(spec)

    // ---------------------------------------------------------------- submission copy

    /**
     * Build the JSON that will be posted for exactly this mode. The input document is never
     * mutated: it is serialised back out, so the stored workflow keeps every branch and image.
     */
    fun build(source: String, spec: Spec, request: Request, aspectOptions: List<String> = emptyList()): Result {
        val (n, _) = apiNodes(source)
            ?: return Result(source, emptyList(), listOf(H3Message(R.string.plan_err_invalid_json)))
        // 作者的输出节点＝原始图里没人消费的节点。必须先记下来：编辑会删节点，删完之后同一条
        // 链的末端就变成了「新叶子」，再按叶子倒推就会把该清理的东西当成输出留下。
        val outputRoots = outputNodes(n)
        val core = n.optJSONObject(spec.coreId) ?: return Result(source, emptyList(), listOf(H3Message(R.string.plan_err_no_core)))
        val ci = core.getJSONObject("inputs")
        val notes = mutableListOf<H3Message>()
        val errors = mutableListOf<H3Message>()

        // ---- mode decides the optional frame inputs
        when (request.mode) {
            Mode.T2V -> {
                ci.remove("first_frame"); ci.remove("last_frame")
                notes.add(H3Message(R.string.plan_note_t2v))
            }
            Mode.I2V -> {
                ci.remove("last_frame")
                if (request.firstFrame == null && ci.opt("first_frame") !is JSONArray)
                    errors.add(H3Message(R.string.plan_err_i2v_first))
                notes.add(H3Message(R.string.plan_note_i2v))
            }
            Mode.FL2V -> {
                // Both keyframes are optional inputs of MiniMaxH3ImageToVideo, so "end on this
                // picture" is a real request: only the last frame is submitted. A frame the UI
                // cleared must also be cut from the copy, or the template's sample image rides
                // along and pins the opening shot.
                if (request.clearFirstFrame) ci.remove("first_frame")
                if (request.clearLastFrame) ci.remove("last_frame")
                val hasFirst = request.firstFrame != null || ci.opt("first_frame") is JSONArray
                val hasLast = request.lastFrame != null || ci.opt("last_frame") is JSONArray
                if (!hasFirst && !hasLast) errors.add(H3Message(R.string.plan_err_fl_frames))
                notes.add(
                    when {
                        hasFirst && hasLast -> H3Message(R.string.plan_note_fl_both)
                        hasLast -> H3Message(R.string.plan_note_fl_last)
                        else -> H3Message(R.string.plan_note_fl_first)
                    }
                )
            }
            Mode.R2V -> {
                if (!request.allowNoReferences && request.references.none { it != null }) {
                    errors.add(H3Message(R.string.plan_err_r2v_ref))
                }
                notes.add(H3Message(R.string.plan_note_r2v, request.references.count { it != null }))
            }
        }
        if (spec.modes.isNotEmpty() && request.mode !in spec.modes)
            errors.add(H3Message(R.string.plan_err_mode_unsupported, H3Res(request.mode.labelRes)))

        // ---- reference videos
        // Only the clips the user picked are submitted, in slot order. What is not given is cut from
        // this copy: the file's own sample name (if its author left one) would be rejected by the
        // server, and a dormant socket must not break a run it takes no part in.
        // Reference-video audio is still not exposed, so those sockets always go.
        val wantedVideos = request.refVideos.filterNotNull()
        val activeVideoSlots = mutableSetOf<Int>()
        if (wantedVideos.isNotEmpty()) {
            val slots = spec.videoSlots
            if (slots.isEmpty()) {
                errors.add(H3Message(R.string.plan_err_ref_video_missing))
            } else {
                wantedVideos.forEachIndexed { i, file ->
                    val slot = slots.getOrNull(i)
                    if (slot == null) errors.add(H3Message(R.string.plan_err_ref_video_slots, slots.size, i + 1))
                    else {
                        val loaderNode = n.optJSONObject(slot.nodeId)
                        val loader = loaderNode?.optJSONObject("inputs")
                        if (loader != null) {
                            loader.put(slot.fileInput, file)
                            activate(loaderNode)
                            Regex(VIDEO_RE).find(slot.coreInput)?.groupValues?.get(1)?.toIntOrNull()
                                ?.let { activeVideoSlots.add(it) }
                        } else {
                            // The socket points at a node this copy doesn't have: the clip can't go
                            errors.add(H3Message(R.string.plan_err_ref_video_missing))
                        }
                    }
                }
            }
        }
        ci.keys().asSequence().toList().forEach { key ->
            if (key.startsWith("ref_video_audios.")) { ci.remove(key); return@forEach }
            if (!key.startsWith(VIDEO_PREFIX)) return@forEach
            val index = Regex(VIDEO_RE).find(key)?.groupValues?.get(1)?.toIntOrNull()
            if (index == null || index !in activeVideoSlots) ci.remove(key)
        }

        // ---- images
        when (request.mode) {
            Mode.I2V, Mode.FL2V -> {
                // 首尾帧输入只有 MiniMaxH3ImageToVideo 收。参考生视频核心（ReferenceToVideo）
                // 的 execute 签名里没有 first_frame，硬挂上去服务端直接
                // TypeError: unexpected keyword argument 'first_frame'。
                // 这类 Turbo 工作流是靠 MiniMaxH3AddGuide 串联引导图的，图交给 wireTurboGuides 写。
                val coreType = core.optString("class_type")
                val hasGuides = n.keys().asSequence().any {
                    n.optJSONObject(it)?.optString("class_type") == "MiniMaxH3AddGuide"
                }
                if (coreType == "MiniMaxH3ImageToVideo") {
                    val first = request.firstFrame
                    if (first != null) attach(n, spec.coreId, "first_frame", first)
                    val last = request.lastFrame
                    if (last != null) attach(n, spec.coreId, "last_frame", last)
                } else if (hasGuides) {
                    notes.add(H3Message(R.string.plan_note_guides))
                } else {
                    errors.add(H3Message(R.string.plan_err_core_no_frames))
                }
            }
            Mode.R2V -> {
                val wanted = request.references.filterNotNull()
                val slots = spec.refIndices.ifEmpty { listOf(0, 1, 2) }
                val limit = request.maxReferences?.takeIf { it > 0 } ?: ceiling(spec)
                val activeSlots = mutableSetOf<Int>()
                wanted.forEachIndexed { i, file ->
                    // 槽位用完就停，不能再回落到 i：那会撞上已经用掉的槽，后一张图把前一张覆盖掉。
                    val slot = slots.getOrNull(i)
                    when {
                        i >= limit -> errors.add(H3Message(R.string.plan_err_ref_limit, limit))
                        slot == null -> errors.add(H3Message(R.string.plan_err_ref_slots, slots.size, i + 1))
                        else -> {
                            activeSlots.add(slot)
                            attach(n, spec.coreId, "$REF_PREFIX$slot", file)
                        }
                    }
                }
                // Interfaces beyond the uploaded count are dropped only from this copy, so a
                // shorter set never sends a stale third image.
                val allRefKeys = ci.keys().asSequence().filter { it.startsWith(REF_PREFIX) }.toList()
                allRefKeys.forEach { key ->
                    val slotNum = Regex(REF_RE).find(key)?.groupValues?.get(1)?.toIntOrNull()
                    if (slotNum == null || slotNum !in activeSlots) {
                        ci.remove(key)
                    }
                }
            }
            else -> Unit
        }

        // Turbo 引导节点连线与旁路自适应（支持纯文生T2V / 单首帧I2V / 首尾帧FL2V）
        wireTurboGuides(n, spec.coreId, request.firstFrame, request.lastFrame, notes)

        // ---- standalone reference audio: the file's own sockets, only what was picked.
        // Every socket that gets nothing is cut, so the author's sample never rides along and the
        // loader goes unreachable (and is pruned below) instead of posting a file that is gone.
        if (spec.audioSlots.isNotEmpty()) {
            val picked = request.refAudios.filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }
            spec.audioSlots.forEachIndexed { i, slot ->
                val file = picked.getOrNull(i)
                val ins = n.optJSONObject(slot.nodeId)?.optJSONObject("inputs")
                when {
                    file == null -> ci.remove(slot.coreInput)
                    ins == null -> errors.add(H3Message(R.string.plan_err_audio_node_missing, slot.nodeId))
                    else -> {
                        ins.put(slot.fileInput, file)
                        activate(n.optJSONObject(slot.nodeId))
                        ci.put(slot.coreInput, JSONArray().put(slot.nodeId).put(slot.output))
                        notes.add(H3Message(R.string.plan_note_audio, i + 1, file))
                    }
                }
            }
        }

        // ---- resolution
        val target = spec.resolution
        if (target != null) {
            val ins = n.optJSONObject(target.nodeId)?.optJSONObject("inputs")
            if (ins == null) errors.add(H3Message(R.string.plan_err_res_node_missing))
            else {
                if (request.customWidth != null || request.customHeight != null) {
                    val w = request.customWidth ?: return Result(source, notes,
                        errors + H3Message(R.string.plan_err_custom_wh))
                    val h = request.customHeight ?: return Result(source, notes,
                        errors + H3Message(R.string.plan_err_custom_wh))
                    // Custom width and height were snapped to a literal 32 and the alignment field
                    // was then skipped, so whatever the page showed was ignored. Both now follow
                    // the same cell the page edits, falling back to the node's own value.
                    val step = (request.multiple ?: (ins.opt("multiple") as? Number)?.toInt() ?: 32)
                        .coerceIn(8, 128)
                    if (ins.has("multiple")) {
                        ins.put("multiple", step)
                        notes.add(H3Message(R.string.plan_note_multiple, step))
                    }
                    val sw = H3Resolution.snap(w.toDouble(), step, 8, 16384)
                    val sh = H3Resolution.snap(h.toDouble(), step, 8, 16384)
                    ci.put("width", sw); ci.put("height", sh)
                    notes.add(H3Message(R.string.plan_note_custom_wh, sw, sh))
                    if (sw != w || sh != h) notes.add(H3Message(R.string.plan_note_aligned, step))
                } else {
                    request.ratio?.let { label ->
                        val option = matchRatio(label, aspectOptions.ifEmpty { defaultAspectOptions })
                        if (option == null) errors.add(H3Message(R.string.plan_err_ratio, label))
                        else { ins.put("aspect_ratio", option); notes.add(H3Message(R.string.plan_note_ratio, option)) }
                    }
                    request.megapixels?.let {
                        val clamped = it.coerceIn(0.1, 16.0)
                        ins.put("megapixels", clamped)
                        notes.add(H3Message(R.string.plan_note_megapixels, clamped))
                    }
                    if (ins.has("multiple")) request.multiple?.let {
                        val m = it.coerceIn(8, 128)
                        ins.put("multiple", m)
                        notes.add(H3Message(R.string.plan_note_multiple, m))
                    }
                }
            }
        } else if (request.customWidth != null && request.customHeight != null) {
            val step = (request.multiple ?: 32).coerceIn(8, 128)
            val sw = H3Resolution.snap(request.customWidth.toDouble(), step, 8, 16384)
            val sh = H3Resolution.snap(request.customHeight.toDouble(), step, 8, 16384)
            ci.put("width", sw); ci.put("height", sh)
            notes.add(H3Message(R.string.plan_note_wh, sw, sh))
        }

        // ---- duration (seconds into the workflow's own frames expression)
        val duration = spec.duration
        if (duration != null && request.seconds != null) {
            val node = n.optJSONObject(duration.nodeId)
            val ins = node?.optJSONObject("inputs")
            if (ins == null) errors.add(H3Message(R.string.plan_err_duration_node_missing))
            else {
                if (duration.expression == null) {
                    // No math node: the field is a frame count.
                    val frames = H3Resolution.snap(request.seconds * spec.fps, 17, 5, 3600)
                    ins.put(duration.input, frames)
                    notes.add(H3Message(R.string.plan_note_duration_frames, request.seconds, frames))
                } else {
                    ins.put(duration.input, request.seconds)
                    val frames = ComfyExpr.frames(duration.expression, request.seconds)
                    notes.add(H3Message(R.string.plan_note_duration_expression, request.seconds,
                        frames ?: "?"))
                }
            }
        }

        // ---- steps
        if (request.steps != null && spec.steps != null) {
            val ins = n.optJSONObject(spec.steps.nodeId)?.optJSONObject("inputs")
            if (ins == null) errors.add(H3Message(R.string.plan_err_steps_node_missing))
            else { ins.put(spec.steps.input, request.steps.coerceIn(1, 10000)); notes.add(H3Message(R.string.plan_note_steps, request.steps)) }
        }

        // ---- prompt
        if (request.prompt != null && spec.prompt != null)
            n.optJSONObject(spec.prompt.nodeId)?.optJSONObject("inputs")?.put(spec.prompt.input, request.prompt)

        // ---- LoRA edits
        // 关掉或没选文件的整颗摘掉，而不是把强度写 0：写 0 只是「不生效」，节点和文件名还在图里，
        // 读不读这个文件取决于服务器的实现（ComfyUI 的 nodes.py 对 `strength_model == 0 and
        // strength_clip == 0` 会早退，但那是它的内部细节，换一台没这个早退的服务器就成了「关了照旧
        // 加载」）。而且空的 `lora_name` 会被服务器当成「不在可选列表里」直接拒，所以必须在提交前
        // 摘掉。摘节点 + 把下游接回上游，与服务器版本无关。
        val removedLoras = mutableListOf<String>()
        request.loras.forEach { edit ->
            val node = n.optJSONObject(edit.id.substringBefore('/')) ?: return@forEach
            val ins = node.optJSONObject("inputs") ?: return@forEach
            if (edit.id.contains('/')) {
                val key = edit.id.substringAfter('/')
                val entry = ins.optJSONObject(key) ?: return@forEach
                // rgthree 的条目摘不掉（节点本身还要透传），空条目就只能靠 on 关掉。
                val file = edit.file ?: entry.optString("lora")
                if (file.isBlank()) {
                    entry.put("on", false)
                    return@forEach
                }
                if (edit.file != null) {
                    entry.put("lora", file)
                    notes.add(H3Message(R.string.plan_note_lora, file))
                }
                edit.strength?.let { entry.put("strength", it) }
                edit.enabled?.let { entry.put("on", it) }
            } else {
                // 模板可以带一颗还没选文件的空 LoRA 槽：空就等于不加载，和关掉同一处理。
                val file = edit.file ?: ins.optString("lora_name")
                if (edit.enabled == false || file.isBlank()) {
                    removedLoras += edit.id.substringBefore('/')
                    return@forEach
                }
                if (edit.file != null) {
                    ins.put("lora_name", file)
                    notes.add(H3Message(R.string.plan_note_lora, file))
                }
                edit.strength?.let {
                    if (ins.has("strength_model")) ins.put("strength_model", it)
                }
            }
        }
        // 兜底：连编辑都没送来的空槽，也要按「空＝不加载」处理。空的 `lora_name` 会被服务器当成
        // 「不在可选列表里」直接拒，空的 rgthree 条目则要显式关掉 `on` 才不会去读文件。
        for (id in n.keys().asSequence().toList()) {
            val node = n.optJSONObject(id) ?: continue
            val ins = node.optJSONObject("inputs") ?: continue
            when (node.optString("class_type")) {
                "LoraLoaderModelOnly", "LoraLoader" ->
                    if (ins.optString("lora_name").isBlank()) removedLoras += id
                "Power Lora Loader (rgthree)" -> ins.keys().asSequence().forEach { key ->
                    if (!Regex("^lora_\\d+$").matches(key)) return@forEach
                    val entry = ins.optJSONObject(key) ?: return@forEach
                    if (entry.optString("lora").isBlank()) entry.put("on", false)
                }
            }
        }
        if (removedLoras.isNotEmpty()) bypassNodes(n, removedLoras)

        // ---- extra LoRA chain, appended after the workflow's own loaders
        if (request.extraLoras.isNotEmpty()) {
            val added = injectExtraLoras(n, spec, request.extraLoras)
            if (added == null) errors.add(H3Message(R.string.plan_err_lora_tail))
            else notes.add(H3Message(R.string.plan_note_lora_added, added))
        }

        // ---- advanced parameters, written to the cell they were read from
        request.extras.forEach { (key, value) ->
            val id = key.substringBefore(':')
            val input = key.substringAfter(':', "")
            val ins = n.optJSONObject(id)?.optJSONObject("inputs")
            if (ins == null || input.isEmpty()) { errors.add(H3Message(R.string.plan_err_extra_missing, key)); return@forEach }
            // 释放显存三格同源：只改一格会变成「界面关了、显存还在清」。
            if (spec.vram != null && id == spec.vram.nodeId && input in VRAM_CELLS) {
                val on = value as? Boolean ?: value.toString().toBooleanStrictOrNull()
                if (on == null) { errors.add(H3Message(R.string.plan_err_extra_missing, key)); return@forEach }
                val boolIns = spec.vram.boolId?.let { n.optJSONObject(it)?.optJSONObject("inputs") }
                if (boolIns != null) boolIns.put("value", on)
                for (cell in VRAM_CELLS) {
                    // 挂在那颗布尔上的格子跟着走；写死字面量的格子自己改。
                    if (boolIns != null && ins.opt(cell) is JSONArray) continue
                    if (ins.has(cell)) ins.put(cell, on)
                }
                return@forEach
            }
            if (ins.opt(input) is JSONArray) errors.add(H3Message(R.string.plan_err_extra_linked, key))
            else ins.put(input, value)
        }

        if (errors.isNotEmpty()) return Result(source, notes, errors)

        // ---- drop what the outputs no longer reach
        // 编辑会删掉一些槽位：T2V 去掉首帧、尾帧槽位清空，加载器连同它那条预处理链一起作废。
        // 但下游那些节点（ImageResizeKJv2、MiniMaxH3AddGuide 之类）还指着已经删掉的加载器，
        // 而 ComfyUI 的 validate_prompt 是**逐节点全量**校验，跟可达性无关 —— 一根断线就够
        // 整份 prompt 400。所以清理必须真的按「原始输出节点还能不能走到」来删，不能只删读图节点。
        if (outputRoots.isNotEmpty()) pruneUnreachable(n, outputRoots)
        else spec.outputNodeId?.let { pruneUnreachable(n, setOf(it)) }

        // `/prompt` takes the bare node map; the display wrapper (`nodes`, name) is dropped here.
        return Result(n.toString(2), notes, emptyList())
    }

    /** 原始模板里没人消费的节点，也就是作者摆在那里的输出端（存盘、预览、合成）。 */
    private fun outputNodes(n: JSONObject): Set<String> {
        val consumed = mutableSetOf<String>()
        n.keys().forEach { id ->
            val inputs = n.optJSONObject(id)?.optJSONObject("inputs") ?: return@forEach
            inputs.keys().forEach { key ->
                val next = (inputs.opt(key) as? JSONArray)?.optString(0).orEmpty()
                if (next.isNotEmpty()) consumed += next
            }
        }
        return n.keys().asSequence().filter { it !in consumed }.toSet()
    }

    /**
     * 删掉从输出端走不到的整条死支，而不只是读图节点。
     *
     * 以前这里只删 `IMAGE_SOURCES`，理由是「输出走不到的节点 ComfyUI 不会校验也不会执行」。前半句
     * 是错的：`execution.validate_prompt` 逐条遍历 prompt 里的每个节点，一个断线就整份退回 400，
     * 与可达性无关。于是 T2V 删掉首帧加载器之后，下游 `ImageResizeKJv2.image`、`MiniMaxH3AddGuide.image`
     * 依然指着那个已经不在图里的 id，提交必挂。整支删掉才是唯一不会留断线的做法。
     */
    private fun pruneUnreachable(n: JSONObject, outputIds: Set<String>) {
        val reachable = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        outputIds.filter { n.has(it) }.forEach { if (reachable.add(it)) queue.add(it) }
        if (reachable.isEmpty()) return
        while (queue.isNotEmpty()) {
            val inputs = n.optJSONObject(queue.removeFirst())?.optJSONObject("inputs") ?: continue
            inputs.keys().asSequence().forEach { key ->
                val link = inputs.opt(key) as? JSONArray ?: return@forEach
                val next = link.optString(0, "")
                if (next.isNotEmpty() && n.has(next) && reachable.add(next)) queue.add(next)
            }
        }
        // A broken output id would otherwise be treated as "nothing is reachable".
        if (reachable.size < 2) return
        n.keys().asSequence().toList().forEach { id ->
            if (id !in reachable) n.remove(id)
        }
    }

    /**
     * 摘掉 [ids] 这些节点，并把下游接回它们各自的上游同一槽。
     *
     * 拿 LoRA 来说：链式写法很常见（`A → B → 采样器`），只按一层接会把下游接到另一个也要被摘掉的
     * 节点上，所以这里按 key 递归上溯，跳过同批被摘的节点，直到接上一个留下来的。
     * 输出槽 0 是 model、槽 1 是 clip（`LoraLoader` 两个都有，`LoraLoaderModelOnly` 只有 model）。
     */
    private fun bypassNodes(n: JSONObject, ids: List<String>) {
        val doomed = ids.toSet()

        /** 顺 [key] 上溯到第一个不摘的节点；中途全是同批要摘的节点就一路往上追。 */
        fun upstream(nodeId: String, key: String, seen: MutableSet<String>): Pair<String, Int>? {
            val link = n.optJSONObject(nodeId)?.optJSONObject("inputs")?.opt(key) as? JSONArray ?: return null
            val src = link.optString(0)
            if (src.isEmpty() || !n.has(src)) return null
            val slot = link.optInt(1, 0)
            if (src !in doomed) return src to slot
            if (!seen.add(src)) return null
            return upstream(src, if (slot == 1) "clip" else "model", seen)
        }

        val modelSlot = ids.associateWith { upstream(it, "model", mutableSetOf()) }
        val clipSlot = ids.associateWith { upstream(it, "clip", mutableSetOf()) }
        // 找不到落点的就留着别摘：摘了没人接，下游会指向一个不在图里的 id，比留着更糟。
        val removable = ids.filter { modelSlot[it] != null || clipSlot[it] != null }.toSet()
        if (removable.isEmpty()) return

        for (id in removable) {
            val model = modelSlot[id]
            val clip = clipSlot[id]
            for (other in n.keys().asSequence().toList()) {
                if (other in removable) continue
                val inputs = n.optJSONObject(other)?.optJSONObject("inputs") ?: continue
                for (key in inputs.keys().asSequence().toList()) {
                    val link = inputs.opt(key) as? JSONArray ?: continue
                    if (link.optString(0) != id) continue
                    val slot = link.optInt(1, 0)
                    val target = (if (slot == 1) (clip ?: model) else (model ?: clip)) ?: continue
                    inputs.put(key, JSONArray().put(target.first).put(target.second))
                }
            }
        }
        removable.forEach { n.remove(it) }
    }

    /**
     * Append [chain] after the workflow's own model loaders, the same way ComfyChair's
     * `LoraInjectionUtils` does: build `LoraLoaderModelOnly` nodes in order, then repoint every
     * consumer of the old tail at the last inserted node. The file itself is never rewritten.
     *
     * @return number of inserted nodes, or null when the model chain tail cannot be located.
     */
    private fun injectExtraLoras(n: JSONObject, spec: Spec, chain: List<LoraAdd>): Int? {
        // 只认图里还在的：关掉的 LoRA 已经摘掉了，再按 spec 找尾节点会选到一个不存在的 id。
        val own = (listOfNotNull(spec.unet?.nodeId) + spec.loras.map { it.id.substringBefore('/') })
            .distinct().filter { n.has(it) }
        if (own.isEmpty()) return null
        // Tail = a loader nothing else in the chain consumes.
        val fedBy = own.associateWith { id ->
            own.any { other ->
                other != id && n.optJSONObject(other)?.optJSONObject("inputs")?.let { ins ->
                    ins.keys().asSequence().any { k -> (ins.opt(k) as? JSONArray)?.optString(0) == id }
                } == true
            }
        }
        // Tail = the loader that no other loader in the chain consumes.
        val tail = own.firstOrNull { fedBy[it] == false } ?: return null

        val consumers = mutableListOf<Triple<String, String, Int>>()
        n.keys().asSequence().forEach { id ->
            val ins = n.optJSONObject(id)?.optJSONObject("inputs") ?: return@forEach
            ins.keys().asSequence().forEach { k ->
                val link = ins.opt(k) as? JSONArray ?: return@forEach
                if (link.optString(0) == tail) consumers.add(Triple(id, k, link.optInt(1, 0)))
            }
        }
        if (consumers.isEmpty()) return null

        var next = (n.keys().asSequence().mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0) + 1
        var current = tail
        chain.take(LoraAdd.MAX_ENTRIES).forEach { entry ->
            var id = next.toString()
            while (n.has(id)) { next++; id = next.toString() }
            n.put(id, JSONObject()
                .put("class_type", "LoraLoaderModelOnly")
                .put("inputs", JSONObject()
                    .put("lora_name", entry.name)
                    .put("strength_model", entry.strength.coerceIn(LoraAdd.MIN_STRENGTH, LoraAdd.MAX_STRENGTH))
                    .put("model", JSONArray().put(current).put(0))))
            current = id
            next++
        }
        consumers.forEach { (id, key, slot) ->
            n.optJSONObject(id)?.optJSONObject("inputs")?.put(key, JSONArray().put(current).put(slot))
        }
        return chain.size.coerceAtMost(LoraAdd.MAX_ENTRIES)
    }

    /** Ratio label (`16:9`) -> the server's own COMBO string (`16:9 (Widescreen)`). */
    fun matchRatio(label: String, options: List<String>): String? {
        val clean = label.substringBefore('(').trim()
        return options.firstOrNull { it.substringBefore('(').trim() == clean }
            ?: options.firstOrNull { it.startsWith(clean) }
    }

    private val defaultAspectOptions = listOf(
        "1:1 (Square)", "2:3 (Portrait Photo)", "3:2 (Photo)", "3:4 (Portrait Standard)",
        "4:3 (Standard)", "9:16 (Portrait Widescreen)", "16:9 (Widescreen)", "21:9 (Ultrawide)"
    )

    /**
     * Point [input] at [filename]. A dedicated LoadImage is added when the current source is shared
     * or is not a LoadImage, so no other interface changes its filename.
     */
    private fun attach(n: JSONObject, coreId: String, input: String, filename: String) {
        val core = n.optJSONObject(coreId)?.optJSONObject("inputs") ?: return
        val current = (core.opt(input) as? JSONArray)?.optString(0)
        val src = current?.let { n.optJSONObject(it) }
        if (src != null && src.optString("class_type") == "LoadImage") {
            val consumers = n.keys().asSequence().sumOf { id ->
                val ins = n.optJSONObject(id)?.optJSONObject("inputs") ?: return@sumOf 0
                ins.keys().asSequence().count { k -> (ins.opt(k) as? JSONArray)?.optString(0) == current }
            }
            if (consumers <= 1) {
                src.getJSONObject("inputs").put("image", filename)
                activate(src)
                return
            }
        }
        var id = ((n.keys().asSequence().mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0) + 1).toString()
        while (n.has(id)) id += "_h3"
        n.put(id, JSONObject().put("class_type", "LoadImage").put("inputs", JSONObject().put("image", filename)))
        core.put(input, JSONArray().put(id).put(0))
    }

    /**
     * Clear the editor's bypass mark from a loader this submission actually uses.
     *
     * A LiteGraph file says "off" with `mode: 4`, and these Turbo workflows ship every reference
     * loader bypassed — the author's way of saying "un-bypass the one you want". Picking a file in
     * the app *is* that choice, so the marker goes: the submitted graph then says plainly what it
     * does, instead of carrying a note that the file had this node switched off.
     */
    private fun activate(node: JSONObject?) {
        node?.remove("mode")
    }

    /**
     * 把 [filename] 写进真正读这张文件的 LoadImage。
     *
     * 图的上游未必直接是 LoadImage：ErosMax 二采模板在 LoadImage 与引导节点之间夹了一颗
     * `ImageResizeKJv2`（「起始图按最终尺寸裁切」）。往中间那颗写字符串，等于把它的 `image`
     * 连线换成文件名，服务端在 `B, H, W, C = image.shape` 上抛
     * `AttributeError: 'str' object has no attribute 'shape'`；被顶掉连线的 LoadImage 也会
     * 因为不可达被剪掉，整张图查不出断链，提交前检查照样放行。
     *
     * 所以顺 IMAGE 连线往上找那颗读文件的节点再写；一路找不到就原样不动，宁可让模板的样例图
     * 留在原地，也不把名字塞进计算节点。
     */
    private fun writeFrame(n: JSONObject, sourceId: String?, filename: String) {
        var id = sourceId
        val seen = mutableSetOf<String>()
        while (id != null && seen.add(id)) {
            val node = n.optJSONObject(id) ?: return
            val ins = node.optJSONObject("inputs") ?: return
            if (node.optString("class_type") == "LoadImage") {
                ins.put("image", filename)
                activate(node)
                return
            }
            id = (ins.opt("image") as? JSONArray)?.optString(0)?.takeIf { it.isNotEmpty() }
        }
    }

    /**
     * For H3 Turbo Guide workflows (where guides are chained via MiniMaxH3AddGuide rather than
     * first_frame/last_frame sockets on the core node):
     * - T2V (neither frame): bypass both guides so guiders connect straight to the core's
     *   conditioning, and drop the reference sockets the guides were fed from.
     * - I2V (first only): write the picked starting image, bypass the tail guides so the guiders
     *   read the head guides.
     * - FL2V (both): write the starting image and the ending image, keep the full chain.
     * - Tail only: write the ending image, bypass the head guides.
     *
     * 每一处写图都走 [writeFrame]：引导节点的上游可能是 `ImageResizeKJv2` 这类处理节点，
     * 直接往它身上写文件名会把连线换成字符串，服务端随即在 `image.shape` 上崩。
     */
    private fun wireTurboGuides(n: JSONObject, coreId: String, first: String?, last: String?, notes: MutableList<H3Message>) {
        val guideIds = n.keys().asSequence().filter { n.optJSONObject(it)?.optString("class_type") == "MiniMaxH3AddGuide" }.toList()
        if (guideIds.isEmpty()) return

        val core = n.optJSONObject(coreId)?.optJSONObject("inputs")

        /** ref_images 那条连线指向的节点。不写死节点号：换一版模板就失效，且是静默失效。 */
        fun refSource(input: String): String? = (core?.opt(input) as? JSONArray)?.optString(0)

        /** 引导节点这张图的上游节点。 */
        fun guideSource(guideId: String): String? =
            (n.optJSONObject(guideId)?.optJSONObject("inputs")?.opt("image") as? JSONArray)?.optString(0)

        // Identify head guides (frame_idx == 0) and tail guides (frame_idx == -1)
        val headGuides = guideIds.filter { n.optJSONObject(it)?.optJSONObject("inputs")?.optInt("frame_idx", 999) == 0 }
        val tailGuides = guideIds.filter { n.optJSONObject(it)?.optJSONObject("inputs")?.optInt("frame_idx", 999) == -1 }

        // Find guiders (e.g. BasicGuider) that consume from tail guides or head guides
        val guiders = n.keys().asSequence().filter { id ->
            val cond = (n.optJSONObject(id)?.optJSONObject("inputs")?.opt("conditioning") as? JSONArray)?.optString(0)
            cond != null && (cond in tailGuides || cond in headGuides)
        }.toList()

        when {
            // 1. Pure T2V: neither frame provided
            first == null && last == null -> {
                guiders.forEach { gId ->
                    n.optJSONObject(gId)?.optJSONObject("inputs")?.put("conditioning", JSONArray().put(coreId).put(0))
                }
                core?.remove("ref_images.ref_image_0")
                core?.remove("ref_images.ref_image_1")
                notes.add(H3Message(R.string.plan_note_turbo_bypass_all))
            }
            // 2. Head only: first frame provided, no tail frame
            first != null && last == null -> {
                headGuides.forEach { writeFrame(n, guideSource(it), first) }
                writeFrame(n, refSource("ref_images.ref_image_0"), first)

                // Bypass tail guides: connect guiders to head guides (181 for 151:29, 182 for 151:32)
                guiders.forEach { gId ->
                    val condArr = n.optJSONObject(gId)?.optJSONObject("inputs")?.optJSONArray("conditioning")
                    val currentTail = condArr?.optString(0)
                    val parentHead = if (currentTail != null) {
                        (n.optJSONObject(currentTail)?.optJSONObject("inputs")?.opt("positive") as? JSONArray)?.optString(0)
                    } else null
                    if (parentHead != null && parentHead in headGuides) {
                        n.optJSONObject(gId)?.optJSONObject("inputs")?.put("conditioning", JSONArray().put(parentHead).put(0))
                    } else if (headGuides.isNotEmpty()) {
                        n.optJSONObject(gId)?.optJSONObject("inputs")?.put("conditioning", JSONArray().put(headGuides.first()).put(0))
                    }
                }
                core?.remove("ref_images.ref_image_1")
                notes.add(H3Message(R.string.plan_note_turbo_first_only))
            }
            // 3. Both frames provided
            first != null && last != null -> {
                headGuides.forEach { writeFrame(n, guideSource(it), first) }
                writeFrame(n, refSource("ref_images.ref_image_0"), first)

                tailGuides.forEach { writeFrame(n, guideSource(it), last) }
                writeFrame(n, refSource("ref_images.ref_image_1"), last)
                notes.add(H3Message(R.string.plan_note_turbo_both))
            }
            // 4. Tail only: no first frame, only tail frame
            first == null && last != null -> {
                tailGuides.forEach { tId ->
                    writeFrame(n, guideSource(tId), last)
                    // Bypass head guide: connect tail guide directly to core
                    n.optJSONObject(tId)?.optJSONObject("inputs")?.put("positive", JSONArray().put(coreId).put(0))
                }
                writeFrame(n, refSource("ref_images.ref_image_1"), last)
                core?.remove("ref_images.ref_image_0")
                notes.add(H3Message(R.string.plan_note_turbo_last_only))
            }
        }
    }

    /** Status text for one mode, used by the mode selector and the acceptance report. */
    fun modeHint(spec: Spec, mode: Mode): H3Message = when (mode) {
        Mode.T2V -> H3Message(R.string.plan_hint_t2v)
        Mode.I2V -> H3Message(R.string.plan_hint_i2v)
        Mode.FL2V -> H3Message(R.string.plan_hint_fl2v)
        Mode.R2V -> H3Message(R.string.plan_hint_r2v, refLimit(spec))
    }
}
