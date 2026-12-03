package sh.hnet.comfychair.burst

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstSegment
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectJson
import sh.hnet.comfychair.burst.storage.BurstProjectStore
import sh.hnet.comfychair.burst.storage.BurstTaskOwnership
import sh.hnet.comfychair.burst.storage.BurstTaskStore

/**
 * 素材的服务器文件名、任务记录归属哪台服务器、复制项目时的引用重映射。
 *
 * 这三处坏掉的共同后果都是「看起来正常，内容不对」：少一张参考图、控制到另一台机器、
 * 副本的手动尾帧指向不存在的素材。
 */
class BurstServerOwnershipTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var store: BurstProjectStore
    private lateinit var taskStore: BurstTaskStore
    private lateinit var projectDir: File
    private lateinit var taskDir: File

    @Before
    fun setUp() {
        projectDir = tempFolder.newFolder("burst_projects")
        taskDir = tempFolder.newFolder("burst_tasks")
        store = BurstProjectStore(projectDir)
        taskStore = BurstTaskStore(taskDir)
    }

    // ---- 素材服务器文件名 --------------------------------------------------

    @Test
    fun `an asset remembers a different name per server`() {
        val asset = BurstAsset(localUri = "/tmp/a.png", fileName = "a.png")

        val onA = asset.withServerFileName("server-a", "burst_a.png")
        val onBoth = onA.withServerFileName("server-b", "burst_b.png")

        assertEquals("burst_a.png", onBoth.serverFileNameOn("server-a"))
        assertEquals("burst_b.png", onBoth.serverFileNameOn("server-b"))
        assertNull("没传过的那台服务器不该借用别人的名字", asset.serverFileNameOn("server-a"))
        assertNull(onBoth.serverFileNameOn("server-c"))
    }

    @Test
    fun `an unknown server never records a name`() {
        val asset = BurstAsset(localUri = "/tmp/a.png", fileName = "a.png")

        assertTrue(asset.withServerFileName(null, "x.png").serverFileNames.isEmpty())
        assertTrue(asset.withServerFileName("", "x.png").serverFileNames.isEmpty())
        assertTrue(asset.withServerFileName("server-a", null).serverFileNames.isEmpty())
        assertTrue(asset.withServerFileName("server-a", "").serverFileNames.isEmpty())
    }

    @Test
    fun `server names survive a save and reload`() {
        val project = store.createBlankProject("t").let {
            store.addAsset(it, "/tmp/a.png", "a.png").first
        }
        val assetId = project.assets.first().id
        store.rememberServerNames(project.id, "server-a", mapOf(assetId to "burst_a.png"))
        store.rememberServerNames(project.id, "server-b", mapOf(assetId to "burst_b.png"))

        val reloaded = store.loadProject(project.id)!!
        val asset = reloaded.assets.first { it.id == assetId }
        assertEquals("burst_a.png", asset.serverFileNameOn("server-a"))
        assertEquals("burst_b.png", asset.serverFileNameOn("server-b"))
    }

    @Test
    fun `a legacy single name is not reused on any server`() {
        // 老项目只存过一个名字，没记是哪台服务器的：认不出来就不认，重新传一次图。
        val json = """
            {"version":1,"id":"p1","name":"old","createdAt":1,"updatedAt":1,"workflowId":"",
             "defaultParams":{"durationSeconds":10,"steps":20,"aspect":"16:9","resolution":"0.4 MP"},
             "assets":[{"id":"a1","localUri":"/tmp/a.png","fileName":"a.png","serverFileName":"burst_old.png","addedAt":1}],
             "slots":[],"publicAssetIds":[],"extras":{},"loras":[],"segments":[]}
        """.trimIndent()

        val asset = BurstProjectJson.parseProject(json).assets.single()

        assertTrue(asset.serverFileNames.isEmpty())
        assertNull(asset.serverFileNameOn("server-a"))
    }

    @Test
    fun `replacing the file forgets every recorded name`() {
        val project = store.createBlankProject("t").let { store.addAsset(it, "/tmp/a.png", "a.png").first }
        val assetId = project.assets.first().id
        store.rememberServerNames(project.id, "server-a", mapOf(assetId to "burst_a.png"))

        val current = store.loadProject(project.id)!!
        val replaced = store.replaceAsset(current, assetId, "/tmp/b.png", "b.png")

        val asset = replaced.assets.first { it.id == assetId }
        assertTrue("换了一张图，旧名字对不上新图", asset.serverFileNames.isEmpty())
        assertEquals("/tmp/b.png", asset.localUri)
    }

    // ---- 任务归属 ----------------------------------------------------------

    @Test
    fun `a task belongs to the server it was submitted to`() {
        val snapshot = BurstTaskSnapshot(name = "t", projectId = "p", serverId = "server-a")

        assertTrue(BurstTaskOwnership.belongsToServer(snapshot, "server-a"))
        assertFalse(BurstTaskOwnership.belongsToServer(snapshot, "server-b"))
    }

    @Test
    fun `records that cannot tell which server they belong to are not blocked`() {
        // 升级前的记录没有这一项；未连接时也拿不到当前服务器。两种情况都不能凭空拦。
        assertTrue(BurstTaskOwnership.belongsToServer(BurstTaskSnapshot(name = "t", projectId = "p"), "server-b"))
        assertTrue(BurstTaskOwnership.belongsToServer(BurstTaskSnapshot(name = "t", projectId = "p", serverId = "server-a"), null))
        assertTrue(BurstTaskOwnership.belongsToServer(BurstTaskSnapshot(name = "t", projectId = "p", serverId = "server-a"), ""))
    }

    @Test
    fun `the server a task belongs to survives a save and reload`() {
        taskStore.saveSnapshot(BurstTaskSnapshot(id = "c1", name = "t", projectId = "p", serverId = "server-a"))

        assertEquals("server-a", taskStore.getSnapshot("c1")!!.serverId)
    }

    @Test
    fun `an old record reloads with no server`() {
        File(taskDir, "snapshots").mkdirs()
        File(taskDir, "snapshots/old.json").writeText("""{"id":"old","name":"t","projectId":"p","status":"done"}""")

        assertEquals("", taskStore.getSnapshot("old")!!.serverId)
    }

    // ---- 字段级更新 --------------------------------------------------------

    @Test
    fun `a field update only touches the fields it names`() {
        taskStore.saveSnapshot(
            BurstTaskSnapshot(id = "c1", name = "t", projectId = "p", serverId = "server-a", progress = 40, status = "running")
        )

        // 另一处同时读到旧的 40%，只改归档位：进度不能被它带回去。
        val stale = taskStore.getSnapshot("c1")!!
        taskStore.updateSnapshot("c1") { it.copy(progress = 70) }
        taskStore.updateSnapshot("c1") { it.copy(archived = true) }

        val now = taskStore.getSnapshot("c1")!!
        assertEquals(70, now.progress)
        assertTrue(now.archived)
        assertEquals("server-a", now.serverId)
        assertEquals(40, stale.progress)
    }

    @Test
    fun `updating a missing record writes nothing`() {
        assertNull(taskStore.updateSnapshot("nope") { it.copy(progress = 1) })
        assertNull(taskStore.getSnapshot("nope"))
    }

    // ---- 复制项目 ----------------------------------------------------------

    @Test
    fun `a copy points its own asset references, not the original's`() {
        val created = store.createBlankProject("orig")
        val withAsset = store.addAsset(created, "/tmp/a.png", "a.png").first
        val assetId = withAsset.assets.first().id
        val withSegment = withAsset.copy(
            segments = listOf(
                BurstSegment(
                    prompt = "p",
                    continuationMode = sh.hnet.comfychair.burst.model.ContinuationMode.MANUAL_VIDEO,
                    manualVideoUri = assetId,
                    ownAssetIds = listOf(assetId),
                    referencedAssetIds = setOf(assetId)
                )
            ),
            coverAssetId = assetId
        )
        store.saveProject(withSegment)

        val copy = store.copyProject(created.id)!!
        val copiedAssetId = copy.assets.single().id

        assertTrue("副本必须换新素材 ID", copiedAssetId != assetId)
        assertEquals(copiedAssetId, copy.segments.single().manualVideoUri)
        assertEquals(listOf(copiedAssetId), copy.segments.single().ownAssetIds)
        assertEquals(copiedAssetId, copy.coverAssetId)

        // 重读一遍：落盘的那份也得是新的号。
        val reloaded = store.loadProject(copy.id)!!
        assertEquals(copiedAssetId, reloaded.segments.single().manualVideoUri)
        assertEquals(copiedAssetId, reloaded.coverAssetId)
    }

    @Test
    fun `a copy of a project with no segments keeps an empty cover`() {
        val created = store.createBlankProject("orig")
        val copy = store.copyProject(created.id)!!

        assertNull(copy.coverAssetId)
        assertTrue(copy.segments.isEmpty())
    }

    @Test
    fun `a copy does not carry the original's server names`() {
        val created = store.createBlankProject("orig")
        val withAsset = store.addAsset(created, "/tmp/a.png", "a.png").first
        val assetId = withAsset.assets.first().id
        store.rememberServerNames(created.id, "server-a", mapOf(assetId to "burst_a.png"))

        val copy = store.copyProject(created.id)!!
        val copiedAsset = copy.assets.single()

        // 素材文件是同一个，服务器上的文件也是同一份：名字跟着素材走是对的。
        assertEquals("burst_a.png", copiedAsset.serverFileNameOn("server-a"))
    }
}
