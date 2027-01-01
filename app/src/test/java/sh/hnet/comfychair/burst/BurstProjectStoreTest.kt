package sh.hnet.comfychair.burst

import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sh.hnet.comfychair.burst.model.*
import sh.hnet.comfychair.burst.storage.BurstProjectJson
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import java.io.File

class BurstProjectStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storeDir: File
    private lateinit var taskDir: File
    private lateinit var store: BurstProjectStore
    private lateinit var taskStore: BurstTaskStore

    @Before
    fun setUp() {
        storeDir = tempFolder.newFolder("burst_projects")
        taskDir = tempFolder.newFolder("burst_tasks")
        store = BurstProjectStore(storeDir)
        taskStore = BurstTaskStore(taskDir)
    }

    @Test
    fun `create blank project initializes with empty components and default params`() {
        val project = store.createBlankProject("测试广告连拍")
        assertEquals("测试广告连拍", project.name)
        assertTrue("新建项目素材必须为空", project.assets.isEmpty())
        assertTrue("新建项目公共素材必须为空", project.publicAssetIds.isEmpty())
        assertTrue("新建项目分段必须为空", project.segments.isEmpty())
        assertEquals(10, project.defaultParams.durationSeconds)
        assertEquals(20, project.defaultParams.steps)
        assertEquals("16:9", project.defaultParams.aspect)
        assertEquals("0.4 MP", project.defaultParams.resolution)

        val summaries = store.listSummaries()
        assertEquals(1, summaries.size)
        assertEquals(project.id, summaries[0].id)
        assertEquals("测试广告连拍", summaries[0].name)
    }

    @Test
    fun `save and load persists full project structure`() {
        val original = store.createBlankProject("完整项目")
        val (p1, asset1) = store.addAsset(original, "file:///test/1.png", "1.png")
        val p2 = store.setPublicAssets(p1, listOf(asset1.id))
        val (p3, seg1) = store.addSegment(p2)
        val updatedSeg1 = seg1.copy(
            prompt = "镜头向前推进，展示瓶身细节",
            loras = listOf(BurstLoRA(modelName = "cosmetic_v1.safetensors", weight = 0.8f))
        )
        store.updateSegment(p3, updatedSeg1)

        val loaded = store.loadProject(original.id)
        assertNotNull(loaded)
        assertEquals(1, loaded!!.assets.size)
        assertEquals("1.png", loaded.assets[0].fileName)
        assertEquals(listOf(asset1.id), loaded.publicAssetIds)
        assertEquals(1, loaded.segments.size)
        assertEquals("镜头向前推进，展示瓶身细节", loaded.segments[0].prompt)
        assertEquals(1, loaded.segments[0].loras.size)
        assertEquals("cosmetic_v1.safetensors", loaded.segments[0].loras[0].modelName)
        assertEquals(0.8f, loaded.segments[0].loras[0].weight, 0.01f)
    }

    @Test
    fun `copy project isolates all IDs and preserves asset references`() {
        val original = store.createBlankProject("原版项目")
        val (p1, asset1) = store.addAsset(original, "file:///test/1.png", "1.png")
        val p2 = store.setPublicAssets(p1, listOf(asset1.id))
        val (p3, seg1) = store.addSegment(p2)
        val p4 = store.batchApplyAssets(p3, setOf(seg1.id), setOf(asset1.id))

        val copied = store.copyProject(p4.id, "副本项目")
        assertNotNull(copied)
        assertNotEquals(original.id, copied!!.id)
        assertEquals("副本项目", copied.name)

        // 素材换新 ID，公共名单与本段名单都要指到新 ID
        assertEquals(1, copied.assets.size)
        val newAssetId = copied.assets[0].id
        assertNotEquals(asset1.id, newAssetId)
        assertEquals(listOf(newAssetId), copied.publicAssetIds)
        assertTrue(copied.segments[0].ownAssetIds.contains(newAssetId))
    }

    @Test
    fun `asset replacement preserves assetId and keeps references intact`() {
        val original = store.createBlankProject("替换测试")
        val (p1, asset1) = store.addAsset(original, "file:///old.png", "old.png")
        val p2 = store.setPublicAssets(p1, listOf(asset1.id))
        val (p3, seg1) = store.addSegment(p2)
        val p4 = store.batchApplyAssets(p3, setOf(seg1.id), setOf(asset1.id))

        val replaced = store.replaceAsset(p4, asset1.id, "file:///new.png", "new.png")
        assertEquals(1, replaced.assets.size)
        assertEquals(asset1.id, replaced.assets[0].id)
        assertEquals("new.png", replaced.assets[0].fileName)
        assertEquals("file:///new.png", replaced.assets[0].localUri)
        // 公共名单与分段名单都还指着同一个 id，不用重新选
        assertEquals(listOf(asset1.id), replaced.publicAssetIds)
        assertTrue(replaced.segments[0].ownAssetIds.contains(asset1.id))
    }

    @Test
    fun `deleting an asset clears it from the public row and every segment`() {
        val original = store.createBlankProject("删除测试")
        val (p1, a1) = store.addAsset(original, "file:///1.png", "1.png")
        val (p2, a2) = store.addAsset(p1, "file:///2.png", "2.png")
        val p3 = store.setPublicAssets(p2, listOf(a1.id, a2.id))
        val (p4, seg1) = store.addSegment(p3)
        val p5 = store.batchApplyAssets(p4, setOf(seg1.id), setOf(a1.id, a2.id))

        val refs = store.checkAssetReferences(p5, a1.id)
        assertTrue(refs.isReferenced)
        assertEquals(1, refs.referencingSlots.size)
        assertEquals(1, refs.referencingSegments.size)

        val afterDelete = store.removeAsset(p5, a1.id)
        assertEquals(1, afterDelete.assets.size)
        assertEquals(a2.id, afterDelete.assets[0].id)
        assertEquals(listOf(a2.id), afterDelete.publicAssetIds)
        assertEquals(1, afterDelete.segments.size)
        assertFalse(afterDelete.segments[0].ownAssetIds.contains(a1.id))
        assertTrue(afterDelete.segments[0].ownAssetIds.contains(a2.id))
    }

    @Test
    fun `dropping an image from the public row keeps the file and any segment that still uses it`() {
        val original = store.createBlankProject("不用测试")
        val (p1, a1) = store.addAsset(original, "file:///1.png", "1.png")
        val p2 = store.setPublicAssets(p1, listOf(a1.id))
        val (p3, seg1) = store.addSegment(p2)
        // 段里动过这一格：跟随断开，图留在本段名单里
        val p4 = store.updateSegment(p3, seg1.copy(usePublicAssets = false, ownAssetIds = listOf(a1.id)))

        val detached = store.detachPublicAsset(p4, a1.id)
        assertTrue("只从公共名单移除", detached.publicAssetIds.isEmpty())
        assertEquals("文件必须留着", 1, detached.assets.size)
        assertEquals(listOf(a1.id), detached.segments[0].ownAssetIds)
    }

    @Test
    fun `segment creation copies duration loras and asset audio settings from previous segment`() {
        val original = store.createBlankProject("分段继承测试")
        val (withA1, a1) = store.addAsset(original, "file:///1.png", "1.png")
        val (withAu1, au1) = store.addAudio(withA1, "/tmp/v1.m4a", "v1.m4a", 2.5)
        val (p1, seg1) = store.addSegment(withAu1)
        // 名字不落盘：默认名由界面按当前语言给，英文界面才不会冒出中文「分段 1」。
        assertEquals("", seg1.name)
        assertTrue(seg1.prompt.isEmpty())
        assertTrue("新建段默认跟随公共素材", seg1.usePublicAssets)
        assertTrue(seg1.ownAssetIds.isEmpty())

        val configuredSeg1 = seg1.copy(
            prompt = "第一段独有提示词",
            durationSeconds = 15,
            usePublicAssets = false,
            ownAssetIds = listOf(a1.id, "deleted-asset"),
            usePublicAudios = false,
            ownAudioIds = listOf(au1.id, "deleted-audio"),
            loras = listOf(BurstLoRA(modelName = "style_lora.safetensors", weight = 1.2f))
        )
        val p2 = store.updateSegment(p1, configuredSeg1)

        val (_, seg2) = store.addSegment(p2)
        assertEquals("", seg2.name)
        assertTrue("新增分段提示词必须强制留空！", seg2.prompt.isEmpty())
        assertEquals(15, seg2.durationSeconds)
        assertFalse(seg2.usePublicAssets)
        assertEquals(listOf(a1.id), seg2.ownAssetIds)
        assertFalse(seg2.usePublicAudios)
        assertEquals(listOf(au1.id), seg2.ownAudioIds)
        assertEquals(1, seg2.loras.size)
        assertEquals("style_lora.safetensors", seg2.loras[0].modelName)
        assertEquals(1.2f, seg2.loras[0].weight, 0.01f)
        assertNotEquals(configuredSeg1.loras[0].id, seg2.loras[0].id)
    }

    @Test
    fun `batch apply assets only modifies selected segments and detaches them`() {
        val original = store.createBlankProject("批量应用")
        val (p1, a1) = store.addAsset(original, "file:///1.png", "1.png")
        val (p2, seg1) = store.addSegment(p1)
        val (p3, seg2) = store.addSegment(p2)
        val (p4, seg3) = store.addSegment(p3)

        val applied = store.batchApplyAssets(p4, setOf(seg1.id, seg3.id), setOf(a1.id))
        assertTrue(applied.segments[0].ownAssetIds.contains(a1.id))
        assertFalse(applied.segments[1].ownAssetIds.contains(a1.id))
        assertTrue(applied.segments[2].ownAssetIds.contains(a1.id))
        // 手动塞图就算脱离，没被选中的段仍然跟着公共素材
        assertFalse(applied.segments[0].usePublicAssets)
        assertTrue(applied.segments[1].usePublicAssets)
    }

    @Test
    fun `legacy project with slots and ticked assets migrates to public row and own lists`() {
        val legacy = """
            {
              "id": "old-project",
              "name": "老项目",
              "workflowId": "wf",
              "defaultParams": {"durationSeconds": 10, "steps": 20, "aspect": "16:9", "resolution": "0.4 MP"},
              "assets": [
                {"id": "a1", "localUri": "/tmp/1.png", "fileName": "1.png"},
                {"id": "a2", "localUri": "/tmp/2.png", "fileName": "2.png"}
              ],
              "slots": [
                {"slotIndex": 1, "assetId": "a1", "isAutoTailSlot": false},
                {"slotIndex": 2, "assetId": "a2", "isAutoTailSlot": true}
              ],
              "segments": [
                {"id": "s1", "name": "分段 1", "prompt": "p", "durationSeconds": 10,
                 "referencedAssetIds": ["a2"], "loras": []}
              ]
            }
        """.trimIndent()

        val project = BurstProjectJson.parseProject(legacy)
        assertEquals(listOf("a1", "a2"), project.publicAssetIds)
        assertEquals(listOf("a2"), project.segments[0].ownAssetIds)
        assertEquals(2, project.assets.size)
    }

    @Test
    fun `reference audio survives a save and reload with its length and server name`() {
        var project = store.createBlankProject("音频")
        val (withAudio, audio) = store.addAudio(project, "/tmp/voice.m4a", "voice.m4a", 3.2)
        project = withAudio
        project = store.setPublicAudios(project, listOf(audio.id), 3)
        val (withSeg, seg) = store.addSegment(project)
        project = store.updateSegment(withSeg, seg.copy(usePublicAudios = false, ownAudioIds = listOf(audio.id)))
        project = project.copy(
            audios = project.audios.map { it.withServerFileName("srv1", "burst_audio_x.m4a") }
        )
        store.saveProject(project)

        val reloaded = BurstProjectJson.parseProject(BurstProjectJson.serializeProject(project))
        assertEquals(1, reloaded.audios.size)
        assertEquals(listOf(audio.id), reloaded.publicAudioIds)
        assertEquals(3.2, reloaded.audios[0].durationSeconds, 0.0001)
        assertEquals("burst_audio_x.m4a", reloaded.audios[0].serverFileNameOn("srv1"))
        assertEquals(listOf(audio.id), reloaded.segments[0].ownAudioIds)
        // 段级开关必须一起回来：少了它，这一段会突然开始沿用公共音频。
        assertFalse(reloaded.segments[0].usePublicAudios)
    }

    @Test
    fun `deleting a recording clears it from the public row and every segment`() {
        var project = store.createBlankProject("删音频")
        val (withAudio, audio) = store.addAudio(project, "/tmp/a.m4a", "a.m4a", 2.0)
        project = store.setPublicAudios(withAudio, listOf(audio.id), 3)
        val (withSeg, seg) = store.addSegment(project)
        project = store.updateSegment(withSeg, seg.copy(ownAudioIds = listOf(audio.id)))

        val cleaned = store.removeAudio(project, audio.id)
        assertTrue(cleaned.audios.isEmpty())
        assertTrue(cleaned.publicAudioIds.isEmpty())
        assertTrue(cleaned.segments[0].ownAudioIds.isEmpty())
        // 分段本身不删：用户删的是一条录音，不是这一段的稿子。
        assertEquals(1, cleaned.segments.size)
    }

    @Test
    fun `copied project gets fresh audio ids so deleting one copy leaves the other intact`() {
        var project = store.createBlankProject("音频副本")
        val (withAudio, audio) = store.addAudio(project, "/tmp/a.m4a", "a.m4a", 2.0)
        project = store.setPublicAudios(withAudio, listOf(audio.id), 3)

        val copy = store.copyProject(project.id, "音频副本2")!!
        assertNotEquals(audio.id, copy.audios[0].id)
        assertEquals(listOf(copy.audios[0].id), copy.publicAudioIds)
        // 文件不复制：同一个本地文件两处引用没问题，但 ID 必须各算各的。
        assertEquals(audio.localUri, copy.audios[0].localUri)
    }

    @Test
    fun `declaration switch lives on the segment and defaults to off`() {
        val project = store.createBlankProject("尾帧声明开关")
        val (p1, seg) = store.addSegment(project)
        // 开关从整条链挪到每段：新段默认关，提示词多是整段粘进来的，默认写反而添乱。
        assertFalse(seg.declarationAuto)

        val on = store.updateSegment(p1, seg.copy(declarationAuto = true))
        assertEquals(true, BurstProjectJson.parseProject(BurstProjectJson.serializeProject(on)).segments[0].declarationAuto)
        assertEquals(false, BurstProjectJson.parseProject(BurstProjectJson.serializeProject(on)).segments[0].copy(declarationAuto = false).declarationAuto)
    }

    @Test
    fun `a project saved with the old chain wide switch carries it onto its segments`() {
        // 上一版把开关放在整条链上。老项目读进来时把那个值发给每段，之后只认段级。
        val legacy = """
            {
              "id": "p", "name": "老项目", "workflowId": "wf",
              "declarationAuto": false,
              "segments": [
                {"id": "s1", "name": "一", "prompt": "p", "continuationMode": "auto_tail"},
                {"id": "s2", "name": "二", "prompt": "q", "continuationMode": "auto_tail", "declarationAuto": true}
              ]
            }
        """.trimIndent()
        val project = BurstProjectJson.parseProject(legacy)
        assertFalse(project.segments[0].declarationAuto)
        assertTrue(project.segments[1].declarationAuto)

        val noSwitch = """{"id":"p","name":"更老的项目","workflowId":"wf","segments":[{"id":"s1","prompt":"p"}]}"""
        assertFalse(BurstProjectJson.parseProject(noSwitch).segments[0].declarationAuto)
    }

    @Test
    fun `task snapshot is decoupled from project draft modifications`() {
        val project = store.createBlankProject("快照解耦测试")
        val (p1, seg1) = store.addSegment(project)
        val p2 = store.updateSegment(p1, seg1.copy(prompt = "原始提交提示词"))

        val snapshot = BurstTaskSnapshot(
            id = "task_001",
            name = p2.name,
            projectId = p2.id,
            templateId = "H3RefTurbo",
            totalSegments = 1,
            rawChainPayload = """{"chainId":"task_001","segments":1}"""
        )
        taskStore.saveSnapshot(snapshot)

        store.updateSegment(p2, seg1.copy(prompt = "修改后的草稿提示词"))
        store.deleteProject(p2.id)
        assertNull(store.loadProject(p2.id))

        val loadedSnapshot = taskStore.loadSnapshot("task_001")
        assertNotNull(loadedSnapshot)
        assertEquals("快照解耦测试", loadedSnapshot!!.projectName)
        assertEquals(1, loadedSnapshot.totalSegments)
        assertEquals("""{"chainId":"task_001","segments":1}""", loadedSnapshot.rawChainPayload)
    }
}
