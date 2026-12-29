package sh.hnet.comfychair.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryTreeTest {

    private fun folder(
        chain: String,
        seriesId: String = "",
        chapterId: String = "",
        seriesName: String = "",
        chapterName: String = "",
        at: Long = 0,
        count: Int = 1
    ) = GallerySequenceFolder(
        chainId = chain, name = chain, at = at, count = count, lastPosition = count,
        seriesId = seriesId, chapterId = chapterId,
        seriesName = seriesName, chapterName = chapterName
    )

    @Test
    fun path_round_trips_through_the_history() {
        val encoded = GalleryTree.encodePath("s1", "c1", "chain1")
        assertEquals(Triple("s1", "c1", "chain1"), GalleryTree.decodePath(encoded))
        assertEquals("", GalleryTree.encodePath("", "", ""))
        assertEquals(Triple("", "", ""), GalleryTree.decodePath(""))
    }

    @Test
    fun a_history_entry_from_before_the_tree_still_opens_that_project() {
        assertEquals(Triple("", "", "chain9"), GalleryTree.decodePath("chain9"))
    }

    @Test
    fun the_first_level_lists_series_and_loose_projects_by_time() {
        val list = listOf(
            folder("solo", at = 300),
            folder("p1", seriesId = "s1", chapterId = "c1", seriesName = "长剧", chapterName = "开端", at = 100, count = 3),
            folder("old", at = 200)
        )
        val rows = GalleryTree.firstLevelOf(list)
        assertEquals(3, rows.size)
        assertTrue(rows[0] is GalleryFirstRow.Project && rows[0].at == 300L)
        assertTrue(rows[1] is GalleryFirstRow.Project && rows[1].at == 200L)
        assertTrue(rows[2] is GalleryFirstRow.Series && rows[2].at == 100L)
    }

    @Test
    fun a_series_counts_its_chapters_projects_and_videos() {
        val list = listOf(
            folder("p1", seriesId = "s1", chapterId = "c1", seriesName = "长剧", chapterName = "开端", at = 100, count = 2),
            folder("p2", seriesId = "s1", chapterId = "c1", seriesName = "长剧", chapterName = "开端", at = 110, count = 3),
            folder("p3", seriesId = "s1", chapterId = "c2", seriesName = "长剧", chapterName = "发展", at = 120, count = 4)
        )
        val series = GalleryTree.seriesOf(list)
        assertEquals(1, series.size)
        assertEquals("长剧", series[0].name)
        assertEquals(2, series[0].chapterCount)
        assertEquals(3, series[0].projectCount)
        assertEquals(9, series[0].videoCount)
        assertEquals(120L, series[0].at)
    }

    @Test
    fun chapters_only_hold_the_projects_of_that_series() {
        val list = listOf(
            folder("p1", seriesId = "s1", chapterId = "c1", seriesName = "甲", chapterName = "开端", at = 100),
            folder("p2", seriesId = "s1", chapterId = "c2", seriesName = "甲", chapterName = "发展", at = 120),
            folder("q1", seriesId = "s2", chapterId = "c1", seriesName = "乙", chapterName = "开端", at = 130),
            folder("solo", at = 140)
        )
        val chapters = GalleryTree.chaptersOf(list, "s1")
        assertEquals(listOf("发展", "开端"), chapters.map { it.name })
        val projects = GalleryTree.projectsOf(list, "s1", "c1")
        assertEquals(listOf("p1"), projects.map { it.chainId })
        assertEquals(listOf("solo"), GalleryTree.looseOf(list).map { it.chainId })
    }

    @Test
    fun an_entry_without_a_chapter_stays_loose() {
        val list = listOf(folder("half", seriesId = "s1", chapterId = "", seriesName = "甲"))
        assertTrue(GalleryTree.seriesOf(list).isEmpty())
        assertEquals(listOf("half"), GalleryTree.looseOf(list).map { it.chainId })
    }
}
