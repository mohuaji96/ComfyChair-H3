package sh.hnet.comfychair.burst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskStore
import java.io.File

/**
 * 连拍存储层审计修复的回归用例：
 * - 删除音频/素材/项目时只清理确实无人引用、且位于 burst_assets 内的文件；
 * - 批量应用素材不丢当前跟随的公共图；
 * - 删素材时一并清掉指向它的手动尾帧引用并计入引用提示。
 */
class BurstProjectAuditFixTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storeDir: File
    private lateinit var assetsDir: File
    private lateinit var store: BurstProjectStore

    @Before
    fun setUp() {
        storeDir = tempFolder.newFolder("burst_projects")
        assetsDir = tempFolder.newFolder("burst_assets")
        store = BurstProjectStore(storeDir)
    }

    private fun assetFile(name: String): File =
        File(assetsDir, name).apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

    @Test
    fun `removing an audio keeps the file while another project still references it`() {
        val shared = assetFile("voice.m4a")
        val projectA = store.createBlankProject("A")
        val (withAudio, audio) = store.addAudio(projectA, shared.absolutePath, shared.name, 3.0)
        val projectB = store.createBlankProject("B")
        store.addAudio(projectB, shared.absolutePath, shared.name, 3.0)

        val cleaned = store.removeAudio(withAudio, audio.id)

        assertTrue(cleaned.audios.isEmpty())
        assertTrue("其他项目还在用的音频文件不能删", shared.exists())
    }

    @Test
    fun `removing an audio deletes its file when nobody else uses it`() {
        val solo = assetFile("solo.m4a")
        val project = store.createBlankProject("solo")
        val (withAudio, audio) = store.addAudio(project, solo.absolutePath, solo.name, 1.0)

        store.removeAudio(withAudio, audio.id)

        assertFalse("没有任何项目引用的 burst_assets 音频应当清理", solo.exists())
    }

    @Test
    fun `batch apply keeps every currently visible public asset before switching off follow`() {
        val project = store.createBlankProject("批量保留公共图")
        val (p1, publicA) = store.addAsset(project, "/tmp/a.png", "a.png")
        val (p2, publicB) = store.addAsset(p1, "/tmp/b.png", "b.png")
        val (p3, extra) = store.addAsset(p2, "/tmp/c.png", "c.png")
        val p4 = store.setPublicAssets(p3, listOf(publicA.id, publicB.id))
        val (p5, seg) = store.addSegment(p4)
        // 本段原本还自己加了一张
        val p6 = store.updateSegment(p5, seg.copy(ownAssetIds = listOf(publicA.id)))

        val applied = store.batchApplyAssets(p6, setOf(seg.id), setOf(extra.id))
        val updated = applied.segments.first { it.id == seg.id }

        assertFalse(updated.usePublicAssets)
        assertEquals(
            "原来跟随的公共图 + 自己已有 + 新勾选的都要留着且去重",
            listOf(publicA.id, publicB.id, extra.id),
            updated.ownAssetIds
        )
    }

    @Test
    fun `batch apply does not pull public assets into a segment that was not following them`() {
        val project = store.createBlankProject("已脱离的段")
        val (p1, publicA) = store.addAsset(project, "/tmp/a.png", "a.png")
        val (p2, ownB) = store.addAsset(p1, "/tmp/b.png", "b.png")
        val (p3, extra) = store.addAsset(p2, "/tmp/c.png", "c.png")
        val p4 = store.setPublicAssets(p3, listOf(publicA.id))
        val (p5, seg) = store.addSegment(p4)
        val p6 = store.updateSegment(p5, seg.copy(usePublicAssets = false, ownAssetIds = listOf(ownB.id)))

        val applied = store.batchApplyAssets(p6, setOf(seg.id), setOf(extra.id))
        val updated = applied.segments.first { it.id == seg.id }

        assertEquals(listOf(ownB.id, extra.id), updated.ownAssetIds)
    }

    @Test
    fun `deleting an asset counts manual tail references and clears them`() {
        val project = store.createBlankProject("手动尾帧")
        val (p1, asset) = store.addAsset(project, "/tmp/tail.png", "tail.png")
        val (p2, seg1) = store.addSegment(p1)
        val p3 = store.updateSegment(p2, seg1.copy(manualVideoUri = asset.id))

        val refs = store.checkAssetReferences(p3, asset.id)
        assertTrue("手动尾帧也算引用，删除前要给提示", refs.isReferenced)
        assertTrue(refs.referencingSegments.any { it.id == seg1.id })

        val cleaned = store.removeAsset(p3, asset.id)
        assertNull("被删素材的手动尾帧引用必须置空", cleaned.segments[0].manualVideoUri)
    }

    @Test
    fun `removing an asset deletes only its own unreferenced burst_assets file`() {
        val mine = assetFile("mine.png")
        val shared = assetFile("shared.png")
        val projectA = store.createBlankProject("A")
        val (p1, a1) = store.addAsset(projectA, mine.absolutePath, mine.name)
        val (p2, a2) = store.addAsset(p1, shared.absolutePath, shared.name)
        val projectB = store.createBlankProject("B")
        store.addAsset(projectB, shared.absolutePath, shared.name)

        val afterFirst = store.removeAsset(p2, a1.id)
        assertFalse("只被本项目引用的素材文件应清理", mine.exists())
        assertTrue("被其他项目引用的素材文件必须保留", shared.exists())

        store.removeAsset(afterFirst, a2.id)
        assertTrue("仍有项目在用的文件不能被删", shared.exists())
    }

    @Test
    fun `deleting a project cleans its unreferenced files but keeps shared and outside files`() {
        val onlyMine = assetFile("only.png")
        val shared = assetFile("shared.png")
        val outside = File(tempFolder.root, "outside.png").apply { writeBytes(byteArrayOf(9)) }

        val projectA = store.createBlankProject("A")
        val (p1, a1) = store.addAsset(projectA, onlyMine.absolutePath, onlyMine.name)
        val (p2, a2) = store.addAsset(p1, shared.absolutePath, shared.name)
        store.addAsset(p2, outside.absolutePath, outside.name)

        val projectB = store.createBlankProject("B")
        store.addAsset(projectB, shared.absolutePath, shared.name)

        assertTrue(store.deleteProject(projectA.id))

        assertFalse("只属于被删项目的 burst_assets 文件应清理", onlyMine.exists())
        assertTrue("其他项目还在用的文件不能删", shared.exists())
        assertTrue("不在 burst_assets 目录里的文件绝不碰", outside.exists())
    }

    @Test
    fun `deleting a project keeps an asset a live burst task snapshot still needs`() {
        val mine = assetFile("live.png")
        val project = store.createBlankProject("running")
        val (p1, _) = store.addAsset(project, mine.absolutePath, mine.name)
        val taskStore = BurstTaskStore(File(tempFolder.root, "burst_tasks"))
        taskStore.saveSnapshot(
            BurstTaskSnapshot(
                id = "task_live", name = "running", projectId = p1.id, status = "running",
                totalSegments = 1, segments = p1.segments, snapshot = p1
            )
        )

        assertTrue(store.deleteProject(p1.id))

        assertTrue("排队或生成中的任务快照还要用的素材不能删", mine.exists())
    }

    @Test
    fun `a finished task snapshot no longer keeps the asset file`() {
        val mine = assetFile("done.png")
        val project = store.createBlankProject("finished")
        val (p1, _) = store.addAsset(project, mine.absolutePath, mine.name)
        val taskStore = BurstTaskStore(File(tempFolder.root, "burst_tasks"))
        taskStore.saveSnapshot(
            BurstTaskSnapshot(
                id = "task_done", name = "finished", projectId = p1.id, status = "done",
                totalSegments = 1, segments = p1.segments, snapshot = p1
            )
        )

        assertTrue(store.deleteProject(p1.id))

        assertFalse("已结束的任务快照不该再占着素材文件", mine.exists())
    }

    @Test
    fun `two stores on one folder share one process lock`() {
        fun lockOf(store: BurstProjectStore): Any {
            val field = BurstProjectStore::class.java.getDeclaredField("lock")
            field.isAccessible = true
            return field.get(store)!!
        }

        val sameFolder = BurstProjectStore(storeDir)
        val otherFolder = BurstProjectStore(tempFolder.newFolder("another_burst_projects"))

        assertSame("同一目录的两个实例必须共用一把锁", lockOf(store), lockOf(sameFolder))
        assertNotSame("不同目录不必共用锁", lockOf(store), lockOf(otherFolder))
    }

}
