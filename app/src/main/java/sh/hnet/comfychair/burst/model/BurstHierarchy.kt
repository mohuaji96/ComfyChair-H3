package sh.hnet.comfychair.burst.model

import java.util.UUID

/**
 * 剧集：整部长篇的最外层，管全剧公共素材与默认配置。
 *
 * 只存配置本身，不存分段；真正执行连拍的仍是项目。
 */
data class BurstSeries(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val workflowId: String = "",
    val defaultParams: BurstDefaultParams = BurstDefaultParams(),
    val assets: List<BurstAsset> = emptyList(),
    val publicAssetIds: List<String> = emptyList(),
    val audios: List<BurstAudio> = emptyList(),
    val publicAudioIds: List<String> = emptyList(),
    val loras: List<BurstLoRA> = emptyList(),
    val extras: Map<String, String> = emptyMap(),
    /** 章节顺序就是列表顺序。 */
    val chapters: List<BurstChapter> = emptyList()
)

/**
 * 章节：剧情段落的分组，下面挂若干项目。
 *
 * 每一项配置都可以覆盖剧集：空串 / null 表示跟随剧集，有值表示本章自己定。
 * 素材与音频只追加：本章专属素材排在剧集公共素材之后。
 */
data class BurstChapter(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val workflowId: String = "",
    val defaultParams: BurstDefaultParams? = null,
    val assets: List<BurstAsset> = emptyList(),
    val publicAssetIds: List<String> = emptyList(),
    val audios: List<BurstAudio> = emptyList(),
    val publicAudioIds: List<String> = emptyList(),
    val loras: List<BurstLoRA>? = null,
    val extras: Map<String, String>? = null
)

/**
 * 把 项目 + 章节 + 剧集 合成一份「有效项目」。
 *
 * 提交前、打开编辑器前都走这里：合成出来的就是一份普通项目，后面的编辑器、任务协调器、
 * 分段生成逻辑完全不用知道剧集和章节的存在。
 */
object BurstResolver {

    const val PARAM_DURATION = "duration"
    const val PARAM_STEPS = "steps"
    const val PARAM_ASPECT = "aspect"
    const val PARAM_RESOLUTION = "resolution"

    val ALL_PARAM_FIELDS: Set<String> = setOf(PARAM_DURATION, PARAM_STEPS, PARAM_ASPECT, PARAM_RESOLUTION)

    fun findSeries(series: List<BurstSeries>, id: String): BurstSeries? =
        series.firstOrNull { it.id == id }

    fun findChapter(s: BurstSeries?, id: String): BurstChapter? =
        s?.chapters?.firstOrNull { it.id == id }

    /** 上级（剧集 + 章节）提供的素材与配置；项目继承的那部分以它为准。 */
    data class ParentConfig(
        val workflowId: String,
        val defaultParams: BurstDefaultParams,
        val loras: List<BurstLoRA>,
        val extras: Map<String, String>,
        val assets: List<BurstAsset>,
        val publicAssetIds: List<String>,
        val audios: List<BurstAudio>,
        val publicAudioIds: List<String>
    )

    fun parentOf(series: BurstSeries, chapter: BurstChapter): ParentConfig {
        val chAssetIds = chapter.assets.map { it.id }.toSet()
        val chPublicIds = chapter.publicAssetIds.distinct().filter { it in chAssetIds }
        val useChapterAssets = chPublicIds.isNotEmpty()
        val assets = if (useChapterAssets) chapter.assets else series.assets
        val assetIds = assets.map { it.id }.toSet()
        val publicIds = (if (useChapterAssets) chPublicIds else series.publicAssetIds)
            .distinct()
            .filter { it in assetIds }

        val chAudioIds = chapter.audios.map { it.id }.toSet()
        val chPublicAudioIds = chapter.publicAudioIds.distinct().filter { it in chAudioIds }
        val useChapterAudios = chPublicAudioIds.isNotEmpty()
        val audios = if (useChapterAudios) chapter.audios else series.audios
        val audioIds = audios.map { it.id }.toSet()
        val publicAudioIds = (if (useChapterAudios) chPublicAudioIds else series.publicAudioIds)
            .distinct()
            .filter { it in audioIds }
        return ParentConfig(
            workflowId = chapter.workflowId.ifBlank { series.workflowId },
            defaultParams = chapter.defaultParams ?: series.defaultParams,
            loras = chapter.loras ?: series.loras,
            extras = chapter.extras ?: series.extras,
            assets = assets,
            publicAssetIds = publicIds,
            audios = audios,
            publicAudioIds = publicAudioIds
        )
    }

    /**
     * 合成有效项目。项目不属于任何章节、或剧集/章节已经找不到时，原样返回——
     * 老项目与独立项目的行为一点不变。
     */
    fun resolve(project: BurstProject, series: List<BurstSeries>): BurstProject {
        if (project.chapterId.isBlank() || project.seriesId.isBlank()) return project
        val s = findSeries(series, project.seriesId) ?: return project
        val c = findChapter(s, project.chapterId) ?: return project
        val parent = parentOf(s, c)

        val workflowId = if (project.ownWorkflow) {
            project.workflowId
        } else {
            parent.workflowId.ifBlank { project.workflowId }
        }

        val own = project.ownParamFields
        val p = project.defaultParams
        val base = parent.defaultParams
        val params = p.copy(
            durationSeconds = if (PARAM_DURATION in own) p.durationSeconds else base.durationSeconds,
            steps = if (PARAM_STEPS in own) p.steps else base.steps,
            aspect = if (PARAM_ASPECT in own) p.aspect else base.aspect,
            resolution = if (PARAM_RESOLUTION in own) p.resolution else base.resolution
        )

        val loras = if (project.ownLoras) project.loras else parent.loras
        val extras = if (project.ownExtras) project.extras else parent.extras

        val assets: List<BurstAsset>
        val publicIds: List<String>
        if (project.inheritAssets) {
            assets = (parent.assets + project.assets).distinctBy { it.id }
            val known = assets.map { it.id }.toSet()
            publicIds = (parent.publicAssetIds + project.publicAssetIds).distinct().filter { it in known }
        } else {
            assets = project.assets
            publicIds = project.publicAssetIds
        }

        val audios: List<BurstAudio>
        val publicAudioIds: List<String>
        if (project.inheritAudios) {
            audios = (parent.audios + project.audios).distinctBy { it.id }
            val known = audios.map { it.id }.toSet()
            publicAudioIds = (parent.publicAudioIds + project.publicAudioIds).distinct().filter { it in known }
        } else {
            audios = project.audios
            publicAudioIds = project.publicAudioIds
        }

        return project.copy(
            workflowId = workflowId,
            defaultParams = params,
            loras = loras,
            extras = extras,
            assets = assets,
            publicAssetIds = publicIds,
            audios = audios,
            publicAudioIds = publicAudioIds
        )
    }

    /** 把有效配置固定成项目自己的：解除组织关系时用，保证解除前后生成效果不变。 */
    fun materialize(project: BurstProject, series: List<BurstSeries>): BurstProject {
        val effective = resolve(project, series)
        return effective.copy(
            seriesId = "",
            chapterId = "",
            chapterOrder = 0,
            manualStartNumber = null,
            ownWorkflow = true,
            ownParamFields = ALL_PARAM_FIELDS,
            ownLoras = true,
            ownExtras = true,
            inheritAssets = false,
            inheritAudios = false
        )
    }

    /** 老项目是不是还没把继承的配置与素材固定到自己名下。 */
    fun needsOwnSnapshot(project: BurstProject): Boolean =
        project.chapterId.isNotBlank() &&
            project.seriesId.isNotBlank() &&
            (
                !project.ownWorkflow ||
                    project.ownParamFields != ALL_PARAM_FIELDS ||
                    !project.ownLoras ||
                    !project.ownExtras ||
                    project.inheritAssets ||
                    project.inheritAudios
                )

    /**
     * 把老项目当前生效的配置与素材原样固定到自己名下，保留所属剧集/章节与段号信息。
     * 固定之后项目完全独立，再不受上级改动影响。
     */
    fun snapshotCurrent(project: BurstProject, series: List<BurstSeries>): BurstProject {
        if (!needsOwnSnapshot(project)) return project
        val effective = resolve(project, series)
        return ownEverything(effective)
    }

    /**
     * 用所属剧集/章节当前的模板覆盖本项目的配置与公共素材，并保持项目完全独立。
     * 已有分段单独引用的旧图/旧音频保留在素材库里，避免出现孤儿引用。
     */
    fun applyParentTemplate(project: BurstProject, series: List<BurstSeries>): BurstProject {
        if (project.chapterId.isBlank() || project.seriesId.isBlank()) return project
        val s = findSeries(series, project.seriesId) ?: return project
        val c = findChapter(s, project.chapterId) ?: return project
        val parent = parentOf(s, c)

        val keptAssetIds = project.segments.flatMap { seg ->
            buildList {
                addAll(seg.ownAssetIds)
                addAll(seg.referencedAssetIds)
                seg.manualVideoUri?.let { add(it) }
            }
        }.toSet()
        val keptAssets = project.assets.filter { it.id in keptAssetIds }
        val assets = (parent.assets + keptAssets).distinctBy { it.id }

        val keptAudioIds = project.segments.flatMap { it.ownAudioIds }.toSet()
        val keptAudios = project.audios.filter { it.id in keptAudioIds }
        val audios = (parent.audios + keptAudios).distinctBy { it.id }

        return ownEverything(
            project.copy(
                workflowId = parent.workflowId.ifBlank { project.workflowId },
                defaultParams = parent.defaultParams,
                loras = parent.loras,
                extras = parent.extras,
                assets = assets,
                publicAssetIds = parent.publicAssetIds,
                audios = audios,
                publicAudioIds = parent.publicAudioIds
            )
        )
    }

    /** 恢复跟随上级：所有配置重新交给章节 → 剧集。 */
    fun followParent(project: BurstProject): BurstProject = project.copy(
        ownWorkflow = false,
        ownParamFields = emptySet(),
        ownLoras = false,
        ownExtras = false,
        inheritAssets = true,
        inheritAudios = true
    )

    /** 新章节里的项目默认全部跟随上级。 */
    fun inheritingDefaults(project: BurstProject): BurstProject = project.copy(
        ownWorkflow = false,
        ownParamFields = emptySet(),
        ownLoras = false,
        ownExtras = false,
        inheritAssets = true,
        inheritAudios = true
    )

    /** 老项目迁入章节：原有配置与素材全部算项目自己的覆盖，不自动吃上级素材。 */
    fun ownEverything(project: BurstProject): BurstProject = project.copy(
        ownWorkflow = true,
        ownParamFields = ALL_PARAM_FIELDS,
        ownLoras = true,
        ownExtras = true,
        inheritAssets = false,
        inheritAudios = false
    )
}

/**
 * 段号规则。
 *
 * - 一章之内项目按顺序连续编号，第一章第一段是 001；
 * - 已提交过的分段（任务快照里记下了当时段号）永久冻结，后续改动不重编；
 * - 未提交的项目自动顺延，遇到冻结号绕开；
 * - 冻结项目末尾追加的新段紧跟在它自己最后一个冻结号后面，若撞上别的项目已冻结的号，
 *   直接报冲突（由调用方拦截），不悄悄挪号；
 * - 手动起始段号撞上别的项目同样报冲突。
 */
object BurstNumbering {

    data class Assigned(
        val projectId: String,
        /** 分段 id → 段号。 */
        val numbers: Map<String, Int>,
        val frozen: Set<String>
    )

    data class Conflict(
        val projectId: String,
        val projectName: String,
        val segmentNumber: Int
    )

    data class Result(
        val assigned: List<Assigned>,
        val conflicts: List<Conflict>
    ) {
        fun numbersFor(projectId: String): Map<String, Int> =
            assigned.firstOrNull { it.projectId == projectId }?.numbers ?: emptyMap()

        fun startOf(projectId: String): Int =
            assigned.firstOrNull { it.projectId == projectId }?.numbers?.values?.minOrNull() ?: 1

        fun endOf(projectId: String): Int =
            assigned.firstOrNull { it.projectId == projectId }?.numbers?.values?.maxOrNull() ?: 0
    }

    /** 三位数显示：001、002……超过 999 正常显示 1000。 */
    fun format(number: Int): String = number.toString().padStart(3, '0')

    /** 段号标签：001–020；空项目返回空串。 */
    fun rangeLabel(start: Int, end: Int): String =
        if (end < start) "" else "${format(start)}–${format(end)}"

    /**
     * 从任务快照里读出每个分段被冻结的段号。
     *
     * 快照按提交时间排序，后提交的覆盖先提交的：同一段重新提交后，以最后一次提交的号为准。
     * 老记录没有起始号字段，按 1 起算。
     */
    fun frozenNumbers(snapshots: List<BurstTaskSnapshot>): Map<String, Int> {
        val map = linkedMapOf<String, Int>()
        snapshots.sortedBy { it.submittedAt }.forEach { task ->
            val start = task.segmentStartNumber.coerceAtLeast(1)
            task.segments.forEachIndexed { idx, seg ->
                if (seg.id.isNotBlank()) map[seg.id] = start + idx
            }
        }
        return map
    }

    /** 一章内所有项目一起编号。 */
    fun numberChapter(projects: List<BurstProject>, frozen: Map<String, Int>): Result {
        // 全章冻结号占用表：段号 → 分段 id
        val frozenOwner = mutableMapOf<Int, String>()
        projects.forEach { p ->
            p.segments.forEach { seg ->
                frozen[seg.id]?.let { frozenOwner[it] = seg.id }
            }
        }

        val assigned = mutableListOf<Assigned>()
        val numberOwners = mutableMapOf<Int, MutableList<Pair<String, String>>>() // number -> [(projectId, segmentId)]
        var cursor = 1

        projects.forEach { p ->
            val numbers = linkedMapOf<String, Int>()
            val frozenInProject = mutableSetOf<String>()
            var maxFrozen = 0
            p.segments.forEach { seg ->
                val f = frozen[seg.id]
                if (f != null) {
                    numbers[seg.id] = f
                    frozenInProject.add(seg.id)
                    if (f > maxFrozen) maxFrozen = f
                }
            }

            val hasFrozen = frozenInProject.isNotEmpty()
            if (hasFrozen) {
                // 已提交项目：冻结段不动，新增段紧跟在最后一个冻结号后面连续排。
                var next = maxFrozen + 1
                p.segments.forEach { seg ->
                    if (seg.id !in numbers) {
                        numbers[seg.id] = next
                        next++
                    }
                }
            } else {
                // 未提交项目：从手动起始号或当前游标开始，遇到已冻结的号自动绕开。
                var next = p.manualStartNumber?.takeIf { it >= 1 } ?: cursor
                val manual = p.manualStartNumber?.takeIf { it >= 1 } != null
                p.segments.forEach { seg ->
                    if (!manual) {
                        while (frozenOwner.containsKey(next)) next++
                    }
                    numbers[seg.id] = next
                    next++
                }
            }

            numbers.forEach { (segId, n) ->
                numberOwners.getOrPut(n) { mutableListOf() }.add(p.id to segId)
            }
            val maxAll = numbers.values.maxOrNull() ?: 0
            if (maxAll >= cursor) cursor = maxAll + 1
            assigned += Assigned(p.id, numbers, frozenInProject)
        }

        val conflicts = mutableListOf<Conflict>()
        numberOwners.forEach { (n, owners) ->
            if (owners.size > 1) {
                owners.forEach { (projectId, _) ->
                    val p = projects.firstOrNull { it.id == projectId }
                    conflicts += Conflict(projectId, p?.name.orEmpty(), n)
                }
            }
        }
        return Result(assigned, conflicts.distinctBy { it.projectId to it.segmentNumber })
    }

    /** 项目排在章节末尾时的顺序值。 */
    fun nextOrder(projects: List<BurstProject>, chapterId: String): Int =
        projects.filter { it.chapterId == chapterId }.maxOfOrNull { it.chapterOrder }?.plus(1) ?: 1
}

/**
 * 多层级进度统计。
 *
 * 完成以「这一段有没有成功结果」为准：同一段多次重生成只算一段；后来重生成失败，
 * 只要原来的成功结果还在，这一段仍计入已完成。任务自身的最新状态由任务列表单独显示。
 */
object BurstProgress {

    data class Count(val completed: Int, val total: Int)

    /** 所有任务里成功过的分段 id：状态完成算全部，否则算到当前段之前。 */
    fun completedSegmentIds(tasks: List<BurstTaskSnapshot>): Set<String> {
        val done = mutableSetOf<String>()
        tasks.forEach { task ->
            val segs = task.segments
            if (segs.isEmpty()) return@forEach
            val count = if (task.status in setOf("completed", "done")) {
                segs.size
            } else {
                (task.currentSegment - 1).coerceIn(0, segs.size)
            }
            for (i in 0 until count) {
                if (segs[i].id.isNotBlank()) done.add(segs[i].id)
            }
        }
        return done
    }

    /** 完成百分比：四舍五入取整；还没有分段时算 0。 */
    fun percent(count: Count): Int =
        if (count.total > 0) (count.completed * 100 + count.total / 2) / count.total else 0

    fun projectCount(project: BurstProject, doneIds: Set<String>): Count =
        Count(project.segments.count { it.id in doneIds }, project.segments.size)

    fun chapterCount(projects: List<BurstProject>, doneIds: Set<String>): Count {
        var completed = 0
        var total = 0
        projects.forEach { p ->
            val c = projectCount(p, doneIds)
            completed += c.completed
            total += c.total
        }
        return Count(completed, total)
    }

    fun seriesCount(series: BurstSeries, projects: List<BurstProject>, doneIds: Set<String>): Count {
        val chapterIds = series.chapters.map { it.id }.toSet()
        return chapterCount(projects.filter { it.seriesId == series.id && it.chapterId in chapterIds }, doneIds)
    }
}
