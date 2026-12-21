package sh.hnet.comfychair

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.ui.navigation.isLastBack

/** The last back (the tab the main screen opened at) sends the app to the background; the others go back a step. */
class RootBackTest {
    private val start = "text_to_image"

    @Test
    fun backAtTheOpeningTabIsTheLastOne() {
        assertTrue(isLastBack(start, start))
    }

    @Test
    fun otherTabsAndPagesHaveAStepToGoBack() {
        assertFalse(isLastBack("gallery", start))
        assertFalse(isLastBack("settings", start))
        assertFalse(isLastBack(null, start))
        assertFalse(isLastBack(start, "gallery"))
    }
}
