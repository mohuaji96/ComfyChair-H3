package sh.hnet.comfychair.storage

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstSegment
import sh.hnet.comfychair.burst.model.BurstSlot
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot

/**
 * 备份导入对连拍数据的处置：素材引用只认本机真有、且真在这台机器的素材目录里的文件；
 * 别处还在跑的任务不跟着一起「进行中」。
 */
class BurstRestoreRulesTest {

    private lateinit var root: File
    private lateinit var assets: File
    private lateinit var elsewhere: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("burst-restore").toFile()
        assets = File(root, "burst_assets").apply { mkdirs() }
        elsewhere = File(root, "documents").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun file(dir: File, name: String): File = File(dir, name).apply { writeText("x") }

    private fun project(assets: List<BurstAsset>, segments: List<BurstSegment> = emptyList(),
                        slots: List<BurstSlot> = emptyList(), cover: String? = null,
                        publicIds: List<String> = emptyList()) =
        BurstProject(
            assets = assets,
            publicAssetIds = publicIds,
            segments = segments,
            slots = slots,
            coverAssetId = cover
        )

    @Test
    fun `asset in the import folder is kept`() {
        val kept = file(assets, "a.png")
        val p = project(listOf(BurstAsset(id = "A", localUri = kept.absolutePath, fileName = "a.png")))

        val out = BurstRestoreRules.scrubOwnedAssets(p, assets, setOf("a.png"))

        assertEquals(1, out.assets.size)
        assertEquals("A", out.assets.first().id)
    }

    @Test
    fun `asset pointing outside the import folder is dropped even if the file exists`() {
        val outside = file(elsewhere, "private.png")
        val p = project(listOf(BurstAsset(id = "A", localUri = outside.absolutePath, fileName = "private.png")))

        val out = BurstRestoreRules.scrubOwnedAssets(p, assets, setOf("private.png"))

        assertTrue(out.assets.isEmpty())
    }

    @Test
    fun `asset whose bytes were refused is dropped`() {
        // 文件在目录里，但这次没有写成功（超限或写盘失败），不在 kept 里。
        file(assets, "big.png")
        val p = project(listOf(BurstAsset(id = "A", localUri = File(assets, "big.png").absolutePath, fileName = "big.png")))

        val out = BurstRestoreRules.scrubOwnedAssets(p, assets, emptySet())

        assertTrue(out.assets.isEmpty())
    }

    @Test
    fun `asset path with a parent hop is dropped`() {
        val outside = file(elsewhere, "escape.png")
        val tricky = File(assets, "../documents/escape.png").path
        assertTrue(File(tricky).exists())
        val p = project(listOf(BurstAsset(id = "A", localUri = tricky, fileName = "escape.png")))

        val out = BurstRestoreRules.scrubOwnedAssets(p, assets, setOf("escape.png"))

        assertTrue(out.assets.isEmpty())
    }

    @Test
    fun `every reference to a dropped asset goes with it`() {
        val keptFile = file(assets, "keep.png")
        val p = project(
            assets = listOf(
                BurstAsset(id = "KEEP", localUri = keptFile.absolutePath, fileName = "keep.png"),
                BurstAsset(id = "GONE", localUri = File(elsewhere, "gone.png").absolutePath, fileName = "gone.png")
            ),
            segments = listOf(
                BurstSegment(
                    ownAssetIds = listOf("KEEP", "GONE"),
                    referencedAssetIds = setOf("KEEP", "GONE"),
                    manualVideoUri = "GONE"
                )
            ),
            slots = listOf(BurstSlot(slotIndex = 0, assetId = "GONE"), BurstSlot(slotIndex = 1, assetId = "KEEP")),
            cover = "GONE",
            publicIds = listOf("GONE", "KEEP")
        )

        val out = BurstRestoreRules.scrubOwnedAssets(p, assets, setOf("keep.png"))

        assertEquals(listOf("KEEP"), out.publicAssetIds)
        assertEquals(listOf("KEEP"), out.segments.first().ownAssetIds)
        assertEquals(setOf("KEEP"), out.segments.first().referencedAssetIds)
        assertNull(out.segments.first().manualVideoUri)
        assertNull(out.slots.first { it.slotIndex == 0 }.assetId)
        assertEquals("KEEP", out.slots.first { it.slotIndex == 1 }.assetId)
        assertNull(out.coverAssetId)
    }

    @Test
    fun `rest of the project survives untouched`() {
        val keptFile = file(assets, "keep.png")
        val p = project(
            assets = listOf(BurstAsset(id = "KEEP", localUri = keptFile.absolutePath, fileName = "keep.png")),
            segments = listOf(BurstSegment(id = "S1", name = "segment", prompt = "prompt", durationSeconds = 12))
        ).let { it.copy(id = "P1", name = "project", workflowId = "wf") }

        val out = BurstRestoreRules.scrubOwnedAssets(p, assets, setOf("keep.png"))

        assertEquals("P1", out.id)
        assertEquals("project", out.name)
        assertEquals("wf", out.workflowId)
        assertEquals(1, out.segments.size)
        assertEquals("prompt", out.segments.first().prompt)
        assertEquals(12, out.segments.first().durationSeconds)
    }

    @Test
    fun `task left running elsewhere becomes unknown`() {
        for (status in BurstTaskSnapshot.LIVE_STATUSES) {
            val out = BurstRestoreRules.normalizeImportedTask(
                BurstTaskSnapshot(name = "t", projectId = "p", status = status)
            )
            assertEquals("unknown", out.status)
            assertEquals(0L, out.lastSyncAt)
            assertNull(out.spot)
        }
    }

    @Test
    fun `finished task keeps its status`() {
        val done = BurstTaskSnapshot(name = "t", projectId = "p", status = "done", lastSyncAt = 12345L)
        assertEquals(done, BurstRestoreRules.normalizeImportedTask(done))
        val failed = BurstTaskSnapshot(name = "t", projectId = "p", status = "failed", errorCode = "queue_timeout")
        assertEquals(failed, BurstRestoreRules.normalizeImportedTask(failed))
    }
}
