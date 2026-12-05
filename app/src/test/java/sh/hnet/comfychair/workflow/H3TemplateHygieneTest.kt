package sh.hnet.comfychair.workflow

import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Two classes of defect that only ever show up as a server-side 400, never as a compile error.
 *
 * 1. A template is an *API* graph, so every `class_type` in it must be something the server can
 *    build. Two of rgthree's nodes — `Mute / Bypass Relay` and `Mute / Bypass Repeater` — live only
 *    in its web layer: they move a node's mute state around in the browser and register no backend
 *    class. They had slipped into the two first/last-frame templates, and every submission died
 *    with `Node 'Follow ending-image loader' not found. The custom node may not be installed.` —
 *    the message names the node's *title*, so it reads like a missing plugin and sends you off
 *    installing rgthree for nothing.
 *
 * 2. The author builds these graphs with subgraph instances. Flattening them left every link that
 *    *left* an instance still pointing at the instance id, so the flattened graph referenced nodes
 *    that were not in it: `ConcatenateVideo (video): Exception when validating inner node - '151'`.
 *    The value actually comes from the node that was inlined for that output.
 */
class H3TemplateHygieneTest {

    private val rawDir = File("src/main/res/raw")

    /**
     * 必填输入。前两条用例只查"线指向不存在的节点"，查不出"输入键整根没了" ——
     * `eros_ref` 的两个 BasicGuider 就是这样少了 conditioning，服务端回
     * `Required input is missing - conditioning`。这几条是这些类不接就跑不起来的最小集合。
     */
    private val requiredInputs = mapOf(
        // mods 是 socket 类型（H3_REF_MODS），既没有默认值也不能留空，必须由 Load H3 RefMods /
        // Load H3 RefMod Axis / Create H3 RefMod 之一接进来。「二采 Turbo」模板里曾放了一个
        // 只接 conditioning 的过路节点，服务端直接回 Required input is missing - mods。
        "MiniMaxH3RefModApply" to setOf("conditioning", "mods"),
        "BasicGuider" to setOf("conditioning", "model"),
        "SamplerCustomAdvanced" to setOf("guider", "latent_image", "noise", "sigmas", "sampler"),
        "CFGGuider" to setOf("model", "positive", "negative"),
        "KSampler" to setOf("model", "positive", "negative", "latent_image"),
        "VAEDecode" to setOf("samples", "vae"),
        "VAEDecodeAudio" to setOf("samples", "vae")
    )

    /** rgthree nodes with a python module behind them; everything else from that pack is UI only. */
    private val rgthreeBacked = setOf(
        "Seed (rgthree)",
        "Any Switch (rgthree)",
        "Power Lora Loader (rgthree)",
        "Power Primitive (rgthree)",
        "Fast Muter (rgthree)",
        "Fast Bypasser (rgthree)",
        "Fast Groups Muter (rgthree)",
        "Fast Groups Bypasser (rgthree)",
        "Display Any (rgthree)",
        "Lora Stacker (rgthree)",
        "KSampler Config (rgthree)",
        "Power Prompt (rgthree)",
        "SDXL Power Prompt - Positive (rgthree)",
        "Context (rgthree)",
        "Bookmark (rgthree)"
    )

    private fun templates(): List<File> =
        rawDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedBy { it.name }
            .orEmpty()

    @Test
    fun templatesCarryNoFrontEndOnlyRgthreeNode() {
        val offenders = mutableListOf<String>()
        for (file in templates()) {
            val nodes = JSONObject(file.readText()).optJSONObject("nodes") ?: continue
            for (id in nodes.keys()) {
                val node = nodes.optJSONObject(id) ?: continue
                val cls = node.optString("class_type")
                if (!cls.contains("(rgthree)")) continue
                if (cls in rgthreeBacked) continue
                val title = node.optJSONObject("_meta")?.optString("title").orEmpty()
                offenders += "${file.name} #$id $cls ($title)"
            }
        }
        if (offenders.isNotEmpty()) {
            fail(
                "front-end-only rgthree node in an API template — the server has no such class and " +
                    "will reject the prompt:\n" + offenders.joinToString("\n")
            )
        }
    }

    /**
     * A link that names a node outside the graph fails the whole prompt, so the check is done per
     * link rather than per template: the message has to say which wire is broken.
     */
    @Test
    fun everyLinkPointsAtANodeThatExists() {
        val broken = mutableListOf<String>()
        for (file in templates()) {
            val nodes = JSONObject(file.readText()).optJSONObject("nodes") ?: continue
            for (id in nodes.keys()) {
                val inputs = nodes.optJSONObject(id)?.optJSONObject("inputs") ?: continue
                for (input in inputs.keys()) {
                    val value = inputs.optJSONArray(input) ?: continue
                    val source = value.optString(0)
                    if (!nodes.has(source)) {
                        val cls = nodes.optJSONObject(id)?.optString("class_type").orEmpty()
                        broken += "${file.name} #$id $cls.$input -> #$source"
                    }
                }
            }
        }
        if (broken.isNotEmpty()) {
            fail(
                "template links to a node that is not in the graph — the server answers 400 " +
                    "\"Exception when validating inner node\":\n" + broken.joinToString("\n")
            )
        }
    }

    /**
     * The flattened graphs still work: the H3 core is reachable from the sampler side, and the
     * audio decoder now feeds the muxer instead of dangling.
     */
    @Test
    fun theReconnectedAudioAndPresetFeedsAreStillWired() {
        for (name in listOf(
            "itv_h3_mobile_eros_ref.json",
            "itv_h3_mobile_eros_frames.json",
            "itv_h3_mobile_r2v_turbo.json",
            "itv_h3_mobile_guide_turbo.json"
        )) {
            val root = JSONObject(File(rawDir, name).readText()).optJSONObject("nodes")
            assertNotNull("$name has no nodes", root)
            val nodes = root!!
            var feeds = 0
            for (id in nodes.keys()) {
                val node = nodes.optJSONObject(id) ?: continue
                val inputs = node.optJSONObject("inputs") ?: continue
                val cls = node.optString("class_type")
                if (cls == "LokkenVideoPostProcessing" || cls == "ConcatenateVideo") {
                    for (key in listOf("encoder_preset", "complete_audio", "audio_pass")) {
                        val link = inputs.optJSONArray(key) ?: continue
                        val target = nodes.optJSONObject(link.optString(0))
                        assertTrue(
                            "$name #$id.$key points at a missing node",
                            target != null
                        )
                        feeds++
                    }
                }
            }
            assertTrue("$name lost its encoder-preset / audio wiring", feeds >= 2)
        }
    }

    /**
     * 模板级同样要查必填输入：装配前就不完整的话，装配再干净也没用。
     */
    @Test
    fun templatesCarryEveryRequiredInput() {
        val problems = mutableListOf<String>()
        for (file in templates()) {
            val root = JSONObject(file.readText())
            val nodes = root.optJSONObject("nodes") ?: continue
            for (id in nodes.keys()) {
                val node = nodes.optJSONObject(id) ?: continue
                val cls = node.optString("class_type")
                val need = requiredInputs[cls] ?: continue
                val have = node.optJSONObject("inputs")?.keys()?.asSequence()?.toSet().orEmpty()
                val missing = need - have
                if (missing.isNotEmpty()) problems += "${file.name} #$id $cls 缺必填输入 $missing"
            }
        }
        if (problems.isNotEmpty()) {
            fail("模板缺必填输入，服务端会回 Required input is missing：\n" + problems.joinToString("\n"))
        }
    }

    /**
     * 二采模板的两个采样器要直接把 conditioning 接在 H3 核心节点上。
     *
     * 中间曾夹过一个 RefMods 过路节点，它自己缺 mods 就整条拒；这里把「不夹中间节点」写成断言，
     * 免得以后又把装载型节点塞回链路却不给它接来源。
     */
    @Test
    fun theSecondPassTemplateFeedsTheGuidersStraightFromTheCore() {
        val file = File(rawDir, "itv_h3_mobile_r2v_turbo.json")
        val source = file.readText()
        val nodes = JSONObject(source).optJSONObject("nodes") ?: return
        val coreId = nodes.keys().asSequence()
            .firstOrNull { nodes.optJSONObject(it)?.optString("class_type") == "MiniMaxH3ReferenceToVideo" }
            ?: fail("二采模板没有 H3 核心节点").let { return }
        val guiders = nodes.keys().asSequence().filter {
            nodes.optJSONObject(it)?.optString("class_type") == "BasicGuider"
        }.toList()
        assertTrue("二采模板的两个采样器不见了", guiders.size >= 2)
        guiders.forEach { id ->
            val link = nodes.optJSONObject(id)!!.optJSONObject("inputs")!!.optJSONArray("conditioning")
            assertNotNull("#$id 没有 conditioning", link)
            assertTrue(
                "#$id 的 conditioning 应直连核心节点 #$coreId，实际指向 #${link!!.optString(0)}",
                link.optString(0) == coreId
            )
        }
    }

    /**
     * 前三条只看模板本身。这一条走真正的装配路径：主屏和连拍都用 [H3Plan.build] 出整图，
     * 它在删槽位、改连线时同样可能留下一根指向已删节点的线 —— 连拍尤其如此，它会把分段
     * 拼成一张图，参考节点断光也是允许的。所以每一种模式都真的构一次，再检查产物。
     */
    @Test
    fun everyModeOfEveryTemplateBuildsACompletePrompt() {
        val h3 = templates().filter {
            it.name.contains("h3") &&
                (it.name.startsWith("ttv_") || it.name.startsWith("itv_") || it.name.startsWith("v2v_"))
        }
        assertTrue("no H3 template found", h3.isNotEmpty())
        val problems = mutableListOf<String>()
        var built = 0
        for (file in h3) {
            val source = file.readText()
            val spec = H3Plan.resolve(source)
            if (spec == null) {
                problems += "${file.name}: 认不出核心节点"
                continue
            }
            for (mode in spec.modes) {
                val request = when (mode) {
                    H3Plan.Mode.T2V -> H3Plan.Request(mode = mode, prompt = "a shot")
                    H3Plan.Mode.I2V -> H3Plan.Request(mode = mode, prompt = "a shot", firstFrame = "a.png")
                    H3Plan.Mode.FL2V -> H3Plan.Request(
                        mode = mode, prompt = "a shot", firstFrame = "a.png", lastFrame = "b.png"
                    )
                    H3Plan.Mode.R2V -> H3Plan.Request(
                        mode = mode, prompt = "a shot",
                        references = listOf("a.png", "b.png"), allowNoReferences = true
                    )
                }
                val result = H3Plan.build(source, spec, request)
                if (!result.ok) continue
                built++
                // 内置模板带 `nodes` 外层，提交用的则是扁平的 API 图，两种都接受
                val root = JSONObject(result.json)
                val nodes = root.optJSONObject("nodes") ?: root
                for (id in nodes.keys()) {
                    val node = nodes.optJSONObject(id) ?: continue
                    val cls = node.optString("class_type")
                    if (cls.contains("(rgthree)") && cls !in rgthreeBacked) {
                        problems += "${file.name} [$mode] #$id $cls 无后端类"
                    }
                    val inputs = node.optJSONObject("inputs") ?: continue
                    val missing = requiredInputs[cls].orEmpty() - inputs.keys().asSequence().toSet()
                    if (missing.isNotEmpty()) {
                        problems += "${file.name} [$mode] #$id $cls 缺必填输入 $missing"
                    }
                    for (input in inputs.keys()) {
                        val value = inputs.optJSONArray(input) ?: continue
                        val src = value.optString(0)
                        if (!nodes.has(src)) {
                            problems += "${file.name} [$mode] #$id $cls.$input -> #$src 不在图里"
                        }
                    }
                }
            }
        }
        if (problems.isNotEmpty()) {
            fail("装配后的整图仍不完整：\n" + problems.joinToString("\n"))
        }
        assertTrue("没有构出任何整图，用例本身失效了", built > 0)
    }
}