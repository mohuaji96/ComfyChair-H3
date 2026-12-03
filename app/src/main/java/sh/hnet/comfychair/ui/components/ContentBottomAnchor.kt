package sh.hnet.comfychair.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.roundToInt

/**
 * Window-space top edge (in pixels) of the fixed input dock of the page on screen.
 *
 * A page publishes it from the element whose top edge *is* the top of that dock: the preview area
 * of the generation screens (the weighted half of their column) and the summary bar of the H3
 * workspace. The message bar reads it and lifts itself to just above the dock, so it never covers
 * the prompt field, the parameter chips or the generate button.
 *
 * Measured rather than hard-coded: the docks are different heights on different pages, and the
 * keyboard moves them. A constant would be right on one page and wrong on the next.
 *
 * [topPx] of 0 means the page on screen has no dock; the bar then sits where it always did.
 */
class DockTopAnchor {

    private var nextReporter = 1
    private var owner = 0

    var topPx by mutableIntStateOf(0)
        private set

    /** Identity for one reporter; a page keeps the one it was given for its whole life. */
    fun claim(): Int = nextReporter++

    /**
     * Last reporter wins. During a screen transition both pages are laid out, and the one that
     * lays out last is the one arriving, which is the one whose dock the bar must clear.
     */
    fun report(reporter: Int, topPx: Int) {
        owner = reporter
        this.topPx = topPx
    }

    /** A page that goes away stops speaking for the anchor, unless the next page already does. */
    fun release(reporter: Int) {
        if (owner != reporter) return
        owner = 0
        topPx = 0
    }
}

val LocalDockTopAnchor = compositionLocalOf<DockTopAnchor?> { null }

/**
 * For an element that sits directly above the dock (the preview area): its bottom edge is the
 * dock's top.
 *
 * @param slot Distinguishes reporters on the same page; use a literal string
 */
@Composable
fun Modifier.reportDockBelow(slot: String): Modifier = reportDock(slot, bottomEdge = true)

/**
 * For the dock itself (the H3 summary bar): its top edge is the dock's top.
 */
@Composable
fun Modifier.reportDockSelf(slot: String): Modifier = reportDock(slot, bottomEdge = false)

@Composable
private fun Modifier.reportDock(slot: String, bottomEdge: Boolean): Modifier {
    val anchor = LocalDockTopAnchor.current ?: return this
    val reporter = remember(anchor, slot) { anchor.claim() }
    DisposableEffect(anchor, reporter) {
        onDispose { anchor.release(reporter) }
    }
    return onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        anchor.report(reporter, (if (bottomEdge) bounds.bottom else bounds.top).roundToInt())
    }
}
