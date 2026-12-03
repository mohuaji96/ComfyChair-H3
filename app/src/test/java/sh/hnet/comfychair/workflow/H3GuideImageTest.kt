package sh.hnet.comfychair.workflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 首尾帧引导图写的是**真正读文件的那颗 LoadImage**，不是路上任何一颗处理节点。
 *
 * 656 的 ErosMax 二采首尾帧模板在 `LoadImage` 与 `MiniMaxH3AddGuide` 之间夹了一颗
 * `ImageResizeKJv2`（「起始图按最终尺寸裁切」）。旧实现把用户选的文件名直接写进引导图的上游，
 * 也就是写进那颗裁切节点：`image` 的连线 `["9",0]` 被换成文件名字符串，服务端在
 * `B, H, W, C = image.shape` 上抛 `AttributeError: 'str' object has no attribute 'shape'`。
 * 更隐蔽的是被顶掉连线的 `LoadImage` 随后因为不可达被剪掉，整张图查不出断链 ——
 * 提交前检查照样放行，只有真跑起来才炸。
 */
class H3GuideImageTest {

    private val erosFrames = File("src/main/res/raw/itv_h3_mobile_eros_frames.json").readText()
    private val guideTurbo = File("src/main/res/raw/itv_h3_mobile_guide_turbo.json").readText()

    @Test
    fun theStartingFrameReachesTheLoaderBehindTheCropNode() {
        val spec = H3Plan.resolve(erosFrames)!!
        val built = H3Plan.build(erosFrames, spec, request(H3Plan.Mode.I2V))
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)

        // 裁切节点留着，仍然接着 LoadImage —— 换文件名的应该是下面那颗，不是它。
        val crop = nodes.optJSONObject("198")
        assertNotNull("起始图那颗裁切节点不该被摘掉", crop)
        assertTrue("#198.image 必须是连线", crop!!.optJSONObject("inputs")!!.opt("image") is JSONArray)

        val guides = guideIds(nodes, frameIdx = 0)
        assertTrue("这个模板应当有首帧引导节点", guides.isNotEmpty())
        for (id in guides) {
            assertTrue("#$id.image 必须是连线", imageSource(nodes, id) != null)
            assertEquals("#$id 的上游应当读到刚选的首帧", START, loaderFileOf(nodes, id))
        }
        assertNoStringImage(nodes, "I2V")
        assertNoDangling(nodes)
    }

    @Test
    fun bothFramesLandOnTheirOwnLoaders() {
        val spec = H3Plan.resolve(erosFrames)!!
        val built = H3Plan.build(erosFrames, spec, request(H3Plan.Mode.FL2V))
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)

        for (id in guideIds(nodes, frameIdx = 0)) {
            assertEquals("#$id 应读首帧", START, loaderFileOf(nodes, id))
        }
        val tails = guideIds(nodes, frameIdx = -1)
        assertTrue("这个模板应当有尾帧引导节点", tails.isNotEmpty())
        for (id in tails) {
            assertEquals("#$id 应读尾帧", END, loaderFileOf(nodes, id))
        }
        assertNoStringImage(nodes, "FL2V")
        assertNoDangling(nodes)
    }

    @Test
    fun aRunWithoutFramesStillHasNoFilenameInsideTheGraph() {
        val spec = H3Plan.resolve(erosFrames)!!
        val built = H3Plan.build(erosFrames, spec, H3Plan.Request(mode = H3Plan.Mode.T2V))
        assertTrue(built.errors.toString(), built.ok)
        assertNoStringImage(JSONObject(built.json), "T2V")
    }

    @Test
    fun aTemplateThatWiresTheLoaderDirectlyStillWorks() {
        val spec = H3Plan.resolve(guideTurbo)!!
        val built = H3Plan.build(guideTurbo, spec, request(H3Plan.Mode.I2V))
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)
        for (id in guideIds(nodes, frameIdx = 0)) {
            assertEquals("#$id 应读首帧", START, loaderFileOf(nodes, id))
        }
        assertNoStringImage(nodes, "turbo I2V")
    }

    /**
     * 通用门禁：任何内置模板、任何模式，构建结果里都不许出现「本该是连线的地方变成字符串」。
     * 这类错提交前查不出来（没有断链、没有空必填），只有服务端跑到那颗节点才报。
     */
    @Test
    fun noBuiltInTemplateEverHandsANodeAFilename() {
        val templates = File("src/main/res/raw").listFiles { f ->
            f.isFile && f.name.endsWith(".json") &&
                (f.name.startsWith("itv_h3_mobile") || f.name.startsWith("ttv_h3_mobile"))
        }.orEmpty()
        assertTrue("没找到内置 H3 模板", templates.isNotEmpty())
        var checked = 0
        for (file in templates) {
            val source = file.readText()
            val spec = H3Plan.resolve(source) ?: continue
            for (mode in spec.modes) {
                val built = H3Plan.build(source, spec, request(mode))
                assertTrue("${file.name} $mode: ${built.errors}", built.ok)
                val nodes = JSONObject(built.json)
                assertNoStringImage(nodes, "${file.name} $mode")
                assertNoDangling(nodes)
                checked++
            }
        }
        assertTrue("组合数太少（$checked），模板没读全", checked >= 10)
    }

    // ---- helpers

    private fun request(mode: H3Plan.Mode) = when (mode) {
        H3Plan.Mode.T2V -> H3Plan.Request(mode = mode)
        H3Plan.Mode.I2V -> H3Plan.Request(mode = mode, firstFrame = START)
        H3Plan.Mode.FL2V -> H3Plan.Request(mode = mode, firstFrame = START, lastFrame = END)
        H3Plan.Mode.R2V -> H3Plan.Request(mode = mode, references = listOf("a.png", "b.png"))
    }

    /** 引导节点 `image` 指向的节点号。 */
    private fun imageSource(nodes: JSONObject, id: String): String? =
        (nodes.optJSONObject(id)?.optJSONObject("inputs")?.opt("image") as? JSONArray)
            ?.optString(0)?.takeIf { it.isNotEmpty() }

    private fun guideIds(nodes: JSONObject, frameIdx: Int): List<String> =
        nodes.keys().asSequence().filter { id ->
            val node = nodes.optJSONObject(id) ?: return@filter false
            node.optString("class_type") == "MiniMaxH3AddGuide" &&
                node.optJSONObject("inputs")?.optInt("frame_idx", 999) == frameIdx
        }.toList()

    /** 顺 IMAGE 连线往上，找到那颗 LoadImage 的文件名。 */
    private fun loaderFileOf(nodes: JSONObject, id: String): String? {
        var cur: String? = id
        val seen = mutableSetOf<String>()
        while (cur != null && seen.add(cur)) {
            val node = nodes.optJSONObject(cur) ?: return null
            val ins = node.optJSONObject("inputs") ?: return null
            if (node.optString("class_type") == "LoadImage") return ins.optString("image")
            cur = (ins.opt("image") as? JSONArray)?.optString(0)?.takeIf { it.isNotEmpty() }
        }
        return null
    }

    /** 除 LoadImage 自己外，任何节点的 `image` 都必须是连线。 */
    private fun assertNoStringImage(nodes: JSONObject, where: String) {
        for (id in nodes.keys()) {
            val node = nodes.optJSONObject(id) ?: continue
            val cls = node.optString("class_type")
            if (cls == "LoadImage") continue
            val ins = node.optJSONObject("inputs") ?: continue
            if (!ins.has("image")) continue
            assertTrue(
                "$where：#$id($cls).image 变成了 ${ins.opt("image")}，服务端会拿它去 .shape",
                ins.opt("image") is JSONArray
            )
        }
    }

    private fun assertNoDangling(nodes: JSONObject) {
        for (id in nodes.keys()) {
            val ins = nodes.optJSONObject(id)?.optJSONObject("inputs") ?: continue
            for (key in ins.keys()) {
                val link = ins.opt(key) as? JSONArray ?: continue
                val src = link.optString(0)
                assertTrue("#$id.$key 指向图里没有的 #$src", nodes.has(src))
            }
        }
    }

    private companion object {
        const val START = "h3_first_frame.png"
        const val END = "h3_last_frame.png"
    }
}
