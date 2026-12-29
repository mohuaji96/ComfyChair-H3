package sh.hnet.comfychair.burst.model

/**
 * 剧集 / 章节配置页与编辑器之间的折算。
 *
 * 配置页直接复用项目编辑器：把剧集或章节的配置摊成一份没有分段的「项目」，在编辑器里改完
 * 再折回剧集或章节。这样字段、顺序、参数面板与工作流选择都只有一份实现，不另养一套界面。
 */
object BurstGroupConfig {

    /** 剧集摊成编辑器认识的形态：全部配置都是剧集自己的。 */
    fun projectOf(series: BurstSeries): BurstProject = BurstProject(
        id = "series:${series.id}",
        name = series.name,
        workflowId = series.workflowId,
        defaultParams = series.defaultParams,
        assets = series.assets,
        publicAssetIds = series.publicAssetIds.filter { id -> series.assets.any { it.id == id } },
        audios = series.audios,
        publicAudioIds = series.publicAudioIds.filter { id -> series.audios.any { it.id == id } },
        loras = series.loras,
        extras = series.extras
    )

    /** 编辑器里改完的剧集配置折回剧集本身；名字与章节列表不在这里改。 */
    fun applyToSeries(series: BurstSeries, project: BurstProject): BurstSeries {
        val assetIds = project.assets.map { it.id }.toSet()
        val audioIds = project.audios.map { it.id }.toSet()
        return series.copy(
            workflowId = project.workflowId,
            defaultParams = project.defaultParams,
            assets = project.assets,
            publicAssetIds = project.publicAssetIds.filter { it in assetIds }.distinct(),
            audios = project.audios,
            publicAudioIds = project.publicAudioIds.filter { it in audioIds }.distinct(),
            loras = project.loras,
            extras = project.extras,
            updatedAt = System.currentTimeMillis()
        )
    }

    /** 章节完全跟随剧集：四项可覆盖配置都是空的。素材与音频只追加，不参与这个判断。 */
    fun isFollowingSeries(chapter: BurstChapter): Boolean =
        chapter.workflowId.isBlank() &&
            chapter.defaultParams == null &&
            chapter.loras == null &&
            chapter.extras == null

    /** 章节摊成编辑器形态：覆盖过的用本章自己的值，没覆盖的取剧集的有效值。 */
    fun projectOf(series: BurstSeries, chapter: BurstChapter): BurstProject {
        val parent = BurstResolver.parentOf(series, chapter)
        return BurstProject(
            id = "chapter:${chapter.id}",
            name = chapter.name,
            workflowId = parent.workflowId,
            defaultParams = parent.defaultParams,
            assets = chapter.assets,
            publicAssetIds = chapter.publicAssetIds.filter { id -> chapter.assets.any { it.id == id } },
            audios = chapter.audios,
            publicAudioIds = chapter.publicAudioIds.filter { id -> chapter.audios.any { it.id == id } },
            loras = parent.loras,
            extras = parent.extras
        )
    }

    /**
     * 章节跟着剧集时编辑器里看到的形态：四项配置照抄剧集，素材与音频仍是本章可追加的那一份。
     */
    fun followingProjectOf(series: BurstSeries, chapter: BurstChapter): BurstProject {
        val base = projectOf(series)
        return base.copy(
            id = "chapter:${chapter.id}",
            name = chapter.name,
            assets = chapter.assets,
            publicAssetIds = chapter.publicAssetIds.filter { id -> chapter.assets.any { it.id == id } },
            audios = chapter.audios,
            publicAudioIds = chapter.publicAudioIds.filter { id -> chapter.audios.any { it.id == id } }
        )
    }

    /** 章节单独配置：编辑器里的值全部写回本章，成为本章的覆盖。 */
    fun applyToChapter(chapter: BurstChapter, project: BurstProject): BurstChapter {
        val assetIds = project.assets.map { it.id }.toSet()
        val audioIds = project.audios.map { it.id }.toSet()
        return chapter.copy(
            workflowId = project.workflowId,
            defaultParams = project.defaultParams,
            loras = project.loras,
            extras = project.extras,
            assets = project.assets,
            publicAssetIds = project.publicAssetIds.filter { it in assetIds }.distinct(),
            audios = project.audios,
            publicAudioIds = project.publicAudioIds.filter { it in audioIds }.distinct()
        )
    }

    /** 章节跟着剧集时只允许改素材与音频，四项配置保持「跟随」。 */
    fun applyAssetsToChapter(chapter: BurstChapter, project: BurstProject): BurstChapter {
        val assetIds = project.assets.map { it.id }.toSet()
        val audioIds = project.audios.map { it.id }.toSet()
        return chapter.copy(
            assets = project.assets,
            publicAssetIds = project.publicAssetIds.filter { it in assetIds }.distinct(),
            audios = project.audios,
            publicAudioIds = project.publicAudioIds.filter { it in audioIds }.distinct()
        )
    }

    /** 关掉「跟随剧集配置」：先把剧集当前的有效值抄成本章自己的，界面不会跳变。 */
    fun unfollow(series: BurstSeries, chapter: BurstChapter): BurstChapter {
        val parent = BurstResolver.parentOf(series, chapter)
        return chapter.copy(
            workflowId = parent.workflowId,
            defaultParams = parent.defaultParams,
            loras = parent.loras,
            extras = parent.extras
        )
    }

    /** 重新开启「跟随剧集配置」：四项覆盖清空，素材与音频保留。 */
    fun follow(chapter: BurstChapter): BurstChapter = chapter.copy(
        workflowId = "",
        defaultParams = null,
        loras = null,
        extras = null
    )
}
