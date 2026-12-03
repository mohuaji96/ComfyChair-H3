package sh.hnet.comfychair.workflow

import sh.hnet.comfychair.R
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract of the two workflows that are actually used, read from the files shipped in `res/raw`.
 * Nothing here talks to a server: this is the static half of the acceptance list, and it fails
 * loudly if a future edit starts writing a value that the workflow does not read.
 */
class H3PlanTest {

    private fun raw(name: String) = File("src/main/res/raw/$name").readText()

    private val frames = raw("ttv_h3_mobile_frames.json")
    private val r2v = raw("itv_h3_mobile_r2v.json")

    @Test
    fun framesTemplateServesThreeModes() {
        val spec = H3Plan.resolve(frames)!!
        assertEquals(listOf(H3Plan.Mode.T2V, H3Plan.Mode.I2V, H3Plan.Mode.FL2V), spec.modes)
        assertEquals("MiniMaxH3ImageToVideo", spec.coreClass)
        assertTrue(spec.supportsFrames)
        assertFalse(spec.supportsReferences)
    }

    @Test
    fun framesTemplateBindsTheRealNodes() {
        val spec = H3Plan.resolve(frames)!!
        // Steps come from the BasicScheduler that feeds the sampler, not from a look-alike node.
        assertEquals(8, spec.steps?.steps)
        assertEquals("steps", spec.steps?.input)
        assertEquals(6.0, spec.duration?.seconds ?: 0.0, 0.001)
        assertNotNull("duration must carry its frames expression", spec.duration?.expression)
        assertEquals(0.5, spec.resolution?.megapixels ?: 0.0, 0.001)
        assertTrue(spec.resolution!!.aspectRatio.startsWith("16:9"))
        assertEquals(32, spec.resolution?.multiple)
        assertEquals(24, spec.fps)
        assertNotNull(spec.prompt)
        assertNotNull(spec.unet)
    }

    @Test
    fun bothLoraLoadersShipBlankAndThePowerSlotStaysVisible() {
        val spec = H3Plan.resolve(frames)!!
        assertEquals(2, spec.loras.size)
        // 模板不再预选文件，但槽要留着，界面才有地方让用户挑。
        assertTrue("LoRA 槽不该再预选文件", spec.loras.all { it.file.isBlank() })
        val power = spec.loras.single { it.isPowerSlot }
        assertEquals("lora_1", power.entryKey)
        assertTrue(power.enabled)
        assertEquals(1.0, power.strength, 0.001)
    }

    @Test
    fun r2vTemplateBindsNineReferenceSlotsAndTenSeconds() {
        val spec = H3Plan.resolve(r2v)!!
        assertEquals(listOf(H3Plan.Mode.R2V), spec.modes)
        assertEquals("MiniMaxH3ReferenceToVideo", spec.coreClass)
        // The template wires ref_image_0..8; the count is read from the file, never assumed.
        assertEquals((0..8).toList(), spec.refIndices)
        assertEquals(8, spec.steps?.steps)
        assertEquals(10.0, spec.duration?.seconds ?: 0.0, 0.001)
        assertEquals(0.4, spec.resolution?.megapixels ?: 0.0, 0.001)
    }

    @Test
    fun t2vSubmitsNeitherFrame() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(mode = H3Plan.Mode.T2V))
        assertTrue(out.errors.toString(), out.ok)
        val core = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertFalse(core.has("first_frame"))
        assertFalse(core.has("last_frame"))
        // The template itself is untouched: both frames are still wired in the source.
        val originalCore = H3Plan.nodes(JSONObject(frames)).getJSONObject(spec.coreId)
            .getJSONObject("inputs")
        assertTrue(originalCore.has("first_frame") && originalCore.has("last_frame"))
    }

    @Test
    fun i2vSubmitsOnlyTheFirstFrame() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(mode = H3Plan.Mode.I2V, firstFrame = "a.png"))
        assertTrue(out.errors.toString(), out.ok)
        val core = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertTrue(core.has("first_frame"))
        assertFalse(core.has("last_frame"))
        val loadImage = JSONObject(out.json).getJSONObject(core.getJSONArray("first_frame").getString(0))
        assertEquals("a.png", loadImage.getJSONObject("inputs").getString("image"))
    }

    @Test
    fun fl2vSubmitsBothFramesIndependently() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec,
            H3Plan.Request(mode = H3Plan.Mode.FL2V, firstFrame = "f.png", lastFrame = "l.png"))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        val firstId = core.getJSONArray("first_frame").getString(0)
        val lastId = core.getJSONArray("last_frame").getString(0)
        assertTrue("the two frames must not share one loader", firstId != lastId)
        assertEquals("f.png", doc.getJSONObject(firstId).getJSONObject("inputs").getString("image"))
        assertEquals("l.png", doc.getJSONObject(lastId).getJSONObject("inputs").getString("image"))
    }

    @Test
    fun modeTheWorkflowCannotRunIsRejected() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(mode = H3Plan.Mode.R2V, references = listOf("a.png")))
        assertFalse("the frames template has no reference inputs", out.ok)
    }

    @Test
    fun clearingTheUploadKeepsTheTemplatesOwnImage() {
        val spec = H3Plan.resolve(frames)!!
        // No upload for I2V: the template's own first-frame wire is what gets submitted, so the
        // mode is still valid instead of silently producing a text-only video.
        val out = H3Plan.build(frames, spec, H3Plan.Request(mode = H3Plan.Mode.I2V))
        assertTrue(out.errors.toString(), out.ok)
        assertTrue(JSONObject(out.json).getJSONObject(spec.coreId)
            .getJSONObject("inputs").has("first_frame"))
    }

    @Test
    fun referenceOrderIsTheSlotOrderAndExtraSlotsAreDropped() {
        val spec = H3Plan.resolve(r2v)!!
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, references = listOf("one.png", "two.png")))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        assertEquals("one.png", doc.getJSONObject(core.getJSONArray("ref_images.ref_image_0").getString(0))
            .getJSONObject("inputs").getString("image"))
        assertEquals("two.png", doc.getJSONObject(core.getJSONArray("ref_images.ref_image_1").getString(0))
            .getJSONObject("inputs").getString("image"))
        assertFalse("a third image must not survive a two-image request",
            core.has("ref_images.ref_image_2"))
    }

    @Test
    fun anEmptyReferenceListIsRefusedUnlessTheCallerSaysItIsATextRun() {
        val spec = H3Plan.resolve(r2v)!!
        val refused = H3Plan.build(r2v, spec, H3Plan.Request(mode = H3Plan.Mode.R2V))
        assertFalse("the studio still needs one picture", refused.ok)

        // 连拍里「这一段不带图」就是这么跑的：参考节点全部断开，和电脑端手动禁用一样。
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, allowNoReferences = true, prompt = "a quiet street"))
        assertTrue(out.errors.toString(), out.ok)
        val core = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        val leftovers = core.keys().asSequence().filter { it.startsWith("ref_images.") }.toList()
        assertEquals("every reference socket is cut", emptyList<String>(), leftovers)
    }

    @Test
    fun nineReferencesFillEveryWiredSlotAndLeaveNoOrphanLoader() {
        val spec = H3Plan.resolve(r2v)!!
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V,
            prompt = (1..9).joinToString(" ") { "<Picture $it>" },
            references = (1..9).map { "p$it.png" }
        ))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        (0..8).forEach { i ->
            assertTrue("ref_image_$i missing", core.has("ref_images.ref_image_$i"))
            val loader = doc.getJSONObject(core.getJSONArray("ref_images.ref_image_$i").getString(0))
            assertEquals("p${i + 1}.png", loader.getJSONObject("inputs").getString("image"))
        }
        val loaders = doc.keys().asSequence()
            .count { doc.getJSONObject(it).optString("class_type") == "LoadImage" }
        assertEquals("every wired loader is used, none is left over", 9, loaders)
    }

    @Test
    fun stepsDurationAndRatioLandOnTheNodesThatAreRead() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V, steps = 8, seconds = 10.0, ratio = "9:16", megapixels = 0.6))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        assertEquals(8, doc.getJSONObject(spec.steps!!.nodeId).getJSONObject("inputs").getInt("steps"))
        assertEquals(10.0, doc.getJSONObject(spec.duration!!.nodeId).getJSONObject("inputs").getDouble("value"), 0.001)
        val res = doc.getJSONObject(spec.resolution!!.nodeId).getJSONObject("inputs")
        assertEquals("9:16 (Portrait Widescreen)", res.getString("aspect_ratio"))
        assertEquals(0.6, res.getDouble("megapixels"), 0.001)
        // The frames expression is the workflow's own; it must still be there and still used.
        val framesNode = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
            .getJSONArray("length").getString(0)
        assertTrue(doc.getJSONObject(framesNode).getString("class_type") == "ComfyMathExpression")
    }

    @Test
    fun customSizeBypassesTheRatioSelectorOnTheCopyOnly() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V, customWidth = 1000, customHeight = 700))
        assertTrue(out.errors.toString(), out.ok)
        val core = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertEquals(992, core.getInt("width"))   // snapped to 32
        assertEquals(704, core.getInt("height"))
        val originalCore = H3Plan.nodes(JSONObject(frames)).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertTrue("the source keeps its links", originalCore.get("width") is org.json.JSONArray)
    }

    @Test
    fun switchingTheBuiltInLoraOffDropsItFromThePrompt() {
        val spec = H3Plan.resolve(frames)!!
        val plain = spec.loras.first { !it.isPowerSlot }
        val picked = "H3/picked.safetensors"

        val off = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V,
            loras = listOf(H3Plan.LoraEdit(plain.id, picked, plain.strength, false))
        ), emptyList())
        assertTrue(off.errors.toString(), off.ok)
        // 关掉＝整颗摘掉：写 0 只是「不生效」，文件名还留在图里，读不读取决于服务器实现。
        assertFalse("关掉的 LoRA 不该留在图里", JSONObject(off.json).has(plain.nodeId))

        val on = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V,
            loras = listOf(H3Plan.LoraEdit(plain.id, picked, plain.strength, true))
        ), emptyList())
        assertTrue(on.errors.toString(), on.ok)
        val onInputs = JSONObject(on.json).getJSONObject(plain.nodeId).getJSONObject("inputs")
        assertEquals(picked, onInputs.getString("lora_name"))
        assertEquals(plain.strength, onInputs.getDouble("strength_model"), 0.0001)
    }

    /**
     * rgthree 的多槽加载器每个条目自带 `on`，光改 strength 不算关。
     * 这条以前丢过：开关在界面上拨了，提交出去的图里 `on` 还是 true。
     */
    @Test
    fun switchingAPowerLoraSlotOffWritesTheOnFlag() {
        val spec = H3Plan.resolve(frames)!!
        val slot = spec.loras.first { it.isPowerSlot }
        val key = slot.entryKey!!

        fun entry(enable: Boolean): JSONObject {
            // 模板不再预选文件，打开这一槽必须同时给个文件，否则等价于空槽。
            val out = H3Plan.build(frames, spec, H3Plan.Request(
                mode = H3Plan.Mode.T2V,
                loras = listOf(H3Plan.LoraEdit(slot.id, "H3/picked.safetensors", 0.6, enable))
            ), emptyList())
            assertTrue(out.errors.toString(), out.ok)
            return JSONObject(out.json).getJSONObject(slot.nodeId)
                .getJSONObject("inputs").getJSONObject(key)
        }

        assertFalse("关掉的槽必须把 on 写成 false", entry(false).getBoolean("on"))
        assertTrue("打开的槽必须把 on 写回 true", entry(true).getBoolean("on"))
        // 强度是独立的一格：关掉只是不参与，不该把用户填的数字抹掉。
        assertEquals("关闭不能改掉强度", 0.6, entry(false).getDouble("strength"), 0.0001)
        assertEquals("开启沿用用户填的强度", 0.6, entry(true).getDouble("strength"), 0.0001)
    }

    /** 双强度加载器（LoraLoader）关掉时整颗摘掉，文本编码器那一半也不会漏在图上。 */
    @Test
    fun switchingADualStrengthLoraOffDropsTheWholeNode() {
        val doc = JSONObject(frames)
        val plain = H3Plan.resolve(frames)!!.loras.first { !it.isPowerSlot }
        val node = H3Plan.nodes(doc).getJSONObject(plain.nodeId)
        node.put("class_type", "LoraLoader")
        node.getJSONObject("inputs").put("strength_clip", 0.8)
        val spec = H3Plan.resolve(doc.toString())!!
        val slot = spec.loras.first { it.nodeId == plain.nodeId }
        val picked = "H3/picked.safetensors"

        fun build(enable: Boolean) = H3Plan.build(doc.toString(), spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V,
            loras = listOf(H3Plan.LoraEdit(slot.id, picked, 0.7, enable))
        ), emptyList())

        val off = build(false)
        assertTrue(off.errors.toString(), off.ok)
        assertFalse("关掉后 strength_clip 那一半也不该留着", JSONObject(off.json).has(slot.nodeId))

        val on = build(true)
        assertTrue(on.errors.toString(), on.ok)
        val ins = JSONObject(on.json).getJSONObject(slot.nodeId).getJSONObject("inputs")
        assertEquals("开启写入用户强度", 0.7, ins.getDouble("strength_model"), 0.0001)
        assertEquals("开启不动模板自带的 clip 强度", 0.8, ins.getDouble("strength_clip"), 0.0001)
    }

    /** 读一份提交图里 VRAM_Debug 三格的实际布尔值（跟着链接找源头）。 */
    private fun vramCells(json: String): List<Any?> {
        val n = H3Plan.nodes(JSONObject(json))
        val id = n.keys().asSequence().first { n.getJSONObject(it).optString("class_type") == "VRAM_Debug" }
        val ins = n.getJSONObject(id).getJSONObject("inputs")
        return listOf("empty_cache", "gc_collect", "unload_all_models").map { cell ->
            val raw = ins.opt(cell)
            if (raw is org.json.JSONArray) {
                n.getJSONObject(raw.getString(0)).getJSONObject("inputs").opt("value")
            } else raw
        }
    }

    /**
     * 「释放显存 / 清理缓存」在界面上是一个开关，落到图上必须是三格一起动。
     * 这行以前根本没暴露：VRAM_Debug 不在字段表里，它的三格又都是链接，
     * 通用循环按「值必须是字面量」把整行跳过了。
     */
    @Test
    fun theVramSwitchIsOneSwitchAndMovesAllThreeCellsTogether() {
        val names = listOf(
            "itv_h3_mobile_eros_ref.json", "itv_h3_mobile_eros_frames.json",
            "itv_h3_mobile_r2v_turbo.json", "itv_h3_mobile_guide_turbo.json",
            "ttv_h3_mobile_frames.json"
        )
        for (name in names) {
            val source = raw(name)
            val spec = H3Plan.resolve(source)
            assertNotNull("$name 必须能解析", spec)
            val vram = spec!!.vram
            assertNotNull("$name 必须识别出释放显存开关", vram)
            val key = "${vram!!.nodeId}:empty_cache"
            val extra = spec.extras.firstOrNull { it.key == key }
            assertNotNull("$name 的开关必须出现在高级设置里", extra)
            assertTrue("$name 的开关必须渲染成 Switch", extra!!.isSwitch)
            assertTrue("$name 的开关必须落在加速板上", extra.accel)
            assertFalse("$name 的开关不能隐藏", extra.hidden)
            assertTrue("$name 的默认值必须是开", vram.enabled)

            val mode = spec.modes.first()
            val refs = if (H3Plan.Mode.R2V in spec.modes) listOf("a.png") else emptyList()
            fun build(extras: Map<String, Any>) = H3Plan.build(
                source, spec,
                H3Plan.Request(mode = mode, references = refs, allowNoReferences = true, extras = extras)
            )

            val off = build(mapOf(key to false))
            assertTrue("$name 关闭时必须能构建: " + off.errors, off.ok)
            assertEquals("$name 关闭后三格必须都是 false", listOf(false, false, false), vramCells(off.json))

            val on = build(mapOf(key to true))
            assertTrue("$name 打开时必须能构建: " + on.errors, on.ok)
            assertEquals("$name 打开后三格必须都是 true", listOf(true, true, true), vramCells(on.json))

            // 不传就是不碰：模板自己写的是 true，行为与升级前一致。
            val untouched = build(emptyMap())
            assertTrue("$name 不带开关时必须能构建", untouched.ok)
            assertEquals("$name 不带开关时保持模板自带值", listOf(true, true, true), vramCells(untouched.json))
        }
    }

    @Test
    fun extraLoraChainIsAppendedAfterTheWorkflowsOwnLoaders() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V,
            extraLoras = listOf(
                H3Plan.LoraAdd("a.safetensors", 0.7),
                H3Plan.LoraAdd("b.safetensors", 1.0)
            )
        ), emptyList())
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val byName = doc.keys().asSequence().mapNotNull { id ->
            val node = doc.optJSONObject(id) ?: return@mapNotNull null
            if (node.optString("class_type") != "LoraLoaderModelOnly") return@mapNotNull null
            node.getJSONObject("inputs").optString("lora_name") to id
        }.toMap()
        val aId = byName["a.safetensors"]
        val bId = byName["b.safetensors"]
        assertNotNull("first extra LoRA must exist", aId)
        assertNotNull("second extra LoRA must exist", bId)
        // a hangs off the workflow's own last loader, b hangs off a.
        assertEquals("1050", doc.getJSONObject(aId!!).getJSONObject("inputs").getJSONArray("model").getString(0))
        assertEquals(aId, doc.getJSONObject(bId!!).getJSONObject("inputs").getJSONArray("model").getString(0))
        assertEquals(0.7, doc.getJSONObject(aId).getJSONObject("inputs").getDouble("strength_model"), 0.0001)

        // Whatever consumed the old tail now consumes b.
        val original = H3Plan.nodes(JSONObject(frames))
        val consumers = original.keys().asSequence().filter { id ->
            val ins = original.optJSONObject(id)?.optJSONObject("inputs") ?: return@filter false
            ins.keys().asSequence().any { k ->
                (ins.opt(k) as? org.json.JSONArray)?.optString(0) == "1050"
            }
        }.toList()
        assertTrue(consumers.isNotEmpty())
        consumers.forEach { id ->
            val ins = doc.getJSONObject(id).getJSONObject("inputs")
            ins.keys().asSequence().forEach { k ->
                val link = ins.opt(k) as? org.json.JSONArray ?: return@forEach
                if (link.optString(0) == bId) return@forEach
            }
            assertTrue("$id should now read $bId", ins.keys().asSequence().any { k ->
                (ins.opt(k) as? org.json.JSONArray)?.optString(0) == bId
            })
        }
        // And the file on disk is untouched.
        assertFalse(File("src/main/res/raw/ttv_h3_mobile_frames.json").readText().contains("b.safetensors"))
    }

    @Test
    fun alignmentMultipleCanBeOverridden() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V, ratio = "16:9", megapixels = 0.5, multiple = 64
        ), emptyList())
        assertTrue(out.ok)
        val rs = spec.resolution!!
        assertEquals(64, JSONObject(out.json).getJSONObject(rs.nodeId)
            .getJSONObject("inputs").getInt("multiple"))
    }

    /**
     * The four templates keep their seed on three different nodes, and the Turbo pair uses one
     * whose class name never appeared in the old lookup table. Recognising the cell by its input
     * name is what makes all four — and any imported workflow — end up with a seed row.
     */
    @Test
    fun everyTemplateExposesASeedWhicheverNodeCarriesIt() {
        for (name in listOf(
            "ttv_h3_mobile_frames.json",
            "itv_h3_mobile_r2v.json",
            "itv_h3_mobile_r2v_turbo.json",
            "itv_h3_mobile_guide_turbo.json"
        )) {
            val spec = H3Plan.resolve(raw(name))
            assertNotNull(name, spec)
            val seeds = spec!!.extras.filter { it.input in H3Seed.INPUTS }
            assertTrue(name, seeds.isNotEmpty())
            // A cell fed by a link is skipped: the number lives on the node that feeds it.
            assertTrue(name, seeds.none { it.value is org.json.JSONArray })
        }
    }

    /**
     * Custom width and height used to be snapped to a literal 32 while the alignment cell was
     * ignored entirely, so the number on screen never reached the payload.
     */
    @Test
    fun customSizeFollowsTheAlignmentMultiple() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V, customWidth = 1000, customHeight = 600, multiple = 16
        ), emptyList())
        assertTrue(out.errors.toString(), out.ok)
        val inputs = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertEquals(0, inputs.getInt("width") % 16)
        assertEquals(0, inputs.getInt("height") % 16)
        // Rounded to the nearest multiple, not truncated: 1000 → 1008 and 600 → 608.
        assertEquals(1008, inputs.getInt("width"))
        assertEquals(608, inputs.getInt("height"))
    }

    @Test
    fun clipAndBothVaesAreBoundForTheModelCard() {
        val spec = H3Plan.resolve(frames)!!
        assertEquals("clip_name", spec.clip?.input)
        assertEquals("vae_name", spec.videoVae?.input)
        assertEquals("vae_name", spec.audioVae?.input)
        assertTrue(spec.videoVae!!.fileName.contains("minimax_h3_video_vae"))
        assertTrue(spec.audioVae!!.fileName.contains("audio_vae"))
        // The audio VAE of this template lives on the audio decoder, not on the core input.
        assertTrue(spec.audioVae!!.nodeId != spec.coreId)
        // Bound model cells must not be duplicated in advanced settings.
        assertTrue(spec.extras.none { it.input in setOf("unet_name", "clip_name", "vae_name", "lora_name") })

        // The reference template wires the audio VAE on the core itself.
        val r2vSpec = H3Plan.resolve(r2v)!!
        assertNotNull(r2vSpec.audioVae)
        assertTrue(r2vSpec.audioVae!!.fileName.contains("audio_vae"))
    }

    @Test
    fun advancedParametersComeFromTheFileAndWriteBackToTheSameCell() {
        val spec = H3Plan.resolve(frames)!!
        val labels = spec.extras.map { it.label }
        assertTrue(labels.toString(), labels.any { it.contains("Scheduler") })
        assertTrue(labels.toString(), labels.any { it.contains("Denois") })
        assertTrue(labels.toString(), labels.any { it.contains("Sampler") })
        assertTrue(labels.toString(), labels.any { it.contains("帧率") })
        val scheduler = spec.extras.single { it.input == "scheduler" }
        assertEquals("beta", scheduler.value)

        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V, extras = mapOf(scheduler.key to "karras")))
        assertTrue(out.errors.toString(), out.ok)
        assertEquals("karras", JSONObject(out.json).getJSONObject(scheduler.nodeId)
            .getJSONObject("inputs").getString("scheduler"))
    }

    @Test
    fun framesExpressionMatchesSixSeconds() {
        val spec = H3Plan.resolve(frames)!!
        assertEquals(158, spec.frameCount)
        assertEquals(243, ComfyExpr.frames(spec.duration!!.expression, 10.0))
    }

    @Test
    fun unknownExpressionYieldsNullInsteadOfAGuess() {
        assertNull(ComfyExpr.evaluate("a +", mapOf("a" to 1.0)))
        assertNull(ComfyExpr.frames(null, 3.0))
        assertEquals(2.0, ComfyExpr.evaluate("round(1.5)", emptyMap())!!, 0.0001) // Python ties-to-even
        assertEquals(0.0, ComfyExpr.evaluate("round(0.5)", emptyMap())!!, 0.0001)
        assertEquals(14.0, ComfyExpr.evaluate("(5 - 8) % 17", emptyMap())!!, 0.0001)
        assertEquals(15.0, ComfyExpr.evaluate("100 // 7 + 1", emptyMap())!!, 0.0001)
    }
    // ---- one window for T2V / I2V / FL2V

    @Test
    fun framesWindowDerivesTheModeFromWhatIsFilled() {
        assertEquals(H3Plan.Mode.T2V, H3Plan.Mode.forFrames(null, null))
        assertEquals(H3Plan.Mode.T2V, H3Plan.Mode.forFrames("", "  "))
        assertEquals(H3Plan.Mode.I2V, H3Plan.Mode.forFrames("a.png", null))
        assertEquals(H3Plan.Mode.I2V, H3Plan.Mode.forFrames("a.png", ""))
        assertEquals(H3Plan.Mode.FL2V, H3Plan.Mode.forFrames("a.png", "b.png"))
        // A tail without a head stays FL2V so `build` can report what is missing.
        assertEquals(H3Plan.Mode.FL2V, H3Plan.Mode.forFrames(null, "b.png"))
    }

    @Test
    fun theThreeFrameModesShareOneAreaAndR2vStaysSeparate() {
        assertEquals(H3Plan.Area.FRAMES, H3Plan.Mode.T2V.area)
        assertEquals(H3Plan.Area.FRAMES, H3Plan.Mode.I2V.area)
        assertEquals(H3Plan.Area.FRAMES, H3Plan.Mode.FL2V.area)
        assertEquals(H3Plan.Area.R2V, H3Plan.Mode.R2V.area)
        assertEquals(2, H3Plan.Area.entries.size)
    }

    // ---- orphan pruning

    @Test
    fun textToVideoSubmitsNoImageLoaderAtAll() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.T2V, prompt = "a cat", references = emptyList()))
        assertTrue(out.errors.toString(), out.ok)
        val nodes = JSONObject(out.json)
        val classes = nodes.keys().asSequence().map {
            nodes.getJSONObject(it).getString("class_type")
        }.toList()
        // The template ships two LoadImage nodes with the author's own filenames. They are
        // unreachable in T2V, and an unreachable node is never validated — but pruning removes
        // the trap instead of relying on that.
        assertFalse(classes.toString(), classes.contains("LoadImage"))
        assertTrue(classes.toString(), classes.contains("MiniMaxH3ImageToVideo"))
    }

    @Test
    fun imageToVideoKeepsOnlyTheFirstFrameLoader() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.I2V, prompt = "a cat", firstFrame = "head.png"))
        assertTrue(out.errors.toString(), out.ok)
        val nodes = JSONObject(out.json)
        val images = nodes.keys().asSequence()
            .map { nodes.getJSONObject(it) }
            .filter { it.getString("class_type") == "LoadImage" }
            .map { it.getJSONObject("inputs").getString("image") }
            .toList()
        assertEquals(listOf("head.png"), images)
    }

    @Test
    fun firstAndLastFrameBothSurviveWhenBothAreGiven() {
        val spec = H3Plan.resolve(frames)!!
        val out = H3Plan.build(frames, spec, H3Plan.Request(
            mode = H3Plan.Mode.FL2V, prompt = "a cat",
            firstFrame = "head.png", lastFrame = "tail.png"))
        assertTrue(out.errors.toString(), out.ok)
        val nodes = JSONObject(out.json)
        val images = nodes.keys().asSequence()
            .map { nodes.getJSONObject(it) }
            .filter { it.getString("class_type") == "LoadImage" }
            .map { it.getJSONObject("inputs").getString("image") }
            .sorted()
            .toList()
        assertEquals(listOf("head.png", "tail.png"), images)
    }

    @Test
    fun referenceCountFollowsWhatIsActuallySubmitted() {
        val spec = H3Plan.resolve(r2v)!!
        val two = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, prompt = "<Picture 1> and <Picture 2>",
            references = listOf("a.png", "b.png"), maxReferences = 2))
        assertTrue(two.errors.toString(), two.ok)
        val core = JSONObject(two.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertTrue(core.toString(), core.has("ref_images.ref_image_0"))
        assertTrue(core.toString(), core.has("ref_images.ref_image_1"))
        assertFalse(core.toString(), core.has("ref_images.ref_image_2"))
    }

    // ---- adding a reference never waits on a server that has not answered

    @Test
    fun theTemplatesOwnSlotsNeverAskTheServer() {
        // A cached node definition leaves AutogrowLimits empty, so knownCeiling is 0. The first
        // three slots still have to open the picker, otherwise the page has no way in at all.
        assertEquals(H3Plan.NextRef.Pick(0), H3Plan.nextRefSlot(0, 3, 0))
        assertEquals(H3Plan.NextRef.Pick(1), H3Plan.nextRefSlot(1, 3, 0))
        assertEquals(H3Plan.NextRef.Pick(2), H3Plan.nextRefSlot(2, 3, 0))
    }

    @Test
    fun theFourthSlotAsksOnlyWhenTheCeilingIsUnknown() {
        assertEquals(H3Plan.NextRef.AskServer, H3Plan.nextRefSlot(3, 3, 0))
        assertEquals(H3Plan.NextRef.Pick(3), H3Plan.nextRefSlot(3, 3, 9))
        assertEquals(H3Plan.NextRef.Pick(4), H3Plan.nextRefSlot(4, 3, 9))
        assertEquals(H3Plan.NextRef.AskServer, H3Plan.nextRefSlot(9, 3, 9))
    }

    @Test
    fun aSmallerDeclaredCeilingDoesNotUndercutTheTemplate() {
        // The file already wires three sockets; a server that reports two cannot make slot two
        // illegal, and the workflow's own count wins.
        assertEquals(H3Plan.NextRef.Pick(2), H3Plan.nextRefSlot(2, 3, 2))
    }

    @Test
    fun ratiosAreOrderedWidestToTallestAndCarryChineseLabels() {
        val ratios = H3Resolution.ratios
        assertEquals(8, ratios.size)
        val aspects = ratios.map { it.second.first.toDouble() / it.second.second }
        assertEquals(aspects.sortedDescending(), aspects)
        // Every offered ratio has a gloss, and the label still starts with the value the
        // workflow receives, so a chip can never be mistaken for a different ratio.
        ratios.forEach { (name, _) ->
            assertTrue("every offered ratio needs a gloss", H3Resolution.hasGloss(name))
        }
        assertFalse(H3Resolution.hasGloss("5:4"))
    }

    @Test
    fun everyOfferedRatioSitsOnExactlyOneChipRow() {
        val offered = H3Resolution.ratios.map { it.first }.toSet()
        val described = H3Resolution.commonRatios + H3Resolution.extraRatios
        assertEquals("no ratio appears twice", described.size, described.toSet().size)
        assertEquals("the two rows cover the whitelist exactly", offered, described.toSet())
        assertEquals(6, H3Resolution.commonRatios.size)
        // The three everyday orientations lead: landscape, portrait, square.
        assertEquals(listOf("16:9", "9:16", "1:1"), H3Resolution.commonRatios.take(3))
    }

    // ---- reference audio: wired by the file, submitted only when picked

    @Test
    fun theTemplateExposesThreeStandaloneAudioSockets() {
        val spec = H3Plan.resolve(r2v)!!
        assertTrue("the shipped template wires ref_audios", spec.supportsAudio)
        assertEquals(
            listOf("ref_audios.ref_audio_0", "ref_audios.ref_audio_1", "ref_audios.ref_audio_2"),
            spec.audioSlots.map { it.coreInput }
        )
        // Each slot keeps its own loader, and the filename cell is found by class, not by node id.
        assertEquals(listOf("1066", "1067", "1068"), spec.audioSlots.map { it.nodeId })
        spec.audioSlots.forEach {
            assertEquals("VHS_LoadAudioUpload", it.nodeClass)
            assertEquals("audio", it.fileInput)
            assertEquals(0, it.output)
        }
        // The frames template has no audio socket, so the UI must not offer one.
        assertFalse(H3Plan.resolve(frames)!!.supportsAudio)
    }

    @Test
    fun noAudioPickedLeavesNoAudioLoaderBehind() {
        val spec = H3Plan.resolve(r2v)!!
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, references = listOf("one.png")))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        (0..2).forEach { i ->
            assertFalse("socket $i must not survive an empty pick", core.has("ref_audios.ref_audio_$i"))
        }
        assertFalse("an unused audio loader carries the author's sample and must be pruned",
            doc.keys().asSequence().any {
                doc.getJSONObject(it).optString("class_type") == "VHS_LoadAudioUpload"
            })
    }

    @Test
    fun pickedAudioReplacesTheSampleAndKeepsItsLink() {
        val spec = H3Plan.resolve(r2v)!!
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, references = listOf("one.png"),
            refAudios = listOf("h3_take.m4a")))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        val link = core.getJSONArray("ref_audios.ref_audio_0")
        val loader = doc.getJSONObject(link.getString(0))
        assertEquals("VHS_LoadAudioUpload", loader.getString("class_type"))
        assertEquals("h3_take.m4a", loader.getJSONObject("inputs").getString("audio"))
        assertEquals(0, link.getInt(1))
        // The two sockets nobody filled must be cut, or the template's dead sample would ride
        // along and the server would reject the whole prompt.
        assertFalse(core.has("ref_audios.ref_audio_1"))
        assertFalse(core.has("ref_audios.ref_audio_2"))
        assertEquals(1, doc.keys().asSequence().count {
            doc.getJSONObject(it).optString("class_type") == "VHS_LoadAudioUpload"
        })
        // Images are untouched by the audio pick.
        assertTrue(core.has("ref_images.ref_image_0"))
        assertFalse(core.has("ref_images.ref_image_1"))
    }

    @Test
    fun threeAudiosFillEverySocketInOrder() {
        val spec = H3Plan.resolve(r2v)!!
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, references = listOf("one.png"),
            refAudios = listOf("a1.m4a", "a2.wav", "a3.mp4")))
        assertTrue(out.errors.toString(), out.ok)
        val doc = JSONObject(out.json)
        val core = doc.getJSONObject(spec.coreId).getJSONObject("inputs")
        listOf("a1.m4a", "a2.wav", "a3.mp4").forEachIndexed { i, file ->
            val link = core.getJSONArray("ref_audios.ref_audio_$i")
            val loader = doc.getJSONObject(link.getString(0))
            assertEquals(file, loader.getJSONObject("inputs").getString("audio"))
        }
        assertEquals(3, doc.keys().asSequence().count {
            doc.getJSONObject(it).optString("class_type") == "VHS_LoadAudioUpload"
        })
    }

    @Test
    fun aPartialAudioPickKeepsOnlyTheChosenOnes() {
        val spec = H3Plan.resolve(r2v)!!
        val out = H3Plan.build(r2v, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, references = listOf("one.png"),
            refAudios = listOf("a1.m4a", "a2.wav")))
        assertTrue(out.errors.toString(), out.ok)
        val core = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertTrue(core.has("ref_audios.ref_audio_0"))
        assertTrue(core.has("ref_audios.ref_audio_1"))
        assertFalse("the third socket was never picked", core.has("ref_audios.ref_audio_2"))
    }

    @Test
    fun referenceVideoIsNeverSubmittedEvenWhenTheTemplateWiresIt() {
        // A template that still carries clip sockets would post its author's filename, which the
        // server rejects outright. Dropping the socket is what makes the clip dormant.
        val spec0 = H3Plan.resolve(r2v)!!
        val wired = JSONObject(r2v)
        val core = wired.getJSONObject("nodes").getJSONObject(spec0.coreId).getJSONObject("inputs")
        core.put("ref_videos.ref_video_0", org.json.JSONArray().put("1066").put(0))
        core.put("ref_video_audios.ref_video_audio_0", org.json.JSONArray().put("1066").put(0))
        val source = wired.toString()
        val spec = H3Plan.resolve(source)!!
        val out = H3Plan.build(source, spec, H3Plan.Request(
            mode = H3Plan.Mode.R2V, references = listOf("one.png")))
        assertTrue(out.errors.toString(), out.ok)
        val outCore = JSONObject(out.json).getJSONObject(spec.coreId).getJSONObject("inputs")
        assertFalse(outCore.has("ref_videos.ref_video_0"))
        assertFalse(outCore.has("ref_video_audios.ref_video_audio_0"))
    }

    @Test
    fun turboWorkflowsResolveSuccessfully() {
        val r2vTurbo = raw("itv_h3_mobile_r2v_turbo.json")
        val guideTurbo = raw("itv_h3_mobile_guide_turbo.json")

        val r2vSpec = H3Plan.resolve(r2vTurbo)
        assertNotNull("R2V Turbo 必须能够解析", r2vSpec)
        assertEquals(listOf(H3Plan.Mode.R2V), r2vSpec!!.modes)
        val r2vKeys = r2vSpec.extras.map { it.key }.toSet()
        assertTrue("必须包含二采开关 #94:value", "94:value" in r2vKeys)
        assertTrue("必须包含二采目标像素 #23:value", "23:value" in r2vKeys)
        assertTrue("必须包含二采步数 #102:steps", "102:steps" in r2vKeys)
        assertTrue("必须包含RTX超分倍率 #39:resize_type.scale", "39:resize_type.scale" in r2vKeys)
        assertTrue("必须包含插帧倍数 #173:value", "173:value" in r2vKeys)

        val guideSpec = H3Plan.resolve(guideTurbo)
        assertNotNull("Guide Turbo 必须能够解析", guideSpec)
        assertEquals(listOf(H3Plan.Mode.T2V, H3Plan.Mode.I2V, H3Plan.Mode.FL2V), guideSpec!!.modes)
        val guideKeys = guideSpec.extras.map { it.key }.toSet()
        assertTrue("必须包含二采开关 #94:value", "94:value" in guideKeys)
        assertTrue("必须包含二采目标像素 #23:value", "23:value" in guideKeys)
        assertTrue("必须包含二采步数 #102:steps", "102:steps" in guideKeys)
        assertTrue("必须包含RTX超分倍率 #39:resize_type.scale", "39:resize_type.scale" in guideKeys)

        // 验证步骤解析成功锁定节点 24（一采 8 步）
        assertNotNull("Guide Turbo 的基础步数必须成功解析", guideSpec.steps)
        assertEquals("24", guideSpec.steps!!.nodeId)
        assertEquals(8, guideSpec.steps!!.steps)
        assertTrue("不能有步数不可编辑警告", guideSpec.warnings.none { it.resId == R.string.plan_steps_missing })

        assertNotNull("R2V Turbo 的基础步数必须成功解析", r2vSpec.steps)
        assertEquals("24", r2vSpec.steps!!.nodeId)
        assertEquals(8, r2vSpec.steps!!.steps)
        assertTrue("不能有步数不可编辑警告", r2vSpec.warnings.none { it.resId == R.string.plan_steps_missing })

        // 验证高级设置展示项（非 hidden）中的标签正名
        val visibleLabels = guideSpec.extras.filter { !it.hidden }.map { it.label }
        assertTrue("必须包含一采降噪强度", visibleLabels.contains("一采降噪强度 Denoise"))
        assertTrue("必须包含二采降噪强度", visibleLabels.contains("二采降噪强度 Denoise"))
        assertTrue("必须包含一采采样调度", visibleLabels.contains("一采采样调度 Scheduler"))
        assertTrue("必须包含二采采样调度", visibleLabels.contains("二采采样调度 Scheduler"))
        assertTrue("必须包含胶片颗粒强度", visibleLabels.contains("胶片颗粒强度 (0=关闭)"))
    }

    @Test
    fun wrappedTurboWorkflowsResolveAndBuildSuccessfully() {
        val r2vTurbo = raw("itv_h3_mobile_r2v_turbo.json")
        val wrappedR2v = JSONObject().put("nodes", JSONObject(r2vTurbo)).toString()
        val r2vSpec = H3Plan.resolve(wrappedR2v)
        assertNotNull("被包裹单层 nodes 的 R2V Turbo 必须依然能成功解析", r2vSpec)
        
        val extraMap = r2vSpec!!.extras.associateBy { it.key }
        assertEquals("二采目标像素", extraMap["23:value"]?.label)
        assertEquals("二采跳过开关", extraMap["94:value"]?.label)
        assertEquals("插帧倍数", extraMap["173:value"]?.label)
        assertEquals("RTX 视频超分倍率", extraMap["39:resize_type.scale"]?.label)

        val r2vBuild = H3Plan.build(wrappedR2v, r2vSpec, H3Plan.Request(
            mode = H3Plan.Mode.R2V,
            references = listOf("p1.png", "p2.png", "p3.png"),
            extras = mapOf(
                "23:value" to 0.5,
                "94:value" to false,
                "102:steps" to 3,
                "39:resize_type.scale" to 1.2,
                "173:value" to 1,
                "174:value" to 0.005
            )
        ))
        assertTrue("构建必须成功无错误: " + r2vBuild.errors, r2vBuild.ok)
        val r2vDoc = JSONObject(r2vBuild.json)
        val coreInputs = r2vDoc.getJSONObject(r2vSpec.coreId).getJSONObject("inputs")
        // 这版模板的九个槽全部是参考图（首帧不再占 0 号），三张图按顺序落在 0/1/2；
        // 早先的 Turbo 模板把 ref_image_0 留给首帧，参考图从 1 起，断言也就从 1 起。
        assertEquals("参考槽上限应为九个", 9, H3Plan.refLimit(r2vSpec))
        assertTrue("必须包含ref_image_0", coreInputs.has("ref_images.ref_image_0"))
        assertTrue("必须包含ref_image_1", coreInputs.has("ref_images.ref_image_1"))
        assertTrue("必须包含ref_image_2", coreInputs.has("ref_images.ref_image_2"))
        assertFalse("绝不能留下未使用的ref_image_3", coreInputs.has("ref_images.ref_image_3"))
        assertFalse("绝不能留下未使用的ref_image_8", coreInputs.has("ref_images.ref_image_8"))

        // 九张满载时九个槽全连上，且不报任何错。
        val fullBuild = H3Plan.build(wrappedR2v, r2vSpec, H3Plan.Request(
            mode = H3Plan.Mode.R2V,
            references = (1..9).map { "f$it.png" }
        ))
        assertTrue("九张参考图必须能全部提交: " + fullBuild.errors, fullBuild.ok)
        val fullInputs = JSONObject(fullBuild.json).getJSONObject(r2vSpec.coreId).getJSONObject("inputs")
        (0..8).forEach { i ->
            assertTrue("满载时必须包含ref_image_$i", fullInputs.has("ref_images.ref_image_$i"))
        }
        assertFalse("九槽上限之外不得出现第十槽", fullInputs.has("ref_images.ref_image_9"))
        // 第十张必须被拦在提交前，而不是悄悄覆盖第九张。
        val overBuild = H3Plan.build(wrappedR2v, r2vSpec, H3Plan.Request(
            mode = H3Plan.Mode.R2V,
            references = (1..10).map { "g$it.png" }
        ))
        assertFalse("第十张必须报超出上限", overBuild.ok)

        // 验证核心节点所有的输入连接所指向的节点在图中必须全部真实存在
        for (key in coreInputs.keys()) {
            val link = coreInputs.optJSONArray(key) ?: continue
            val targetId = link.optString(0)
            assertTrue("核心节点引用的节点 #$targetId 必须在图中真实存在，不能悬空", r2vDoc.has(targetId))
        }

        val guideTurbo = raw("itv_h3_mobile_guide_turbo.json")
        val wrappedGuide = JSONObject().put("nodes", JSONObject(guideTurbo)).toString()
        val guideSpec = H3Plan.resolve(wrappedGuide)
        assertNotNull("被包裹单层 nodes 的 Guide Turbo 必须依然能成功解析", guideSpec)
        assertTrue("即使丢掉顶层 modes，识别到 MiniMaxH3AddGuide 也能正确判定支持 T2V", guideSpec!!.modes.contains(H3Plan.Mode.T2V))
        assertTrue("支持 I2V", guideSpec.modes.contains(H3Plan.Mode.I2V))
        assertTrue("支持 FL2V", guideSpec.modes.contains(H3Plan.Mode.FL2V))

        // 1. 测试纯文生模式（T2V）：未提供首尾帧图片
        val t2vBuild = H3Plan.build(wrappedGuide, guideSpec, H3Plan.Request(
            mode = H3Plan.Mode.T2V,
            prompt = "测试纯文生",
            extras = mapOf(
                "23:value" to 1.5,
                "94:value" to false,
                "102:steps" to 4,
                "174:value" to 0.01
            )
        ))
        assertTrue("T2V 构建必须成功无错误: " + t2vBuild.errors, t2vBuild.ok)
        val t2vDoc = JSONObject(t2vBuild.json)
        // 引导器按类名找，不按节点号：换一版模板节点号就变了，按号断言会让测试静默失效。
        fun guidersOf(doc: JSONObject): List<JSONObject> = doc.keys().asSequence()
            .mapNotNull { doc.optJSONObject(it) }
            .filter { it.optString("class_type") == "BasicGuider" }
            .toList()
        fun guidesOf(doc: JSONObject, frameIdx: Int): Set<String> = doc.keys().asSequence()
            .filter { id ->
                val node = doc.optJSONObject(id) ?: return@filter false
                node.optString("class_type") == "MiniMaxH3AddGuide" &&
                    node.optJSONObject("inputs")?.optInt("frame_idx", 999) == frameIdx
            }
            .toSet()
        val t2vCoreInputs = t2vDoc.getJSONObject(guideSpec.coreId).getJSONObject("inputs")
        val t2vGuiders = guidersOf(t2vDoc)
        assertTrue("这个模板必须有引导器", t2vGuiders.isNotEmpty())
        t2vGuiders.forEach { guider ->
            assertEquals("T2V 下引导器必须直连核心（首尾引导全部旁路）", guideSpec.coreId,
                guider.getJSONObject("inputs").getJSONArray("conditioning").getString(0))
        }
        assertFalse("T2V 下不能有 ref_image_0", t2vCoreInputs.has("ref_images.ref_image_0"))
        assertFalse("T2V 下不能有 ref_image_1", t2vCoreInputs.has("ref_images.ref_image_1"))

        // 2. 测试单首帧模式（I2V）：只提供首帧图片
        val i2vBuild = H3Plan.build(wrappedGuide, guideSpec, H3Plan.Request(
            mode = H3Plan.Mode.I2V,
            prompt = "测试单首帧",
            firstFrame = "start_head.png"
        ))
        assertTrue("I2V 构建必须成功无错误: " + i2vBuild.errors, i2vBuild.ok)
        val i2vDoc = JSONObject(i2vBuild.json)
        val headGuides = guidesOf(i2vDoc, 0)
        assertEquals("首引导应有两条（正向与低显存各一）", 2, headGuides.size)
        headGuides.forEach { id ->
            val loader = i2vDoc.getJSONObject(id).getJSONObject("inputs").getJSONArray("image").getString(0)
            assertEquals("首引导读到的必须是用户选的首帧", "start_head.png",
                i2vDoc.getJSONObject(loader).getJSONObject("inputs").getString("image"))
        }
        val i2vTargets = guidersOf(i2vDoc)
            .map { it.getJSONObject("inputs").getJSONArray("conditioning").getString(0) }.toSet()
        assertEquals("I2V 下引导器必须各指到一条首引导（尾引导被旁路）", headGuides, i2vTargets)
        assertFalse("I2V 下不能有 ref_image_1",
            i2vDoc.getJSONObject(guideSpec.coreId).getJSONObject("inputs").has("ref_images.ref_image_1"))

        // 3. 测试首尾帧模式（FL2V）：同时提供首尾帧图片
        val fl2vBuild = H3Plan.build(wrappedGuide, guideSpec, H3Plan.Request(
            mode = H3Plan.Mode.FL2V,
            prompt = "测试首尾帧",
            firstFrame = "start_head.png",
            lastFrame = "end_tail.png"
        ))
        assertTrue("FL2V 构建必须成功无错误: " + fl2vBuild.errors, fl2vBuild.ok)
        val fl2vDoc = JSONObject(fl2vBuild.json)
        val tailGuides = guidesOf(fl2vDoc, -1)
        assertEquals("尾引导应有两条（正向与低显存各一）", 2, tailGuides.size)
        headGuides.forEach { id ->
            val loader = fl2vDoc.getJSONObject(id).getJSONObject("inputs").getJSONArray("image").getString(0)
            assertEquals("首引导读到的必须是首帧", "start_head.png",
                fl2vDoc.getJSONObject(loader).getJSONObject("inputs").getString("image"))
        }
        tailGuides.forEach { id ->
            val loader = fl2vDoc.getJSONObject(id).getJSONObject("inputs").getJSONArray("image").getString(0)
            assertEquals("尾引导读到的必须是尾帧", "end_tail.png",
                fl2vDoc.getJSONObject(loader).getJSONObject("inputs").getString("image"))
        }
        val fl2vTargets = guidersOf(fl2vDoc)
            .map { it.getJSONObject("inputs").getJSONArray("conditioning").getString(0) }.toSet()
        assertEquals("FL2V 下引导器必须各指到一条尾引导（首尾链全保留）", tailGuides, fl2vTargets)
    }
}
