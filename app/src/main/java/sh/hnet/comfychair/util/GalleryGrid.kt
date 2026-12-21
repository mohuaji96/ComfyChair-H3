package sh.hnet.comfychair.util

/**
 * Columns of the Gallery's grid, from two (the largest tiles) to five (the smallest). The chosen step is remembered
 * and kept in the settings backup.
 */
enum class GalleryColumns(val columns: Int) {
    TWO(2),
    THREE(3),
    FOUR(4),
    FIVE(5);

    companion object {
        /** Two columns, as the Gallery always showed, until the pinch chooses another step. */
        val DEFAULT = TWO

        fun of(name: String?): GalleryColumns = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * A pinch between the grid's steps, by thresholds: the fingers don't move the tiles; spreading them [THRESHOLD] times
 * apart (or closing them as much) since the last change switches to the neighbouring step at once. The zoom counts
 * again from 1 after each change, so going back needs the same way back and a pinch near a threshold doesn't flicker
 * between two steps. At the first or last step the zoom doesn't build up past 1 in the direction there is no step, so
 * the way back starts at once.
 */
object PinchSteps {
    const val THRESHOLD = 1.25f

    /**
     * Where the pinch stands after the fingers' [zoom] (since the last change) at [step]: the step it changes to, or
     * null, and the zoom to count on with.
     */
    fun track(step: GalleryColumns, zoom: Float): Pair<GalleryColumns?, Float> {
        val steps = GalleryColumns.entries
        val i = steps.indexOf(step)
        return when {
            // Spreading: fewer, larger tiles
            zoom >= THRESHOLD && i > 0 -> steps[i - 1] to 1f
            // Closing: more, smaller tiles
            zoom <= 1f / THRESHOLD && i < steps.lastIndex -> steps[i + 1] to 1f
            i == 0 -> null to zoom.coerceAtMost(1f)
            i == steps.lastIndex -> null to zoom.coerceAtLeast(1f)
            else -> null to zoom
        }
    }
}
