package sh.hnet.comfychair.burst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.burst.model.BurstAsset
import sh.hnet.comfychair.burst.model.BurstAudio
import sh.hnet.comfychair.burst.model.BurstChapter
import sh.hnet.comfychair.burst.model.BurstDefaultParams
import sh.hnet.comfychair.burst.model.BurstGroupConfig
import sh.hnet.comfychair.burst.model.BurstLoRA
import sh.hnet.comfychair.burst.model.BurstSeries

class BurstGroupConfigTest {

    private fun asset(id: String) = BurstAsset(id = id, localUri = "/tmp/$id.png", fileName = "$id.png")
    private fun audio(id: String) = BurstAudio(id = id, localUri = "/tmp/$id.mp3", fileName = "$id.mp3")

    private fun series() = BurstSeries(
        id = "s1",
        name = "客厅的故事",
        workflowId = "wf-series",
        defaultParams = BurstDefaultParams(durationSeconds = 15, steps = 8, aspect = "9:16", resolution = "0.5 MP"),
        assets = listOf(asset("sa1")),
        publicAssetIds = listOf("sa1"),
        audios = listOf(audio("sau1")),
        publicAudioIds = listOf("sau1"),
        loras = listOf(BurstLoRA(id = "sl1", modelName = "s.safetensors", weight = 0.8f)),
        extras = mapOf("seed" to "42"),
        chapters = listOf(BurstChapter(id = "ch1", name = "第一章"))
    )

    @Test
    fun `series config round trips through the editor project`() {
        val s = series()
        val p = BurstGroupConfig.projectOf(s)
        assertEquals("wf-series", p.workflowId)
        assertEquals(15, p.defaultParams.durationSeconds)
        assertEquals(listOf("sa1"), p.publicAssetIds)
        assertEquals(listOf("sau1"), p.publicAudioIds)
        assertEquals(listOf("sl1"), p.loras.map { it.id })
        assertTrue(p.segments.isEmpty())

        val updated = p.copy(
            workflowId = "wf-new",
            defaultParams = p.defaultParams.copy(steps = 12),
            assets = p.assets + asset("sa2"),
            publicAssetIds = listOf("sa1", "sa2", "ghost"),
            extras = mapOf("seed" to "7")
        )
        val saved = BurstGroupConfig.applyToSeries(s, updated)
        assertEquals("wf-new", saved.workflowId)
        assertEquals(12, saved.defaultParams.steps)
        assertEquals(listOf("sa1", "sa2"), saved.publicAssetIds)
        assertEquals(mapOf("seed" to "7"), saved.extras)
        assertEquals("客厅的故事", saved.name)
        assertEquals(1, saved.chapters.size)
    }

    @Test
    fun `chapter with no overrides is following the series`() {
        assertTrue(BurstGroupConfig.isFollowingSeries(BurstChapter(id = "c")))
        assertFalse(BurstGroupConfig.isFollowingSeries(BurstChapter(id = "c", workflowId = "wf")))
        assertFalse(BurstGroupConfig.isFollowingSeries(BurstChapter(id = "c", defaultParams = BurstDefaultParams())))
        assertFalse(BurstGroupConfig.isFollowingSeries(BurstChapter(id = "c", loras = emptyList())))
        assertFalse(BurstGroupConfig.isFollowingSeries(BurstChapter(id = "c", extras = emptyMap())))
    }

    @Test
    fun `chapter project shows series values until the chapter overrides them`() {
        val s = series()
        val following = BurstChapter(id = "ch1", name = "第一章", assets = listOf(asset("ca1")), publicAssetIds = listOf("ca1"))
        val p = BurstGroupConfig.projectOf(s, following)
        assertEquals("wf-series", p.workflowId)
        assertEquals(15, p.defaultParams.durationSeconds)
        assertEquals(listOf("ca1"), p.publicAssetIds)
        // 章节配置页只摊本章自己追加的音频；剧集的公共音频在剧集配置里改
        assertTrue(p.publicAudioIds.isEmpty())

        val own = following.copy(workflowId = "wf-ch", defaultParams = BurstDefaultParams(durationSeconds = 6, steps = 4))
        val p2 = BurstGroupConfig.projectOf(s, own)
        assertEquals("wf-ch", p2.workflowId)
        assertEquals(6, p2.defaultParams.durationSeconds)
        // 没覆盖的 LoRA 与高级参数仍然跟剧集
        assertEquals(listOf("sl1"), p2.loras.map { it.id })
        assertEquals(mapOf("seed" to "42"), p2.extras)
    }

    @Test
    fun `editing an unfollowed chapter writes every field back as an override`() {
        val s = series()
        val ch = BurstChapter(id = "ch1", name = "第一章")
        val unfollowed = BurstGroupConfig.unfollow(s, ch)
        assertEquals("wf-series", unfollowed.workflowId)
        assertEquals(s.defaultParams, unfollowed.defaultParams)
        assertEquals(s.loras, unfollowed.loras)
        assertEquals(s.extras, unfollowed.extras)
        assertFalse(BurstGroupConfig.isFollowingSeries(unfollowed))

        val p = BurstGroupConfig.projectOf(s, unfollowed)
        val saved = BurstGroupConfig.applyToChapter(
            unfollowed,
            p.copy(extras = emptyMap(), workflowId = "wf-ch2")
        )
        assertEquals("wf-ch2", saved.workflowId)
        assertEquals(emptyMap<String, String>(), saved.extras)
        assertFalse(BurstGroupConfig.isFollowingSeries(saved))
    }

    @Test
    fun `following again clears the overrides but keeps chapter assets`() {
        val s = series()
        val ch = BurstChapter(
            id = "ch1",
            name = "第一章",
            workflowId = "wf-ch",
            defaultParams = BurstDefaultParams(durationSeconds = 6),
            loras = emptyList(),
            extras = emptyMap(),
            assets = listOf(asset("ca1")),
            publicAssetIds = listOf("ca1"),
            audios = listOf(audio("cau1")),
            publicAudioIds = listOf("cau1")
        )
        val followed = BurstGroupConfig.follow(ch)
        assertTrue(BurstGroupConfig.isFollowingSeries(followed))
        assertTrue(followed.workflowId.isBlank())
        assertNull(followed.defaultParams)
        assertNull(followed.loras)
        assertNull(followed.extras)
        assertEquals(listOf("ca1"), followed.publicAssetIds)
        assertEquals(listOf("cau1"), followed.publicAudioIds)
    }

    @Test
    fun `while following only assets and audio are written back`() {
        val s = series()
        val ch = BurstChapter(id = "ch1", name = "第一章")
        val p = BurstGroupConfig.followingProjectOf(s, ch)
        assertEquals("wf-series", p.workflowId)
        val edited = p.copy(
            assets = p.assets + asset("ca2"),
            publicAssetIds = p.publicAssetIds + "ca2",
            workflowId = "wf-should-not-stick"
        )
        val saved = BurstGroupConfig.applyAssetsToChapter(ch, edited)
        assertTrue(saved.workflowId.isBlank())
        assertNull(saved.defaultParams)
        assertEquals(listOf("ca2"), saved.publicAssetIds)
        assertTrue(BurstGroupConfig.isFollowingSeries(saved))
    }
}
