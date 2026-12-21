package sh.hnet.comfychair.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Gallery's steps and the pinch thresholds that switch between them. */
class GalleryColumnsTest {

    @Test
    fun stepsRunFromTwoLargestTilesToFiveSmallest() {
        assertEquals(listOf(2, 3, 4, 5), GalleryColumns.entries.map { it.columns })
        assertEquals(GalleryColumns.TWO, GalleryColumns.DEFAULT)
    }

    @Test
    fun unknownOrMissingNamesFallBackToTheDefault() {
        assertEquals(GalleryColumns.TWO, GalleryColumns.of(null))
        assertEquals(GalleryColumns.TWO, GalleryColumns.of("SIX"))
        assertEquals(GalleryColumns.FOUR, GalleryColumns.of("FOUR"))
    }

    @Test
    fun spreadingTheFingersShowsFewerColumnsClosingThemMore() {
        assertEquals(GalleryColumns.THREE to 1f, PinchSteps.track(GalleryColumns.FOUR, 1.3f))
        assertEquals(GalleryColumns.FIVE to 1f, PinchSteps.track(GalleryColumns.FOUR, 0.7f))
        // Below the threshold nothing changes and the zoom keeps counting
        assertEquals(null to 1.1f, PinchSteps.track(GalleryColumns.FOUR, 1.1f))
    }

    @Test
    fun theEndsHoldInTheirOwnDirectionOnly() {
        // At two columns spreading does nothing and doesn't build up
        assertEquals(null to 1f, PinchSteps.track(GalleryColumns.TWO, 1.6f))
        // Closing from the two columns goes on to three
        assertEquals(GalleryColumns.THREE to 1f, PinchSteps.track(GalleryColumns.TWO, 0.7f))
        // At five columns closing does nothing and doesn't build up
        assertEquals(null to 1f, PinchSteps.track(GalleryColumns.FIVE, 0.5f))
        // Spreading from five goes back to four
        assertEquals(GalleryColumns.FOUR to 1f, PinchSteps.track(GalleryColumns.FIVE, 1.4f))
    }

    @Test
    fun aStepAfterChangeCountsAgainFromOne() {
        // A long pinch across two steps: each change resets the count so the second step needs another full spread
        val (first, base) = PinchSteps.track(GalleryColumns.FIVE, 1.3f)
        assertEquals(GalleryColumns.FOUR, first)
        assertEquals(1f, base)
        // Right at the threshold from the other side nothing happens (no flicker)
        assertNull(PinchSteps.track(GalleryColumns.THREE, 1.249f).first)
    }
}
