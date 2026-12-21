package sh.hnet.comfychair.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "nowhere to be found" placeholder only stands in for a record the phone and server both lack. */
class GalleryTileStateTest {

    private fun shows(
        localOnly: Boolean = true,
        hasBitmap: Boolean = false,
        isLoading: Boolean = false,
        hasLocalPath: Boolean = false,
        connected: Boolean = true,
        offlineMode: Boolean = false
    ) = showsMissingPlaceholder(localOnly, hasBitmap, isLoading, hasLocalPath, connected, offlineMode)

    @Test
    fun aRecordWithNoPictureAnywhereSaysSo() {
        assertTrue(shows())
    }

    @Test
    fun aRecordWithItsPictureIsNotMissing() {
        assertFalse(shows(hasBitmap = true))
        assertFalse(shows(hasLocalPath = true))
    }

    @Test
    fun nothingIsMissingWhileStillLoading() {
        assertFalse(shows(isLoading = true))
    }

    @Test
    fun entriesTheServerListsKeepTheirOwnFace() {
        assertFalse(shows(localOnly = false))
    }

    @Test
    fun offlineNeverCallsARecordMissing() {
        assertFalse(shows(offlineMode = true))
        assertFalse(shows(connected = false))
        assertFalse(shows(offlineMode = true, connected = false))
    }
}
