package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.repository.GallerySurvivors
import sh.hnet.comfychair.viewmodel.GalleryItem

/**
 * Records the gallery keeps after ComfyUI restarts (its history is empty then): everything it listed before stays,
 * except what the user deleted or what is tombstoned.
 */
class GallerySurvivorsTest {
    private fun item(prompt: String, file: String = "$prompt.png", localOnly: Boolean = false) =
        GalleryItem(promptId = prompt, filename = file, subfolder = "", type = "output", isVideo = false, localOnly = localOnly)

    @Test
    fun everythingPreviouslyListedStaysWhenTheServersHistoryIsEmpty() {
        val cached = listOf(item("p1"), item("p2"), item("p3"))
        val kept = GallerySurvivors.keep(cached, listed = emptySet(), deleted = emptySet(), tombstoned = { false })
        assertEquals(listOf("p1", "p2", "p3"), kept.map { it.promptId })
        // They are shown as the gallery's own copies from now on, keeping any other field as it was
        assertTrue(kept.all { it.localOnly })
        assertEquals(cached.map { it.filename }, kept.map { it.filename })
    }

    @Test
    fun whatTheServerStillListsIsNotDuplicated() {
        val cached = listOf(item("p1"), item("p2"))
        val kept = GallerySurvivors.keep(cached, listed = setOf("p2"), deleted = emptySet(), tombstoned = { false })
        assertEquals(listOf("p1"), kept.map { it.promptId })
    }

    @Test
    fun whatTheUserDeletedOrThatIsTombstonedDoesNotComeBack() {
        val cached = listOf(item("p1"), item("p2"), item("p3"))
        val kept = GallerySurvivors.keep(
            cached,
            listed = emptySet(),
            deleted = setOf("p1"),
            tombstoned = { it == "p2_p2.png" }
        )
        assertEquals(listOf("p3"), kept.map { it.promptId })
    }

    @Test
    fun anEntryAlreadyLocalOnlyKeepsItsPlaceAndFields() {
        val cached = listOf(item("p1", localOnly = true))
        val kept = GallerySurvivors.keep(cached, listed = emptySet(), deleted = emptySet(), tombstoned = { false })
        assertEquals(cached, kept)
    }

    @Test
    fun noCachedRecordsKeepsNothing() {
        assertTrue(GallerySurvivors.keep(emptyList(), listed = emptySet(), deleted = emptySet(), tombstoned = { false }).isEmpty())
    }

    @Test
    fun recordsComeBackFromTheFilesTheCacheStillHolds() {
        val id = "0f1e2d3c-4b5a-6978-8a9b-0c1d2e3f4a5b"
        val files = listOf(
            "${id}_out_00001_.png.png",
            "${id}_clip.webm.webm",
            "not_a_prompt_file.png",
            "short.png"
        )
        val rebuilt = GallerySurvivors.rebuilt(files, recorded = emptySet(), deleted = emptySet(), tombstoned = { false })
        assertEquals(2, rebuilt.size)
        val image = rebuilt.first { it.filename == "out_00001_.png" }
        assertEquals(id, image.promptId)
        assertEquals(false, image.isVideo)
        assertTrue(image.localOnly)
        assertTrue(image.cachedCopy)
        assertTrue(rebuilt.first { it.filename == "clip.webm" }.isVideo)
    }

    @Test
    fun rebuildingSkipsWhatIsRecordedDeletedOrTombstonedAlready() {
        val id = "0f1e2d3c-4b5a-6978-8a9b-0c1d2e3f4a5b"
        val files = listOf("${id}_a.png.png", "${id}_b.png.png")
        assertEquals(listOf("b.png"), GallerySurvivors.rebuilt(files, recorded = setOf("${id}_a.png"), deleted = emptySet(), tombstoned = { false }).map { it.filename })
        assertTrue(GallerySurvivors.rebuilt(files, recorded = emptySet(), deleted = setOf(id), tombstoned = { false }).isEmpty())
        assertTrue(GallerySurvivors.rebuilt(files, recorded = emptySet(), deleted = emptySet(), tombstoned = { it == "${id}_a.png" }).none { it.filename == "a.png" })
    }
}
