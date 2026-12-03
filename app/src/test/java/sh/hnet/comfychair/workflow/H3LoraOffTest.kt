package sh.hnet.comfychair.workflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 工作流自带的 LoRA 槽：默认不预选文件，关掉或留着空的都不许被加载。
 *
 * 早先「关掉」只是把 `strength_model` 写 0：节点和文件名还留在图里，读不读这个文件取决于服务器
 * 的实现（ComfyUI 的 `nodes.py` 对强度全 0 会早退，但那是内部细节，换一台没这个早退的服务器就
 * 变成「关了照旧加载」）。现在关掉＝整颗节点摘掉、下游接回上游；空槽同理 —— 而且空的
 * `lora_name` 会被服务器当成「不在可选列表里」直接拒，必须在提交前摘掉。
 */
class H3LoraOffTest {

    private val erosRef = File("src/main/res/raw/itv_h3_mobile_eros_ref.json").readText()

    @Test
    fun anEmptyLoraSlotLeavesTheNodeOutOfThePrompt() {
        val spec = H3Plan.resolve(erosRef)!!
        assertTrue("这个模板应当自带两个 LoRA 槽", spec.loras.size >= 2)
        // 模板里不预选文件，没给文件的槽就是空槽。
        val built = H3Plan.build(erosRef, spec, request(spec, mode = H3Plan.Mode.R2V))
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)
        for (slot in spec.loras) {
            val id = slot.id.substringBefore('/')
            assertFalse("空槽 #$id 不该进图", nodes.has(id))
        }
        // 空的 lora_name 会被服务器当成「不在可选列表里」直接拒，一颗都不许留。
        for (id in nodes.keys()) {
            val node = nodes.optJSONObject(id) ?: continue
            if (node.optString("class_type").startsWith("LoraLoader")) {
                assertTrue("#$id 的 lora_name 是空的", nameOf(nodes, id).orEmpty().isNotBlank())
            }
        }
        assertNoDangling(nodes)
    }

    @Test
    fun aPickedLoraGoesInAndKeepsTheChainOrder() {
        val spec = H3Plan.resolve(erosRef)!!
        val built = H3Plan.build(erosRef, spec, picked(spec, enabled = true))
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)
        val ids = spec.loras.map { it.id.substringBefore('/') }
        for (id in ids) assertEquals(pickedName(id), nameOf(nodes, id))
        // 模板里两个槽是串联的；选上文件之后这条链必须还在，顺序照模板。
        val (up, down) = chainEnds(JSONObject(erosRef).getJSONObject("nodes"), ids)
        assertEquals("$up 应当还给 $down 供 model", up, sourceOf(nodes, down, "model"))
    }

    @Test
    fun turningAWorkflowLoraOffRemovesTheNodeAndRepointsTheChain() {
        val spec = H3Plan.resolve(erosRef)!!
        val ids = spec.loras.map { it.id.substringBefore('/') }

        // 先把两个槽都选上文件，确认原本是串联的。
        val before = JSONObject(H3Plan.build(erosRef, spec, picked(spec, enabled = true)).json)
        val chained = ids.count { id -> sourceOf(before, id, "model") in ids }
        assertTrue("模板里的 LoRA 应当是串联的，实际串了 $chained 个", chained >= 1)

        // 全关：节点消失，且没有任何连线再指向它们。
        val after = JSONObject(H3Plan.build(erosRef, spec, picked(spec, enabled = false)).json)
        for (id in ids) assertFalse("关掉后 #$id 不该还在图里", after.has(id))
        assertNoDangling(after)

        // 模型链必须仍然通：凡是吃 model 的节点，上游都得是留下来的节点。
        var fed = 0
        for (id in after.keys()) {
            val inputs = after.optJSONObject(id)?.optJSONObject("inputs") ?: continue
            val link = inputs.opt("model") as? JSONArray ?: continue
            assertTrue("#$id.model 断链", after.has(link.optString(0)))
            fed++
        }
        assertTrue("关掉后模型链接不上了", fed > 0)
    }

    @Test
    fun turningOnlyOneOffKeepsTheOtherInTheChain() {
        val spec = H3Plan.resolve(erosRef)!!
        // 摘下游那颗：上游留着，下游的消费者应该改吃上游。
        val (keep, drop) = chainEnds(
            JSONObject(erosRef).getJSONObject("nodes"),
            spec.loras.map { it.id.substringBefore('/') }
        )
        // 谁在吃 drop，得在摘掉之前问：摘完就没人认得它了。
        val consumer = dropConsumer(
            JSONObject(H3Plan.build(erosRef, spec, picked(spec, enabled = true)).json), drop
        )
        val built = H3Plan.build(
            erosRef, spec,
            H3Plan.Request(
                mode = H3Plan.Mode.R2V,
                references = listOf("a.png"),
                loras = spec.loras.map {
                    val id = it.id.substringBefore('/')
                    H3Plan.LoraEdit(id = it.id, file = pickedName(id), enabled = id != drop)
                }
            )
        )
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)
        assertTrue("#$keep 应保留", nodes.has(keep))
        assertFalse("#$drop 应摘掉", nodes.has(drop))
        // 下游得接到留下来的那颗上，而不是被摘掉的那颗。
        assertEquals(keep, sourceOf(nodes, consumer, "model"))
        assertNoDangling(nodes)
    }

    @Test
    fun turningEveryWorkflowLoraOffStillAcceptsExtraLoras() {
        val spec = H3Plan.resolve(erosRef)!!
        val built = H3Plan.build(
            erosRef, spec,
            H3Plan.Request(
                mode = H3Plan.Mode.R2V,
                references = listOf("a.png"),
                loras = spec.loras.map { H3Plan.LoraEdit(id = it.id, enabled = false) },
                extraLoras = listOf(H3Plan.LoraAdd(name = "H3/extra.safetensors", strength = 0.7))
            )
        )
        // 自带的槽都摘掉了，尾节点只能落在底模加载器上；找不到就会变成 plan_err_lora_tail。
        assertTrue(built.errors.toString(), built.ok)
        val nodes = JSONObject(built.json)
        val added = nodes.keys().asSequence().filter { nameOf(nodes, it) == "H3/extra.safetensors" }.toList()
        assertEquals("应插入 1 颗外部 LoRA", 1, added.size)
        val upstream = sourceOf(nodes, added[0], "model")
        assertNotNull("外部 LoRA 的 model 必须是连线的", upstream)
        assertTrue("外部 LoRA 接到了不存在的 #$upstream", nodes.has(upstream))
    }

    @Test
    fun templatesShipNoPreselectedLoraFile() {
        val templates = File("src/main/res/raw").listFiles { f -> f.name.contains("_h3_mobile") }.orEmpty()
        assertTrue("没找到 H3 移动端模板", templates.isNotEmpty())
        for (file in templates) {
            // rgthree 多槽加载器的每个条目用 `lora`，单槽加载器用 `lora_name`，两种都得是空的。
            val m = Regex("\"(?:lora_name|lora)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                .findAll(file.readText())
            assertTrue("${file.name} 还预选着 LoRA 文件", m.none { it.groupValues[1].isNotBlank() })
        }
    }

    /** rgthree 的槽摘不掉节点本身，空条目只能靠 `on` 关掉。 */
    @Test
    fun anEmptyPowerLoraEntryIsTurnedOffNotLoaded() {
        val frames = File("src/main/res/raw/ttv_h3_mobile_frames.json").readText()
        val spec = H3Plan.resolve(frames)!!
        val power = spec.loras.single { it.isPowerSlot }
        val built = H3Plan.build(frames, spec, H3Plan.Request(mode = H3Plan.Mode.T2V))
        assertTrue(built.errors.toString(), built.ok)
        val entry = JSONObject(built.json).getJSONObject(power.nodeId)
            .getJSONObject("inputs").getJSONObject(power.entryKey!!)
        assertFalse("空条目必须把 on 关掉", entry.getBoolean("on"))
        assertEquals("", entry.optString("lora"))
    }

    /** 两份 4 步模板去掉加速 LoRA 之后，默认步数得跟着抬到 8。 */
    @Test
    fun theTwoFourStepTemplatesNowDefaultToEightSteps() {
        for (name in listOf("itv_h3_mobile_r2v.json", "ttv_h3_mobile_frames.json")) {
            val text = File("src/main/res/raw/$name").readText()
            val steps = Regex("\"steps\"\\s*:\\s*(-?\\d+)").findAll(text).map { it.groupValues[1] }.toList()
            assertEquals("$name 的默认步数", listOf("8"), steps)
        }
    }

    private fun pickedName(id: String) = "H3/picked-$id.safetensors"

    /**
     * 模板里这条 LoRA 链的两端：下游是「把另一颗 LoRA 当 model 源」的那颗，上游是它吃的那颗。
     * 按连线判方向，不按 `spec.loras` 的排列顺序猜。
     */
    private fun chainEnds(nodes: JSONObject, ids: List<String>): Pair<String, String> {
        val down = ids.firstOrNull { id ->
            val src = (nodes.optJSONObject(id)?.optJSONObject("inputs")?.opt("model") as? JSONArray)
                ?.optString(0)
            src != null && src in ids
        } ?: throw AssertionError("模板里的 LoRA 不是串联的：$ids")
        val up = (nodes.optJSONObject(down)?.optJSONObject("inputs")?.opt("model") as? JSONArray)
            ?.optString(0) ?: throw AssertionError("#$down 没有 model 连线")
        return up to down
    }

    private fun picked(spec: H3Plan.Spec, enabled: Boolean) = H3Plan.Request(
        mode = H3Plan.Mode.R2V,
        references = listOf("a.png"),
        loras = spec.loras.map {
            H3Plan.LoraEdit(id = it.id, file = pickedName(it.id.substringBefore('/')), enabled = enabled)
        }
    )

    private fun request(spec: H3Plan.Spec, mode: H3Plan.Mode) = H3Plan.Request(
        mode = mode,
        references = listOf("a.png"),
        loras = spec.loras.map { H3Plan.LoraEdit(id = it.id) }
    )

    private fun nameOf(nodes: JSONObject, id: String): String? =
        nodes.optJSONObject(id)?.optJSONObject("inputs")?.optString("lora_name")

    private fun sourceOf(nodes: JSONObject, id: String, key: String): String? =
        (nodes.optJSONObject(id)?.optJSONObject("inputs")?.opt(key) as? JSONArray)?.optString(0)

    /** 摘掉 [drop] 之后，原本吃它的节点应该改吃留下来的那颗。 */
    private fun dropConsumer(nodes: JSONObject, drop: String): String {
        for (id in nodes.keys()) {
            val inputs = nodes.optJSONObject(id)?.optJSONObject("inputs") ?: continue
            for (key in inputs.keys()) {
                if ((inputs.opt(key) as? JSONArray)?.optString(0) == drop) return id
            }
        }
        throw AssertionError("摘掉 #$drop 之后没人接回上游")
    }

    private fun assertNoDangling(nodes: JSONObject) {
        for (id in nodes.keys()) {
            val inputs = nodes.optJSONObject(id)?.optJSONObject("inputs") ?: continue
            for (key in inputs.keys()) {
                val src = (inputs.opt(key) as? JSONArray)?.optString(0) ?: continue
                assertTrue("#$id.$key 指向不存在的 #$src", nodes.has(src))
            }
        }
    }
}
