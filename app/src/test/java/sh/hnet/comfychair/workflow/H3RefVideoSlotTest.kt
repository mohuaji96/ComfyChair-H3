package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 参考视频：只认文件自己接好的 `ref_videos` 槽，选中哪一段就写进对应 loader 的文件名格；
 * 没选中的槽位连同模板自带的样例名一起从提交副本里删掉，参考视频的音频一律不提交。
 */
class H3RefVideoSlotTest {

    private fun workflow(vararg slots: String) = """
        {"nodes":{
          "1":{"class_type":"MiniMaxH3ReferenceToVideo","inputs":{
            "prompt":"测试","width":[2,0],"height":[2,1],"length":[3,0],
            "clip":[4,0],"vae":[4,0],"audio_vae":[4,0],
            "ref_images.ref_image_0":[9,0],
            ${slots.joinToString(",")}}},
          "2":{"class_type":"ResolutionSelector","inputs":{"aspect_ratio":"16:9","megapixels":0.5}},
          "3":{"class_type":"PrimitiveFloat","inputs":{"value":5}},
          "4":{"class_type":"CLIPLoader","inputs":{"clip_name":"a.safetensors"}},
          "9":{"class_type":"LoadImage","inputs":{"image":"a.png"}},
          "20":{"class_type":"LoadVideo","inputs":{"file":"sample_left_by_author.mp4"}},
          "21":{"class_type":"VHS_LoadVideo","inputs":{"video":"another_sample.mp4"}}
        }}
    """.trimIndent()

    private fun twoVideoSlots() = workflow(
        "\"ref_videos.ref_video_0\":[20,0]",
        "\"ref_videos.ref_video_1\":[21,0]"
    )

    @Test
    fun theFileItsOwnVideoSocketsAreFoundInSlotOrder() {
        val spec = H3Plan.resolve(twoVideoSlots())!!
        assertEquals("两个槽都要认出来", listOf("ref_videos.ref_video_0", "ref_videos.ref_video_1"),
            spec.videoSlots.map { it.coreInput })
        assertEquals("LoadVideo 的文件名格叫 file", "file", spec.videoSlots[0].fileInput)
        assertEquals("VHS_LoadVideo 的文件名格叫 video", "video", spec.videoSlots[1].fileInput)
        assertTrue("有槽才允许界面给出视频区块", spec.supportsVideo)
    }

    @Test
    fun aWorkflowWithoutVideoSocketsOffersNoVideoSection() {
        val spec = H3Plan.resolve(workflow())!!
        assertTrue("文件没接视频槽时不该给出区块", spec.videoSlots.isEmpty())
        assertFalse(spec.supportsVideo)
    }

    @Test
    fun thePickedClipReplacesTheFileNameCellAndTheOtherSlotIsPruned() {
        val source = twoVideoSlots()
        val spec = H3Plan.resolve(source)!!
        val result = H3Plan.build(
            source, spec,
            H3Plan.Request(mode = H3Plan.Mode.R2V, references = listOf("a.png"), refVideos = listOf("mine.mp4"))
        )
        assertTrue("只给一段不该报错", result.errors.isEmpty())
        assertTrue("选中的文件名要落到 loader 上", result.json.contains("mine.mp4"))
        assertFalse("模板自带的样例名不能跟着发出去", result.json.contains("sample_left_by_author.mp4"))
        assertFalse("没选中的第二个槽位要从提交副本里删掉", result.json.contains("ref_video_1"))
    }

    @Test
    fun noClipAtAllStillPrunesEveryVideoSocketsAndTheirAudio() {
        val source = """
            {"nodes":{
              "1":{"class_type":"MiniMaxH3ReferenceToVideo","inputs":{
                "prompt":"测试","width":[2,0],"height":[2,1],"length":[3,0],
                "clip":[4,0],"vae":[4,0],"audio_vae":[4,0],
                "ref_images.ref_image_0":[9,0],
                "ref_videos.ref_video_0":[20,0],
                "ref_video_audios.ref_video_audio_0":[20,1]}},
              "2":{"class_type":"ResolutionSelector","inputs":{"aspect_ratio":"16:9","megapixels":0.5}},
              "3":{"class_type":"PrimitiveFloat","inputs":{"value":5}},
              "4":{"class_type":"CLIPLoader","inputs":{"clip_name":"a.safetensors"}},
              "9":{"class_type":"LoadImage","inputs":{"image":"a.png"}},
              "20":{"class_type":"LoadVideo","inputs":{"file":"sample_left_by_author.mp4"}}
            }}
        """.trimIndent()
        val spec = H3Plan.resolve(source)!!
        val result = H3Plan.build(
            source, spec,
            H3Plan.Request(mode = H3Plan.Mode.R2V, references = listOf("a.png"))
        )
        assertTrue(result.errors.isEmpty())
        assertFalse("没有片段时参考视频接口不该出现", result.json.contains("ref_video_0"))
        assertFalse("参考视频音频始终不提交", result.json.contains("ref_video_audios"))
    }

    @Test
    fun moreClipsThanSocketsIsReportedInsteadOfOverwriting() {
        val source = workflow("\"ref_videos.ref_video_0\":[20,0]")
        val spec = H3Plan.resolve(source)!!
        val result = H3Plan.build(
            source, spec,
            H3Plan.Request(
                mode = H3Plan.Mode.R2V, references = listOf("a.png"),
                refVideos = listOf("one.mp4", "two.mp4")
            )
        )
        assertTrue("第二段放不进去要报错", result.errors.isNotEmpty())
        assertFalse("第二段不能顶掉第一段", result.json.contains("two.mp4"))
    }
}
