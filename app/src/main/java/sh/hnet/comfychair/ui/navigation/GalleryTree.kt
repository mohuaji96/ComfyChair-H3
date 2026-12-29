package sh.hnet.comfychair.ui.navigation

/**
 * 图库「连拍」栏的分层：剧集 → 章节 → 项目文件夹 → 分段。
 *
 * 这里只做纯数据的分组与路径编码，界面怎么画放在 GalleryScreen 里，单独成文件是为了
 * 不依赖界面就能核对分层对不对。
 */

/** 连拍页里一条链（项目文件夹）的摘要。 */
data class GallerySequenceFolder(
    val chainId: String,
    val name: String,
    val at: Long,
    val count: Int,
    val lastPosition: Int,
    val seriesId: String = "",
    val chapterId: String = "",
    val seriesName: String = "",
    val chapterName: String = ""
) {
    /** 记了剧集和章节的链才进分层；老记录与独立项目在第一层平列。 */
    val grouped: Boolean get() = seriesId.isNotBlank() && chapterId.isNotBlank()
}

/** 第一层/第二层的分组摘要：一部剧集、或一章。 */
data class GallerySequenceGroup(
    val id: String,
    val name: String,
    val at: Long,
    val chapterCount: Int,
    val projectCount: Int,
    val videoCount: Int
)

/** 第一层的一行：剧集，或一个没进剧集的项目文件夹（两者平列，按最新时间倒序）。 */
sealed interface GalleryFirstRow {
    val at: Long

    data class Series(val group: GallerySequenceGroup) : GalleryFirstRow {
        override val at: Long get() = group.at
    }

    data class Project(val folder: GallerySequenceFolder) : GalleryFirstRow {
        override val at: Long get() = folder.at
    }
}

object GalleryTree {

    private const val MARK = "v2|"
    private const val SEP = "|"

    /** 记住停在哪一层：剧集、章节、链。全空就是第一层。 */
    fun encodePath(seriesId: String, chapterId: String, chainId: String): String =
        if (seriesId.isBlank() && chapterId.isBlank() && chainId.isBlank()) ""
        else MARK + listOf(seriesId, chapterId, chainId).joinToString(SEP)

    /** 读回上一步；老记录只存了链号，照旧当成停在那个项目里。 */
    fun decodePath(folder: String): Triple<String, String, String> {
        if (folder.isBlank()) return Triple("", "", "")
        if (!folder.startsWith(MARK)) return Triple("", "", folder)
        val parts = folder.removePrefix(MARK).split(SEP)
        return Triple(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
    }

    /** 第一层：有剧集章节信息的合成剧集卡，其余（独立项目、老链）留在第一层平列。 */
    fun firstLevelOf(folders: List<GallerySequenceFolder>): List<GalleryFirstRow> =
        (seriesOf(folders).map { GalleryFirstRow.Series(it) } +
            looseOf(folders).map { GalleryFirstRow.Project(it) })
            .sortedByDescending { it.at }

    /** 第一层的剧集，按最新一段的时间倒序。 */
    fun seriesOf(folders: List<GallerySequenceFolder>): List<GallerySequenceGroup> =
        folders.filter { it.grouped }
            .groupBy { it.seriesId }
            .map { (seriesId, rows) ->
                GallerySequenceGroup(
                    id = seriesId,
                    name = rows.mapNotNull { it.seriesName.takeIf(String::isNotBlank) }.lastOrNull().orEmpty(),
                    at = rows.maxOf { it.at },
                    chapterCount = rows.map { it.chapterId }.toSet().size,
                    projectCount = rows.size,
                    videoCount = rows.sumOf { it.count }
                )
            }
            .sortedByDescending { it.at }

    /** 一部剧集下面的章节。 */
    fun chaptersOf(folders: List<GallerySequenceFolder>, seriesId: String): List<GallerySequenceGroup> =
        folders.filter { it.grouped && it.seriesId == seriesId }
            .groupBy { it.chapterId }
            .map { (chapterId, rows) ->
                GallerySequenceGroup(
                    id = chapterId,
                    name = rows.mapNotNull { it.chapterName.takeIf(String::isNotBlank) }.lastOrNull().orEmpty(),
                    at = rows.maxOf { it.at },
                    chapterCount = 0,
                    projectCount = rows.size,
                    videoCount = rows.sumOf { it.count }
                )
            }
            .sortedByDescending { it.at }

    /** 一章之下的项目文件夹（也就是一条条链），按最新一段的时间倒序。 */
    fun projectsOf(
        folders: List<GallerySequenceFolder>,
        seriesId: String,
        chapterId: String
    ): List<GallerySequenceFolder> =
        folders.filter { it.grouped && it.seriesId == seriesId && it.chapterId == chapterId }
            .sortedByDescending { it.at }

    /** 第一层平列的项目文件夹：独立项目，以及没有剧集章节信息的老链。 */
    fun looseOf(folders: List<GallerySequenceFolder>): List<GallerySequenceFolder> =
        folders.filter { !it.grouped }.sortedByDescending { it.at }
}
