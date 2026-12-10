package sh.hnet.comfychair.workflow

import org.json.JSONArray
import org.json.JSONObject

/**
 * The value a takeover starts from: what the node feeding an input would send it, read from that node's own literals,
 * so a taken value begins where the workflow already was instead of at the app's default.
 *
 * A size node usually carries no "width"/"height" literal: it carries a ratio and a fixed edge and computes both. That
 * pair is worked out here, rounded to the node's own step and kept within its bounds. Anything that can't be told
 * returns null, and the screen then falls back to its own default while saying so.
 */
object TakeoverValues {

    /**
     * Fields whose value may be taken over from the node feeding them: numbers the app fills, never text, models or
     * option lists (a prompt or a model name belongs to the graph, not to a field).
     */
    val KEYS: Set<String> = setOf(
        "width", "height", "steps", "denoise", "seed", "batch_size",
        "length", "frame_rate", "scale_by", "megapixels"
    )

    fun isTakeoverField(fieldKey: String): Boolean = fieldKey in KEYS

    /** A value's own names, the first that the node carries wins. */
    private val ALIASES: Map<String, List<String>> = mapOf(
        "width" to listOf("width", "宽度", "宽像素", "自定义宽度"),
        "height" to listOf("height", "高度", "高像素", "自定义高度"),
        "steps" to listOf("steps", "步数"),
        "denoise" to listOf("denoise", "降噪"),
        "seed" to listOf("seed", "noise_seed", "种子"),
        "batch_size" to listOf("batch_size", "批量"),
        "length" to listOf("length", "帧数", "时长"),
        "frame_rate" to listOf("frame_rate", "fps", "帧率"),
        "scale_by" to listOf("scale_by", "放大倍数", "倍数"),
        "megapixels" to listOf("megapixels", "百万像素")
    )

    /** A number input named like [fieldKey], in the order its names are listed. */
    private fun byAlias(fieldKey: String, literals: Map<String, Any?>): Any? {
        val names = ALIASES[fieldKey] ?: return null
        for (name in names) {
            val hit = literals.entries.firstOrNull { it.key.equals(name, ignoreCase = true) } ?: continue
            (hit.value as? Number)?.let { return it }
        }
        return null
    }

    /** A ratio's two sides as "9:16", "9：16" or "9:16 (Portrait)". */
    private val RATIO = Regex("""^\s*(\d+)\s*[:：]\s*(\d+)""")

    private fun ratioOf(literals: Map<String, Any?>): Pair<Int, Int>? {
        for (value in literals.values) {
            val text = value as? String ?: continue
            val match = RATIO.find(text) ?: continue
            val a = match.groupValues[1].toIntOrNull() ?: continue
            val b = match.groupValues[2].toIntOrNull() ?: continue
            if (a > 0 && b > 0) return a to b
        }
        return null
    }

    private fun has(key: String, vararg words: String): Boolean = words.any { key.contains(it, ignoreCase = true) }

    /**
     * The width and height a ratio node computes: its ratio, the edge it fixes (the short one unless its mode or the
     * edge's own name says the long one), rounded down to its step and kept within its long edge's bounds.
     */
    private fun fromRatio(literals: Map<String, Any?>): Pair<Int, Int>? {
        val (a, b) = ratioOf(literals) ?: return null

        // The edge it fixes: a named number, not a bound
        val edgeEntry = literals.entries.firstOrNull { (key, value) ->
            value is Number && !has(key, "最小", "最大", "min", "max") &&
                (has(key, "像素", "pixel", "短边", "长边", "edge", "size") || has(key, "固定"))
        } ?: return null
        val edge = edgeEntry.value as? Number ?: return null

        val stepEntry = literals.entries.firstOrNull { (key, value) -> value is Number && has(key, "取整", "step") }
        val step = (stepEntry?.value as? Number)?.toInt()?.takeIf { it > 1 } ?: 1
        val minLong = literals.entries.firstOrNull { (key, value) -> value is Number && has(key, "最小", "min") }
            ?.value?.let { (it as Number).toInt() }
        val maxLong = literals.entries.firstOrNull { (key, value) -> value is Number && has(key, "最大", "max") }
            ?.value?.let { (it as Number).toInt() }

        // Short or long edge fixed: its mode first, then the edge's own name
        val mode = literals.values.firstOrNull { it is String && (has(it, "短边", "长边")) } as? String
        val shortFixed = when {
            has(edgeEntry.key, "短边") -> true
            has(edgeEntry.key, "长边") -> false
            mode != null && has(mode, "长边") -> false
            else -> true
        }

        fun round(value: Double): Int = ((value / step).toInt() * step)

        val shortSide = minOf(a, b).toDouble()
        val longSide = maxOf(a, b).toDouble()
        var shortPx = if (shortFixed) edge.toDouble() else edge.toDouble() * shortSide / longSide
        var longPx = if (shortFixed) edge.toDouble() * longSide / shortSide else edge.toDouble()
        longPx = round(longPx).toDouble().let { value ->
            val low = minLong ?: Int.MIN_VALUE
            val high = maxLong ?: Int.MAX_VALUE
            value.coerceIn(low.toDouble(), high.toDouble())
        }
        if (!shortFixed) shortPx = longPx * shortSide / longSide
        val width = if (a >= b) round(longPx) else round(shortPx)
        val height = if (a >= b) round(shortPx) else round(longPx)
        return if (width > 0 && height > 0) width to height else null
    }

    /** The value [fieldKey] starts from, read from a node's own literal values. */
    fun derive(fieldKey: String, literals: Map<String, Any?>): Any? {
        if (fieldKey == "width" || fieldKey == "height") {
            fromRatio(literals)?.let { (width, height) -> return if (fieldKey == "width") width else height }
        }
        val alias = byAlias(fieldKey, literals) ?: return null
        return when (fieldKey) {
            "seed" -> (alias as Number).toLong()
            "denoise", "scale_by", "megapixels" -> (alias as Number).toDouble()
            else -> (alias as Number).toInt()
        }
    }

    /** The value [fieldKey] starts from, read from a node of the graph (a literal's value, no links). */
    fun deriveFrom(node: WorkflowNode, fieldKey: String): Any? {
        val literals = node.inputs.mapNotNull { (key, value) ->
            ((value as? InputValue.Literal)?.value)?.let { key to it }
        }.toMap()
        return derive(fieldKey, literals)
    }

    /** The value [fieldKey] starts from, read from a node of a stored workflow (a value that is no link). */
    fun deriveFrom(node: JSONObject, fieldKey: String): Any? {
        val inputs = node.optJSONObject("inputs") ?: return null
        val literals = inputs.keys().asSequence().mapNotNull { key ->
            when (val value = inputs.opt(key)) {
                is JSONArray, is JSONObject, null -> null
                else -> key to value
            }
        }.toMap()
        return derive(fieldKey, literals)
    }

    /** A link of a stored workflow's input ([sourceNodeId, outputIndex]), or null when it holds a value of its own. */
    fun linkOf(inputs: JSONObject, inputKey: String): FieldLink? {
        val link = inputs.optJSONArray(inputKey) ?: return null
        val nodeId = link.optString(0)
        if (nodeId.isEmpty()) return null
        return FieldLink(nodeId = nodeId, outputIndex = link.optInt(1, 0), nodeName = "")
    }
}

/** Takeovers of a stored workflow: the link each taken value came from, so taking one can be undone. */
object Takeovers {
    const val KEY = "takeovers"

    fun fromJson(root: JSONObject?): Map<String, FieldLink> {
        val json = root?.optJSONObject(KEY) ?: return emptyMap()
        return json.keys().asSequence().mapNotNull { fieldKey ->
            val entry = json.optJSONObject(fieldKey) ?: return@mapNotNull null
            val nodeId = entry.optString("fromNode")
            if (nodeId.isEmpty()) return@mapNotNull null
            fieldKey to FieldLink(nodeId, entry.optInt("fromOutput", 0), entry.optString("fromName"))
        }.toMap()
    }

    fun toJson(taken: Map<String, Pair<String, FieldLink>>): JSONObject = JSONObject().apply {
        taken.forEach { (fieldKey, value) ->
            val (inputKey, link) = value
            put(fieldKey, JSONObject().apply {
                put("input", inputKey)
                put("fromNode", link.nodeId)
                put("fromOutput", link.outputIndex)
                put("fromName", link.nodeName)
            })
        }
    }
}
