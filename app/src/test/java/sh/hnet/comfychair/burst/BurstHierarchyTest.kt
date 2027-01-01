package sh.hnet.comfychair.burst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstChapter
import sh.hnet.comfychair.burst.model.BurstChainPlan
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstLoRA
import sh.hnet.comfychair.burst.model.BurstNumbering
import sh.hnet.comfychair.burst.model.BurstProgress
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstResolver
import sh.hnet.comfychair.burst.model.BurstSegment
import sh.hnet.comfychair.burst.model.BurstSeries
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.model.ContinuationMode
import sh.hnet.comfychair.burst.storage.BurstProjectJson
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstSeriesJson
import sh.hnet.comfychair.burst.storage.BurstSeriesStore
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import sh.hnet.comfychair.storage.BurstRestoreRules
import java.io.File

class BurstHierarchyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun asset(id: String) = BurstAsset(id = id, localUri = "/tmp/$id.png", fileName = "$id.png")

    private fun seg(id: String, mode: ContinuationMode = ContinuationMode.NO_TAIL) =
        BurstSegment(id = id, continuationMode = mode)

    private fun project(
        id: String,
        vararg segments: BurstSegment,
        order: Int = 1
    ) = BurstProject(
        id = id,
        name = id,
        chapterOrder = order,
        segments = segments.toList()
    )

    private fun snapshot(
        id: String,
        projectId: String,
        segments: List<BurstSegment>,
        start: Int,
        status: String = "completed",
        current: Int = segments.size,
        submittedAt: Long = 1L
    ) = BurstTaskSnapshot(
        id = id,
        name = id,
        projectId = projectId,
        submittedAt = submittedAt,
        status = status,
        currentSegment = current,
        segments = segments,
        segmentStartNumber = start
    )

    // ---- 配置继承 ----------------------------------------------------------------

    @Test
    fun `project inherits series and chapter config with per-field override`() {
        val sAsset = asset("s1")
        val cAsset = asset("c1")
        val pAsset = asset("p1")
        val chapter = BurstChapter(
            id = "ch1",
            name = "第一章",
            assets = listOf(cAsset),
            publicAssetIds = listOf("c1")
        )
        val series = BurstSeries(
            id = "se1",
            name = "剧集",
            workflowId = "wf-series",
            defaultParams = BurstDefaultParams(durationSeconds = 12, steps = 30, aspect = "9:16", resolution = "0.6 MP"),
            assets = listOf(sAsset),
            publicAssetIds = listOf("s1"),
            loras = listOf(BurstLoRA(id = "l1", modelName = "series.safetensors", weight = 0.7f)),
            extras = mapOf("k" to "v"),
            chapters = listOf(chapter)
        )
        val project = BurstProject(
            id = "p1",
            name = "项目",
            seriesId = "se1",
            chapterId = "ch1",
            workflowId = "wf-old",
            defaultParams = BurstDefaultParams(durationSeconds = 8, steps = 9, aspect = "1:1", resolution = "0.2 MP"),
            assets = listOf(pAsset),
            publicAssetIds = listOf("p1"),
            loras = emptyList(),
            extras = emptyMap(),
            ownWorkflow = false,
            ownParamFields = setOf(BurstResolver.PARAM_STEPS),
            ownLoras = false,
            ownExtras = false,
            inheritAssets = true
        )
        val resolved = BurstResolver.resolve(project, listOf(series))
        assertEquals("wf-series", resolved.workflowId)
        assertEquals(12, resolved.defaultParams.durationSeconds)
        assertEquals(9, resolved.defaultParams.steps)
        assertEquals("9:16", resolved.defaultParams.aspect)
        assertEquals("0.6 MP", resolved.defaultParams.resolution)
        assertEquals("series.safetensors", resolved.loras.single().modelName)
        assertEquals(mapOf("k" to "v"), resolved.extras)
        assertEquals(listOf("c1", "p1"), resolved.assets.map { it.id })
        assertEquals(listOf("c1", "p1"), resolved.publicAssetIds)
    }

    @Test
    fun `chapter assets replace series assets when present and fall back when empty`() {
        val (projectStore, seriesStore, _) = newStores()
        val sa = asset("sa")
        val ca = asset("ca")
        val sAudio = sh.hnet.comfychair.burst.model.BurstAudio(id = "sau", localUri = "/tmp/sau.mp3", fileName = "sau.mp3")
        val cAudio = sh.hnet.comfychair.burst.model.BurstAudio(id = "cau", localUri = "/tmp/cau.mp3", fileName = "cau.mp3")
        val series = seriesStore.createSeries("长篇", workflowId = "wf-s")
        seriesStore.updateSeries(series.id) {
            it.copy(
                assets = listOf(sa),
                publicAssetIds = listOf("sa"),
                audios = listOf(sAudio),
                publicAudioIds = listOf("sau")
            )
        }
        val chWithAssets = seriesStore.addChapter(series.id, "有素材章")!!
        val chEmpty = seriesStore.addChapter(series.id, "空素材章")!!
        seriesStore.updateChapter(series.id, chWithAssets.id) {
            it.copy(
                assets = listOf(ca),
                publicAssetIds = listOf("ca"),
                audios = listOf(cAudio),
                publicAudioIds = listOf("cau")
            )
        }

        // 章节有图/音频：只抄章节的，不叠加剧集的
        val p1 = projectStore.createProjectInChapter(series.id, chWithAssets.id, name = "项目1")
        assertEquals(listOf("ca"), p1.assets.map { it.id })
        assertEquals(listOf("ca"), p1.publicAssetIds)
        assertEquals(listOf("cau"), p1.audios.map { it.id })
        assertEquals(listOf("cau"), p1.publicAudioIds)

        // 章节没有图/音频：向上抄剧集的
        val p2 = projectStore.createProjectInChapter(series.id, chEmpty.id, name = "项目2")
        assertEquals(listOf("sa"), p2.assets.map { it.id })
        assertEquals(listOf("sa"), p2.publicAssetIds)
        assertEquals(listOf("sau"), p2.audios.map { it.id })
        assertEquals(listOf("sau"), p2.publicAudioIds)
    }

    @Test
    fun `standalone project is returned untouched`() {
        val p = BurstProject(
            id = "p",
            name = "独立",
            workflowId = "wf",
            defaultParams = BurstDefaultParams(durationSeconds = 7),
            assets = listOf(asset("a")),
            publicAssetIds = listOf("a")
        )
        assertEquals(p, BurstResolver.resolve(p, listOf(BurstSeries(id = "s", name = "s"))))
    }

    @Test
    fun `override changes only the edited field`() {
        val chapter = BurstChapter(
            id = "c",
            defaultParams = BurstDefaultParams(durationSeconds = 15, steps = 25, aspect = "4:3", resolution = "0.8 MP")
        )
        val series = BurstSeries(id = "s", workflowId = "wf", chapters = listOf(chapter))
        val p = BurstProject(
            id = "p",
            name = "p",
            seriesId = "s",
            chapterId = "c",
            ownWorkflow = false,
            ownLoras = false,
            ownExtras = false,
            ownParamFields = setOf(BurstResolver.PARAM_DURATION),
            defaultParams = BurstDefaultParams(durationSeconds = 6, steps = 1, aspect = "1:1", resolution = "0.1 MP")
        )
        val r = BurstResolver.resolve(p, listOf(series))
        assertEquals(6, r.defaultParams.durationSeconds)
        assertEquals(25, r.defaultParams.steps)
        assertEquals("4:3", r.defaultParams.aspect)
        assertEquals("0.8 MP", r.defaultParams.resolution)
    }

    @Test
    fun `materialize freezes effective config when detaching`() {
        val sAsset = asset("s1")
        val chapter = BurstChapter(id = "c", name = "章", assets = listOf(asset("c1")), publicAssetIds = listOf("c1"))
        val series = BurstSeries(
            id = "s",
            name = "剧",
            workflowId = "wf-s",
            assets = listOf(sAsset),
            publicAssetIds = listOf("s1"),
            defaultParams = BurstDefaultParams(durationSeconds = 14),
            chapters = listOf(chapter)
        )
        val p = BurstProject(
            id = "p",
            name = "p",
            seriesId = "s",
            chapterId = "c",
            ownWorkflow = false,
            ownParamFields = emptySet(),
            ownLoras = false,
            ownExtras = false,
            inheritAssets = true,
            inheritAudios = true,
            defaultParams = BurstDefaultParams(durationSeconds = 3)
        )
        val detached = BurstResolver.materialize(p, listOf(series))
        assertEquals("", detached.seriesId)
        assertEquals("", detached.chapterId)
        assertEquals("wf-s", detached.workflowId)
        assertEquals(14, detached.defaultParams.durationSeconds)
        assertEquals(listOf("c1"), detached.assets.map { it.id })
        assertEquals(listOf("c1"), detached.publicAssetIds)
        assertTrue(detached.ownWorkflow)
        assertEquals(BurstResolver.ALL_PARAM_FIELDS, detached.ownParamFields)
        assertFalse(detached.inheritAssets)
        // 再合成一次不再吃上级（已经不属于任何章节）
        assertEquals(detached, BurstResolver.resolve(detached, listOf(series)))
    }

    // ---- 段号 --------------------------------------------------------------------

    @Test
    fun `chapter numbering continues across projects and formats with three digits`() {
        val a = project("a", seg("a1"), seg("a2"), order = 1)
        val b = project("b", seg("b1"), seg("b2"), seg("b3"), order = 2)
        val result = BurstNumbering.numberChapter(listOf(a, b), emptyMap())
        assertTrue(result.conflicts.isEmpty())
        assertEquals(listOf(1, 2), a.segments.map { result.numbersFor("a")[it.id] })
        assertEquals(listOf(3, 4, 5), b.segments.map { result.numbersFor("b")[it.id] })
        assertEquals("001", BurstNumbering.format(1))
        assertEquals("1000", BurstNumbering.format(1000))
        assertEquals("001–002", BurstNumbering.rangeLabel(1, 2))
    }

    @Test
    fun `manual start is honoured and overlapping manual start is reported`() {
        val a = project("a", seg("a1"), seg("a2"), order = 1)
        val b = project("b", seg("b1"), seg("b2"), order = 2).copy(manualStartNumber = 10)
        val ok = BurstNumbering.numberChapter(listOf(a, b), emptyMap())
        assertTrue(ok.conflicts.isEmpty())
        assertEquals(listOf(10, 11), b.segments.map { ok.numbersFor("b")[it.id] })

        val bad = b.copy(manualStartNumber = 2)
        val conflict = BurstNumbering.numberChapter(listOf(a, bad), emptyMap())
        assertTrue(conflict.conflicts.isNotEmpty())
        assertEquals(2, conflict.conflicts.first().segmentNumber)
    }

    @Test
    fun `frozen submitted numbers stay put and unsubmitted projects shift after them`() {
        val a = project("a", seg("a1"), seg("a2"), order = 1)
        val b = project("b", seg("b1"), seg("b2"), order = 2)
        val frozen = BurstNumbering.frozenNumbers(
            listOf(snapshot("t1", "a", a.segments, start = 1))
        )
        val result = BurstNumbering.numberChapter(listOf(a, b), frozen)
        assertTrue(result.conflicts.isEmpty())
        assertEquals(listOf(1, 2), a.segments.map { result.numbersFor("a")[it.id] })
        assertEquals(listOf(3, 4), b.segments.map { result.numbersFor("b")[it.id] })
    }

    @Test
    fun `appending a segment to a submitted project is blocked when it hits a later frozen project`() {
        val aSegs = listOf(seg("a1"), seg("a2"))
        val bSegs = listOf(seg("b1"), seg("b2"))
        val a = project("a", *aSegs.toTypedArray(), order = 1).copy(segments = aSegs + seg("a3"))
        val b = project("b", *bSegs.toTypedArray(), order = 2)
        val frozen = BurstNumbering.frozenNumbers(
            listOf(
                snapshot("t1", "a", aSegs, start = 1),
                snapshot("t2", "b", bSegs, start = 3)
            )
        )
        val result = BurstNumbering.numberChapter(listOf(a, b), frozen)
        // a3 接在 002 后面拿到 003，撞上 b 已冻结的 003
        assertTrue(result.conflicts.any { it.projectId == "a" && it.segmentNumber == 3 })
        assertTrue(result.conflicts.any { it.projectId == "b" && it.segmentNumber == 3 })
    }

    @Test
    fun `deleting a frozen segment leaves its gap and new segments continue after the frozen tail`() {
        val original = listOf(seg("s1"), seg("s2"), seg("s3"))
        val remaining = listOf(original[0], original[2], seg("s4"))
        val p = project("a", *remaining.toTypedArray())
        val frozen = BurstNumbering.frozenNumbers(listOf(snapshot("t", "a", original, start = 1)))
        val result = BurstNumbering.numberChapter(listOf(p), frozen)
        assertTrue(result.conflicts.isEmpty())
        assertEquals(listOf(1, 3, 4), remaining.map { result.numbersFor("a")[it.id] })
    }

    // ---- 进度 --------------------------------------------------------------------

    @Test
    fun `progress counts each segment once and keeps earlier success after a later failure`() {
        val segs = listOf(seg("s1"), seg("s2"), seg("s3"), seg("s4"))
        val p = project("a", *segs.toTypedArray())
        val okTask = snapshot("t1", "a", segs, start = 1, status = "completed")
        val failTask = snapshot("t2", "a", segs, start = 1, status = "failed", current = 3)
        val done = BurstProgress.completedSegmentIds(listOf(okTask, failTask))
        assertEquals(setOf("s1", "s2", "s3", "s4"), done)

        // 同一段重新生成多次仍只算一段；后来失败的任务不会抹掉之前的成功
        val onlyFail = snapshot("t3", "a", segs, start = 1, status = "failed", current = 2)
        val mixed = BurstProgress.completedSegmentIds(listOf(okTask.copy(status = "completed"), onlyFail))
        val count = BurstProgress.projectCount(p, mixed)
        assertEquals(4, count.completed)
        assertEquals(4, count.total)

        val partial = BurstProgress.projectCount(p, BurstProgress.completedSegmentIds(listOf(onlyFail)))
        assertEquals(1, partial.completed)
        assertEquals(4, partial.total)
    }

    @Test
    fun `chapter and series progress aggregate existing segments only`() {
        val ch1 = BurstChapter(id = "c1", name = "一")
        val ch2 = BurstChapter(id = "c2", name = "二")
        val series = BurstSeries(id = "s", name = "剧", chapters = listOf(ch1, ch2))
        val p1 = project("p1", seg("a1"), seg("a2"), order = 1).copy(seriesId = "s", chapterId = "c1")
        val p2 = project("p2", seg("b1"), order = 1).copy(seriesId = "s", chapterId = "c2")
        val standalone = project("p3", seg("x1"))
        val done = setOf("a1", "b1", "x1")
        assertEquals(BurstProgress.Count(1, 2), BurstProgress.chapterCount(listOf(p1), done))
        assertEquals(BurstProgress.Count(1, 1), BurstProgress.chapterCount(listOf(p2), done))
        // 独立项目不计入剧集
        assertEquals(BurstProgress.Count(2, 3), BurstProgress.seriesCount(series, listOf(p1, p2, standalone), done))
    }

    // ---- 持久化 ------------------------------------------------------------------

    @Test
    fun `project hierarchy fields and snapshot start number survive json roundtrip`() {
        val p = BurstProject(
            id = "p1",
            name = "项目",
            seriesId = "s1",
            chapterId = "c1",
            chapterOrder = 3,
            manualStartNumber = 21,
            ownWorkflow = false,
            ownParamFields = setOf(BurstResolver.PARAM_STEPS),
            ownLoras = false,
            ownExtras = false,
            inheritAssets = true,
            inheritAudios = true,
            segments = listOf(seg("a1"))
        )
        val parsed = BurstProjectJson.parseProject(BurstProjectJson.serializeProject(p))
        assertEquals("s1", parsed.seriesId)
        assertEquals("c1", parsed.chapterId)
        assertEquals(3, parsed.chapterOrder)
        assertEquals(21, parsed.manualStartNumber)
        assertFalse(parsed.ownWorkflow)
        assertEquals(setOf(BurstResolver.PARAM_STEPS), parsed.ownParamFields)
        assertFalse(parsed.ownLoras)
        assertFalse(parsed.ownExtras)
        assertTrue(parsed.inheritAssets)
        assertTrue(parsed.inheritAudios)

        val task = snapshot("t1", "p1", p.segments, start = 21)
        val parsedTask = BurstProjectJson.parseSnapshot(BurstProjectJson.serializeSnapshot(task))
        assertEquals(21, parsedTask.segmentStartNumber)
        // 老记录没有字段时按 1 起算
        val legacy = BurstProjectJson.parseSnapshot("{\"id\":\"old\",\"name\":\"old\"}")
        assertEquals(1, legacy.segmentStartNumber)
    }

    @Test
    fun `series and chapters survive json roundtrip`() {
        val chapter = BurstChapter(
            id = "c1",
            name = "第一章",
            workflowId = "wf-c",
            defaultParams = BurstDefaultParams(durationSeconds = 9),
            assets = listOf(asset("ca")),
            publicAssetIds = listOf("ca"),
            loras = listOf(BurstLoRA(id = "l", modelName = "m", weight = 0.5f))
        )
        val series = BurstSeries(
            id = "s1",
            name = "长篇",
            workflowId = "wf-s",
            assets = listOf(asset("sa")),
            publicAssetIds = listOf("sa"),
            chapters = listOf(chapter)
        )
        val parsed = BurstSeriesJson.parseAll(BurstSeriesJson.serializeAll(listOf(series)))
        assertEquals(1, parsed.size)
        val s = parsed[0]
        assertEquals("长篇", s.name)
        assertEquals("wf-s", s.workflowId)
        assertEquals(listOf("sa"), s.publicAssetIds)
        val c = s.chapters.single()
        assertEquals("第一章", c.name)
        assertEquals("wf-c", c.workflowId)
        assertEquals(9, c.defaultParams?.durationSeconds)
        assertEquals(listOf("ca"), c.publicAssetIds)
        assertEquals("m", c.loras?.single()?.modelName)
    }

    // ---- 跨项目尾帧 --------------------------------------------------------------

    @Test
    fun `first segment takes an external tail image only when one is provided`() {
        val s = seg("a", ContinuationMode.AUTO_TAIL)
        val withTail = BurstChainPlan.referencePlan(
            segment = s,
            index = 0,
            publicNames = listOf("p1", "p2"),
            ownNames = emptyList(),
            limit = 4,
            externalTailName = "tail.png"
        )
        assertEquals(listOf("p1", "p2", "tail.png"), withTail.names)
        val withoutTail = BurstChainPlan.referencePlan(
            segment = s,
            index = 0,
            publicNames = listOf("p1", "p2"),
            ownNames = emptyList(),
            limit = 4
        )
        assertEquals(listOf("p1", "p2"), withoutTail.names)
    }

    // ---- 存储层：归属、迁入、解除、冲突 --------------------------------------------

    private fun newStores(): Triple<BurstProjectStore, BurstSeriesStore, BurstTaskStore> {
        val root = tempFolder.newFolder()
        val projectStore = BurstProjectStore(java.io.File(root, "burst_projects"))
        val seriesStore = BurstSeriesStore(java.io.File(root, "burst_series"))
        val taskStore = BurstTaskStore(java.io.File(root, "burst_tasks"))
        return Triple(projectStore, seriesStore, taskStore)
    }

    @Test
    fun `project created in chapter snapshots parent template and joins chapter end`() {
        val (projectStore, seriesStore, _) = newStores()
        val series = seriesStore.createSeries("长篇", workflowId = "wf-s")
        val sa = asset("sa")
        seriesStore.updateSeries(series.id) {
            it.copy(assets = listOf(sa), publicAssetIds = listOf("sa"))
        }
        val chapter = seriesStore.addChapter(series.id, "第一章")!!
        val p = projectStore.createProjectInChapter(series.id, chapter.id, name = "项目A")
        assertTrue(p.ownWorkflow)
        assertEquals(BurstResolver.ALL_PARAM_FIELDS, p.ownParamFields)
        assertTrue(p.ownLoras)
        assertTrue(p.ownExtras)
        assertFalse(p.inheritAssets)
        assertFalse(p.inheritAudios)
        assertEquals(1, p.chapterOrder)
        assertEquals("wf-s", p.workflowId)
        assertEquals(listOf("sa"), p.assets.map { it.id })
        assertEquals(listOf("sa"), p.publicAssetIds)
    }

    @Test
    fun `changing series after project creation leaves existing project untouched until reapplied`() {
        val (projectStore, seriesStore, _) = newStores()
        val series = seriesStore.createSeries(
            "长篇",
            workflowId = "wf-s",
            defaultParams = BurstDefaultParams(durationSeconds = 15, steps = 30)
        )
        val sa = asset("sa")
        seriesStore.updateSeries(series.id) {
            it.copy(assets = listOf(sa), publicAssetIds = listOf("sa"))
        }
        val chapter = seriesStore.addChapter(series.id, "第一章")!!
        val created = projectStore.createProjectInChapter(series.id, chapter.id, name = "项目A")
        assertEquals(15, created.defaultParams.durationSeconds)
        assertEquals(listOf("sa"), created.publicAssetIds)

        // 剧集换工作流、改参数、换素材：已建好的项目保持原样
        val sb = asset("sb")
        seriesStore.updateSeries(series.id) {
            it.copy(
                workflowId = "wf-new",
                defaultParams = BurstDefaultParams(durationSeconds = 6, steps = 12),
                assets = listOf(sb),
                publicAssetIds = listOf("sb")
            )
        }
        val reloaded = projectStore.loadProject(created.id)!!
        assertEquals("wf-s", reloaded.workflowId)
        assertEquals(15, reloaded.defaultParams.durationSeconds)
        assertEquals(listOf("sa"), reloaded.publicAssetIds)

        // 显式重新套用上级当前配置后才更新，并且依然独立
        val reapplied = projectStore.reapplyParentTemplate(created.id)!!
        assertEquals("wf-new", reapplied.workflowId)
        assertEquals(6, reapplied.defaultParams.durationSeconds)
        assertEquals(listOf("sb"), reapplied.publicAssetIds)
        assertFalse(reapplied.inheritAssets)
        assertTrue(reapplied.ownWorkflow)
    }

    @Test
    fun `opening a legacy inheriting project snapshots its effective config and assets`() {
        val (projectStore, _, _) = newStores()
        val store2 = projectStore.seriesStore()
        val series = store2.createSeries("长篇", workflowId = "wf-s")
        val sa = asset("sa")
        store2.updateSeries(series.id) {
            it.copy(assets = listOf(sa), publicAssetIds = listOf("sa"))
        }
        val chapter = store2.addChapter(series.id, "第一章")!!
        val legacy = projectStore.saveProject(
            BurstProject(
                id = "legacy-p",
                name = "老继承项目",
                seriesId = series.id,
                chapterId = chapter.id,
                chapterOrder = 1,
                ownWorkflow = false,
                ownParamFields = emptySet(),
                ownLoras = false,
                ownExtras = false,
                inheritAssets = true,
                inheritAudios = true
            )
        ).let { projectStore.loadProject("legacy-p")!! }
        assertTrue(BurstResolver.needsOwnSnapshot(legacy))

        val opened = projectStore.openForEdit(legacy.id)!!
        assertFalse(BurstResolver.needsOwnSnapshot(opened))
        assertEquals("wf-s", opened.workflowId)
        assertEquals(listOf("sa"), opened.assets.map { it.id })
        assertEquals(listOf("sa"), opened.publicAssetIds)

        // 之后剧集清空素材，老项目已经固化，不丢图
        store2.updateSeries(series.id) { it.copy(assets = emptyList(), publicAssetIds = emptyList()) }
        val after = projectStore.loadProject(legacy.id)!!
        assertEquals(listOf("sa"), after.assets.map { it.id })
        assertEquals(listOf("sa"), after.publicAssetIds)
    }

    @Test
    fun `reapplying parent template keeps old assets still referenced by segments`() {
        val (projectStore, seriesStore, _) = newStores()
        val sa = asset("sa")
        val sb = asset("sb")
        val series = seriesStore.createSeries("长篇")
        seriesStore.updateSeries(series.id) { it.copy(assets = listOf(sa), publicAssetIds = listOf("sa")) }
        val chapter = seriesStore.addChapter(series.id, "第一章")!!
        val created = projectStore.createProjectInChapter(series.id, chapter.id, name = "项目A")
        val (withSeg, s1) = projectStore.addSegment(created)
        projectStore.updateSegment(withSeg, s1.copy(usePublicAssets = false, ownAssetIds = listOf("sa")))

        seriesStore.updateSeries(series.id) { it.copy(assets = listOf(sb), publicAssetIds = listOf("sb")) }
        val reapplied = projectStore.reapplyParentTemplate(created.id)!!
        assertEquals(listOf("sb"), reapplied.publicAssetIds)
        assertTrue(reapplied.assets.any { it.id == "sa" })
        assertTrue(reapplied.assets.any { it.id == "sb" })
    }

    @Test
    fun `joining an old project keeps its own config and turns first auto tail independent`() {
        val (projectStore, seriesStore, _) = newStores()
        val series = seriesStore.createSeries("长篇", workflowId = "wf-s")
        val chapter = seriesStore.addChapter(series.id, "第一章")!!
        val old = projectStore.createBlankProject("老项目", workflowId = "wf-old")
        val (p1, _) = projectStore.addSegment(old)
        val (p2, _) = projectStore.addSegment(p1)
        assertEquals(ContinuationMode.AUTO_TAIL, p2.segments.first().continuationMode)

        val joined = projectStore.joinChapter(p2.id, series.id, chapter.id)!!
        assertEquals(series.id, joined.seriesId)
        assertEquals(chapter.id, joined.chapterId)
        assertTrue(joined.ownWorkflow)
        assertEquals(BurstResolver.ALL_PARAM_FIELDS, joined.ownParamFields)
        assertFalse(joined.inheritAssets)
        assertEquals(ContinuationMode.NO_TAIL, joined.segments.first().continuationMode)
        val resolved = projectStore.resolveForEdit(joined)
        assertEquals("wf-old", resolved.workflowId)
        assertEquals(emptyList<BurstAsset>(), resolved.assets)
    }

    @Test
    fun `deleting a chapter keeps projects with their effective config`() {
        val (projectStore, seriesStore, _) = newStores()
        val store2 = projectStore.seriesStore()
        val series = store2.createSeries("长篇", workflowId = "wf-s", defaultParams = BurstDefaultParams(durationSeconds = 13))
        val sa = asset("sa")
        store2.updateSeries(series.id) { it.copy(assets = listOf(sa), publicAssetIds = listOf("sa")) }
        val chapter = store2.addChapter(series.id, "第一章")!!
        val created = projectStore.createProjectInChapter(series.id, chapter.id, name = "项目A")

        projectStore.detachChapter(series.id, chapter.id)
        val after = projectStore.loadProject(created.id)!!
        assertEquals("", after.seriesId)
        assertEquals("", after.chapterId)
        assertEquals("wf-s", after.workflowId)
        assertEquals(13, after.defaultParams.durationSeconds)
        assertEquals(listOf("sa"), after.assets.map { it.id })
        assertEquals(listOf("sa"), after.publicAssetIds)
        assertTrue(projectStore.loadSeries().first().chapters.isEmpty())
        assertNotNull(seriesStore)
    }

    @Test
    fun `manual start conflict is reported against the frozen owner`() {
        val (projectStore, seriesStore, taskStore) = newStores()
        val store2 = projectStore.seriesStore()
        val series = store2.createSeries("长篇")
        val chapter = store2.addChapter(series.id, "第一章")!!
        val a = projectStore.createProjectInChapter(series.id, chapter.id, name = "项目A")
        val (aWithSeg, s1) = projectStore.addSegment(a)
        val a2 = projectStore.addSegment(aWithSeg).first
        taskStore.saveSnapshot(snapshot("t1", a2.id, a2.segments, start = 1))
        val b = projectStore.createProjectInChapter(series.id, chapter.id, name = "项目B")
        val bWithSeg = projectStore.addSegment(b).first
        // 项目B 起始号手动设成 1，撞上项目A 已冻结的 001
        val conflict = projectStore.conflictsFor(bWithSeg.copy(manualStartNumber = 1))
        assertTrue(conflict.any { it.projectId == bWithSeg.id && it.segmentNumber == 1 })
        // 自动接续不冲突
        assertTrue(projectStore.conflictsFor(bWithSeg).isEmpty())
        assertEquals(1, projectStore.startNumberFor(a2))
        assertEquals(3, projectStore.startNumberFor(bWithSeg))
        assertNotNull(s1)
        assertNotNull(seriesStore)
    }

    @Test
    fun `predecessor crosses chapters and is null for the first project`() {
        val (projectStore, seriesStore, _) = newStores()
        val store2 = projectStore.seriesStore()
        val series = store2.createSeries("长篇")
        val ch1 = store2.addChapter(series.id, "第一章")!!
        val ch2 = store2.addChapter(series.id, "第二章")!!
        val p1 = projectStore.createProjectInChapter(series.id, ch1.id, name = "第一章项目")
        assertNull(projectStore.previousSegmentOf(p1))
        val p1WithSeg = projectStore.addSegment(p1).first
        val p2 = projectStore.createProjectInChapter(series.id, ch1.id, name = "第一章项目2")
        assertEquals(p1WithSeg.id, projectStore.previousSegmentOf(p2)?.first?.id)
        val p3 = projectStore.createProjectInChapter(series.id, ch2.id, name = "第二章项目")
        assertEquals(p1WithSeg.id, projectStore.previousSegmentOf(p3)?.first?.id)
        val (p3WithSeg, _) = projectStore.addSegment(p3)
        // 跨章首段默认独立生成
        assertEquals(ContinuationMode.NO_TAIL, p3WithSeg.segments.first().continuationMode)
        assertNotNull(seriesStore)
    }

    @Test
    fun `moving a standalone project into a chapter keeps its own config`() {
        val (projectStore, _, _) = newStores()
        val store2 = projectStore.seriesStore()
        val series = store2.createSeries(
            "长篇",
            workflowId = "wf-s",
            defaultParams = BurstDefaultParams(durationSeconds = 15)
        )
        val chapter = store2.addChapter(series.id, "第一章")!!
        val old = projectStore.createBlankProject(
            "老项目",
            workflowId = "wf-old",
            defaultParams = BurstDefaultParams(durationSeconds = 6)
        )
        val (withSeg, _) = projectStore.addSegment(old)

        val moved = projectStore.moveToChapter(withSeg.id, series.id, chapter.id)
        assertTrue(moved is BurstProjectStore.MoveResult.Moved)
        val after = projectStore.loadProject(withSeg.id)!!
        assertEquals(chapter.id, after.chapterId)
        assertEquals("wf-old", after.workflowId)
        assertEquals(6, after.defaultParams.durationSeconds)
        assertTrue(after.ownWorkflow)
        assertEquals(BurstResolver.ALL_PARAM_FIELDS, after.ownParamFields)
        assertFalse(after.inheritAssets)
        assertEquals(ContinuationMode.NO_TAIL, after.segments.first().continuationMode)
        val resolved = projectStore.resolveForEdit(after)
        assertEquals("wf-old", resolved.workflowId)
        assertEquals(6, resolved.defaultParams.durationSeconds)
    }

    @Test
    fun `restore scrub keeps only series assets that came with the backup`() {
        val folder = tempFolder.newFolder("burst_assets")
        val good = File(folder, "a.png").apply { writeBytes(byteArrayOf(1)) }
        val outside = File(tempFolder.root, "b.png").apply { writeBytes(byteArrayOf(1)) }
        val series = BurstSeries(
            id = "s",
            name = "剧",
            assets = listOf(
                BurstAsset(id = "a", localUri = good.absolutePath, fileName = "a.png"),
                BurstAsset(id = "b", localUri = outside.absolutePath, fileName = "b.png")
            ),
            publicAssetIds = listOf("a", "b"),
            chapters = listOf(
                BurstChapter(
                    id = "c",
                    assets = listOf(BurstAsset(id = "c", localUri = good.absolutePath, fileName = "a.png")),
                    publicAssetIds = listOf("c")
                )
            )
        )
        val scrubbed = BurstRestoreRules.scrubSeriesAssets(series, folder, setOf("a.png"))
        assertEquals(listOf("a"), scrubbed.publicAssetIds)
        assertEquals(1, scrubbed.assets.size)
        assertEquals(1, scrubbed.chapters.single().assets.size)
        assertEquals(listOf("c"), scrubbed.chapters.single().publicAssetIds)
    }

    @Test
    fun `progress percent rounds to nearest`() {
        assertEquals(41, BurstProgress.percent(BurstProgress.Count(45, 110)))
        assertEquals(0, BurstProgress.percent(BurstProgress.Count(0, 0)))
        assertEquals(100, BurstProgress.percent(BurstProgress.Count(3, 3)))
        assertEquals(33, BurstProgress.percent(BurstProgress.Count(1, 3)))
        assertEquals(67, BurstProgress.percent(BurstProgress.Count(2, 3)))
    }
}
