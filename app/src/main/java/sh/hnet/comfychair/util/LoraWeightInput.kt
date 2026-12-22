package sh.hnet.comfychair.util

import java.util.Locale
import kotlin.math.abs

/**
 * Pure input filtering and parsing for compact LoRA weight fields (H3 studio and Burst editor).
 * Allows users to clear the field or type intermediate decimals like "0." without snapping back to "0.0".
 */
object LoraWeightInput {

    /**
     * Filters raw typed text to keep digits, at most one decimal point (normalizing ',' to '.'),
     * and an optional leading '-' when [allowNegative] is true.
     */
    fun filter(raw: String, allowNegative: Boolean = false): String {
        val sb = StringBuilder(raw.length)
        var hasDot = false
        for (ch in raw) {
            when {
                ch.isDigit() -> sb.append(ch)
                (ch == '.' || ch == ',') && !hasDot -> {
                    hasDot = true
                    sb.append('.')
                }
                ch == '-' && allowNegative && sb.isEmpty() -> sb.append('-')
            }
        }
        return sb.toString()
    }

    /**
     * Parses [text] into a Double clamped to [min]..[max], or returns null if the field is empty
     * or still an incomplete prefix ("", ".", "-", "-.").
     */
    fun parse(text: String, min: Double, max: Double): Double? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "-" || trimmed == "-.") return null
        val parsed = trimmed.toDoubleOrNull() ?: return null
        if (!parsed.isFinite()) return null
        val clamped = parsed.coerceIn(min, max)
        return if (clamped == 0.0) 0.0 else clamped
    }

    /** Formats a numeric weight cleanly for display without trailing noise or "-0.0". */
    fun format(value: Double): String {
        val clean = if (value == 0.0) 0.0 else value
        if (abs(clean - clean.toLong()) < 1e-6) {
            return String.format(Locale.ROOT, "%.1f", clean)
        }
        return clean.toString()
    }
}
