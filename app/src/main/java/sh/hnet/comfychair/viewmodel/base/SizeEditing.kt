package sh.hnet.comfychair.viewmodel.base

import sh.hnet.comfychair.model.WorkflowDefaults
import kotlin.math.roundToInt

internal val dimensionSteps = listOf(8, 16, 32, 64)

internal fun alignedSide(value: Double, step: Int): Int {
    val unit = step.takeIf { it in dimensionSteps } ?: 8
    return ((value.coerceIn(0.0, 4096.0) / unit).roundToInt() * unit).coerceIn(maxOf(16, unit), 4096)
}

internal fun GenerationParams.withDefaultSize(defaults: WorkflowDefaults?, fallback: GenerationParams): GenerationParams {
    val w = defaults?.width?.takeIf { it in 1..4096 } ?: fallback.width.toIntOrNull()?.coerceIn(1, 4096) ?: 1024
    val h = defaults?.height?.takeIf { it in 1..4096 } ?: fallback.height.toIntOrNull()?.coerceIn(1, 4096) ?: 1024
    return copy(
        width = w.toString(), height = h.toString(),
        sizeReference = if (sizeLocked) w to h else null,
        sizeClipped = false, editingWidth = null, widthError = null, heightError = null
    )
}

internal fun GenerationParams.validSize(): Pair<Int, Int>? {
    val w = width.toIntOrNull()?.takeIf { it in 1..4096 } ?: return null
    val h = height.toIntOrNull()?.takeIf { it in 1..4096 } ?: return null
    return w to h
}

private fun partnerExact(typed: Int, isWidth: Boolean, reference: Pair<Int, Int>): Double =
    if (isWidth) typed.toDouble() * reference.second / reference.first
    else typed.toDouble() * reference.first / reference.second

// The typed side keeps the raw text; the partner comes from the fixed reference, so a half-typed
// number (7, 78) can never become the next denominator and run the other side up to the limit.
internal fun GenerationParams.typeSide(text: String, isWidth: Boolean): GenerationParams {
    if (sizeLocked && isWidth != sizeKeepWidth) return this
    val draft = copy(
        width = if (isWidth) text else width, height = if (isWidth) height else text,
        editingWidth = isWidth, sizeReference = sizeReference.takeIf { sizeLocked }, sizeClipped = false
    )
    if (!sizeLocked) return draft
    val reference = draft.sizeReference ?: return draft
    val typed = text.toIntOrNull()?.takeIf { it in 1..4096 } ?: return draft
    val exact = partnerExact(typed, isWidth, reference)
    val other = alignedSide(exact, sizeStep).toString()
    return draft.copy(
        width = if (isWidth) text else other, height = if (isWidth) other else text,
        sizeClipped = exact > 4096 || exact < maxOf(16, sizeStep)
    )
}

internal fun GenerationParams.finishSize(): GenerationParams {
    val side = editingWidth ?: return this
    val typed = (if (side) width else height).toIntOrNull()?.takeIf { it in 1..4096 } ?: return this
    val snapped = alignedSide(typed.toDouble(), sizeStep)
    val snappedText = snapped.toString()
    if (!sizeLocked) {
        return copy(width = if (side) snappedText else width, height = if (side) height else snappedText, editingWidth = null)
    }
    val reference = sizeReference ?: return copy(
        width = if (side) snappedText else width, height = if (side) height else snappedText, editingWidth = null
    )
    val exact = partnerExact(snapped, side, reference)
    val other = alignedSide(exact, sizeStep).toString()
    return copy(
        width = if (side) snappedText else other,
        height = if (side) other else snappedText,
        editingWidth = null,
        sizeClipped = exact > 4096 || exact < maxOf(16, sizeStep)
    )
}

/** Picking a shape only changes the side it fills; the lock switch is left as the user set it. */
internal fun GenerationParams.withRatio(reference: Pair<Int, Int>): GenerationParams {
    val anchor = if (sizeKeepWidth) width else height
    val typed = anchor.toIntOrNull()?.takeIf { it in 1..4096 } ?: return this
    val snapped = alignedSide(typed.toDouble(), sizeStep)
    val exact = partnerExact(snapped, sizeKeepWidth, reference)
    val other = alignedSide(exact, sizeStep).toString()
    val snappedText = snapped.toString()
    return copy(
        width = if (sizeKeepWidth) snappedText else other,
        height = if (sizeKeepWidth) other else snappedText,
        sizeReference = reference,
        editingWidth = null,
        sizeClipped = exact > 4096 || exact < maxOf(16, sizeStep)
    )
}

internal fun GenerationParams.withPreset(w: Int, h: Int): GenerationParams = copy(
    width = alignedSide(w.toDouble(), sizeStep).toString(), height = alignedSide(h.toDouble(), sizeStep).toString(),
    sizeReference = w to h, editingWidth = null, sizeClipped = false
)

internal fun GenerationParams.toggleSizeLock(): GenerationParams {
    val current = finishSize()
    if (sizeLocked) return current.copy(sizeLocked = false, sizeClipped = false)
    val size = current.validSize() ?: return current
    return current.copy(sizeLocked = true, sizeReference = current.sizeReference ?: size, sizeClipped = false)
}

internal fun GenerationParams.changeStep(step: Int): GenerationParams {
    if (step !in dimensionSteps) return this
    val (w, h) = validSize() ?: return copy(sizeStep = step)
    val next = copy(sizeStep = step)
    return if (sizeReference != null) next.withRatio(sizeReference)
    else next.withPreset(w, h).copy(sizeReference = null)
}

internal fun GenerationParams.swapSize(): GenerationParams {
    val done = finishSize()
    if (done.validSize() == null) return this
    return done.copy(
        width = done.height, height = done.width,
        sizeReference = done.sizeReference?.let { it.second to it.first },
        sizeClipped = false
    )
}
