package sh.hnet.comfychair.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.R

/**
 * 导入期的参考视频：接了视频加载节点的槽位要出现在字段表里，且写回的是那个加载节点的文件名格；
 * 接的不是已知视频加载节点时给出提示，而不是给出一个写了也没用的格子。
 */
class H3AdapterRefVideoTest {

    private fun graph(videoNode: String, videoInput: String) = """
        {"nodes":{
          "1":{"class_type":"MiniMaxH3ReferenceToVideo","inputs":{
            "prompt":"测试",
            "ref_images.ref_image_0":[9,0],
            "ref_videos.ref_video_0":[20,0]}},
          "9":{"class_type":"LoadImage","inputs":{"image":"a.png"}},
          "20":{"class_type":"$videoNode","inputs":{"$videoInput":"clip.mp4"}}
        }}
    """.trimIndent()

    @Test
    fun aLoadVideoSocketIsListedWithItsOwnFileNameCell() {
        val a = H3WorkflowAdapter.inspect(graph("LoadVideo", "file"))!!
        val binding = a.bindings.single { it.labelRes == R.string.ad_label_reference_video }
        assertEquals("写回的是加载节点", "20", binding.nodeId)
        assertEquals("LoadVideo 的文件名格叫 file", "file", binding.input)
        assertEquals("video", binding.kind)
        assertEquals("槽号从 1 数给用户看", "1", binding.labelArg)
    }

    @Test
    fun aVhsVideoLoaderUsesTheVideoCellInstead() {
        val a = H3WorkflowAdapter.inspect(graph("VHS_LoadVideo", "video"))!!
        val binding = a.bindings.single { it.labelRes == R.string.ad_label_reference_video }
        assertEquals("VHS_LoadVideo 的文件名格叫 video", "video", binding.input)
    }

    @Test
    fun anUnknownVideoLoaderIsReportedNotOffered() {
        val a = H3WorkflowAdapter.inspect(graph("SomeOtherLoader", "path"))!!
        assertTrue(
            "未知加载节点要给提示",
            a.bindings.none { it.labelRes == R.string.ad_label_reference_video }
        )
    }
}
