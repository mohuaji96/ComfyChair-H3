package sh.hnet.comfychair

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.model.WorkflowCapabilities
import sh.hnet.comfychair.workflow.ReferenceImages
import java.io.File

/**
 * The built-in workflows as the app sends them: every file reads, every placeholder is one the app fills, every link
 * points at a node that exists, and the Qwen Image 2.1 / MOSS Image workflows offer the reference slots they promise.
 */
class BuiltInWorkflowIntegrityTest {

    private val rawDir = File("src/main/res/raw")
    private val placeholderPattern = Regex("""\{\{(\w+)\}\}""")

    /** Placeholders the app fills or the built-in templates define as their own fields. */
    private val knownPlaceholders = buildSet {
        addAll(listOf(
            "positive_prompt", "negative_prompt", "width", "height", "steps", "cfg", "sampler_name", "scheduler",
            "seed", "noise_seed", "denoise", "batch_size", "megapixels", "length", "frame_rate", "upscale_method",
            "scale_by", "stop_at_clip_layer", "image_filename", "video_filename", "unet_name", "ckpt_name",
            "clip_name", "clip_name1", "clip_name2", "clip_name3", "clip_name4", "vae_name", "lora_name",
            "highnoise_lora_name", "lownoise_lora_name", "highnoise_unet_name", "lownoise_unet_name",
            "text_encoder_name", "latent_upscale_model", "audio_vae_name", "audio"
        ))
        for (i in 1..ReferenceImages.MAX_SLOTS) {
            add("reference_image_$i")
            add("reference_$i")
        }
    }

    private fun rawFiles(): List<File> = rawDir.listFiles { f -> f.extension == "json" }!!.sortedBy { it.name }

    private fun json(name: String): JSONObject = JSONObject(File(rawDir, name).readText())

    private fun placeholdersOf(file: File): Set<String> =
        placeholderPattern.findAll(file.readText()).map { it.groupValues[1] }.toSet()

    private fun capabilitiesOf(file: File): WorkflowCapabilities =
        WorkflowCapabilities.fromPlaceholders(placeholdersOf(file))

    @Test
    fun everyBuiltInWorkflow_readsWithKnownPlaceholdersAndLiveLinks() {
        val files = rawFiles()
        assertTrue("built-in workflows are missing", files.size >= 47)
        val problems = mutableListOf<String>()
        for (file in files) {
            val text = file.readText()
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                problems.add("${file.name}: not JSON (${e.javaClass.simpleName})")
                continue
            }
            if (json.optString("name").isBlank()) problems.add("${file.name}: no name")
            // The H3 built-ins carry their parameters in their own fields, not in a defaults block
            if (json.optJSONObject("defaults") == null && !file.name.contains("_h3_mobile_")) {
                problems.add("${file.name}: no defaults")
            }
            val unknown = placeholdersOf(file) - knownPlaceholders
            if (unknown.isNotEmpty()) problems.add("${file.name}: placeholders the app doesn't fill: $unknown")
            val nodes = json.optJSONObject("nodes")
            if (nodes == null || nodes.length() == 0) {
                problems.add("${file.name}: no nodes")
                continue
            }
            val ids = nodes.keys().asSequence().toSet()
            for (id in ids) {
                val inputs = nodes.optJSONObject(id)?.optJSONObject("inputs") ?: continue
                for (key in inputs.keys()) {
                    val value = inputs.opt(key)
                    if (value is JSONArray && value.length() == 2 && value.opt(0) is String && value.opt(1) is Number) {
                        val target = value.getString(0)
                        if (target !in ids) problems.add("${file.name}: node $id.$key links to missing node $target")
                    }
                }
            }
            if (WorkflowManager.parseWorkflowType(file.nameWithoutExtension) == null) {
                problems.add("${file.name}: type prefix not recognized")
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun everyWorkflowResource_isListedForLoading() {
        // The shrunk release build loads built-ins from the written-out list (reflection over R misses them there):
        // a workflow file without its entry would silently not exist in the app
        // WorkflowManager holds no context here; the list itself is what has to cover every file
        val raw = rawFiles().map { it.nameWithoutExtension }.toSet()
        val listed = WorkflowManager.BUILT_IN_WORKFLOWS.map { it.first }.toSet()
        assertEquals("workflow files not listed: " + (raw - listed), emptySet<String>(), raw - listed)
        assertEquals("listed without a file: " + (listed - raw), emptySet<String>(), listed - raw)
    }

    @Test
    fun newQwenAndMossWorkflows_areBuiltInWithTheirPromises() {
        val expected = mapOf(
            "tti_qwen_image_2_1.json" to Triple("Qwen Image 2.1", WorkflowType.TTI, emptyList<Int>()),
            "tti_qwen_image_2_1_turbo.json" to Triple("Qwen Image 2.1 Turbo", WorkflowType.TTI, emptyList<Int>()),
            "tti_moss_image.json" to Triple("MOSS Image", WorkflowType.TTI, emptyList<Int>()),
            "iti_editing_qwen_image_2_1.json" to Triple("Qwen Image 2.1 Edit", WorkflowType.ITI_EDITING, (1..15).toList()),
            "iti_editing_qwen_image_2_1_turbo.json" to Triple("Qwen Image 2.1 Turbo Edit", WorkflowType.ITI_EDITING, (1..15).toList()),
            "iti_editing_qwen_image_2_1_background_removal.json" to
                    Triple("Qwen Image 2.1 Background Removal", WorkflowType.ITI_EDITING, emptyList<Int>()),
            "iti_editing_moss_image.json" to Triple("MOSS Image Edit", WorkflowType.ITI_EDITING, (1..9).toList())
        )
        for ((fileName, spec) in expected) {
            val file = File(rawDir, fileName)
            assertTrue("$fileName is missing", file.exists())
            val (name, type, slots) = spec
            assertEquals(name, json(fileName).optString("name"))
            assertEquals(type, WorkflowManager.parseWorkflowType(file.nameWithoutExtension))
            val caps = capabilitiesOf(file)
            assertEquals("$fileName reference slots", slots, caps.referenceSlots)
            // Background removal has its instruction fixed in the template: no prompt to write
            if (!fileName.contains("background_removal")) assertTrue("$fileName takes a prompt", caps.hasPositivePrompt)
            assertTrue("$fileName picks its models", caps.hasUnetName && caps.hasClipName && caps.hasVaeName)
            // Every slot is a LoadImage feeding the encoder; none is left as a plain literal
            val text = file.readText()
            for (slot in slots) assertTrue("$fileName slot $slot", text.contains("{{reference_image_$slot}}"))
        }
    }

    @Test
    fun promptAndNegativePromptFollowTheTemplates() {
        // The two turbo workflows and the background removal run without a negative prompt
        assertFalse(capabilitiesOf(File(rawDir, "tti_qwen_image_2_1_turbo.json")).hasNegativePrompt)
        assertFalse(capabilitiesOf(File(rawDir, "iti_editing_qwen_image_2_1_turbo.json")).hasNegativePrompt)
        assertFalse(capabilitiesOf(File(rawDir, "iti_editing_qwen_image_2_1_background_removal.json")).hasNegativePrompt)
        // The regular ones take one
        assertTrue(capabilitiesOf(File(rawDir, "tti_qwen_image_2_1.json")).hasNegativePrompt)
        assertTrue(capabilitiesOf(File(rawDir, "iti_editing_qwen_image_2_1.json")).hasNegativePrompt)
        assertTrue(capabilitiesOf(File(rawDir, "tti_moss_image.json")).hasNegativePrompt)
        assertTrue(capabilitiesOf(File(rawDir, "iti_editing_moss_image.json")).hasNegativePrompt)
    }

    @Test
    fun backgroundRemoval_hasAFixedInstructionAndNoPromptOrReference() {
        val file = File(rawDir, "iti_editing_qwen_image_2_1_background_removal.json")
        val caps = capabilitiesOf(file)
        assertFalse(caps.hasPositivePrompt)
        assertTrue(caps.referenceSlots.isEmpty())
        val text = file.readText()
        assertTrue(text.contains("Remove the background, and output a PNG image"))
        // Keeps the source's own size: resolution 0 and no megapixels/width/height placeholders
        assertFalse(text.contains("{{megapixels}}"))
        assertFalse(text.contains("{{width}}"))
        assertFalse(text.contains("{{height}}"))
    }

    @Test
    fun mossEdit_loadsTheEditLoraAndTheTurboRunsUseTheCustomSampler() {
        assertTrue(File(rawDir, "iti_editing_moss_image.json").readText().contains("\"lora_name\": \"{{lora_name}}\""))
        assertTrue(File(rawDir, "tti_qwen_image_2_1_turbo.json").readText().contains("SamplerCustomAdvanced"))
        assertTrue(File(rawDir, "iti_editing_qwen_image_2_1_turbo.json").readText().contains("SamplerCustomAdvanced"))
    }

    @Test
    fun referenceSlotsOfEveryEditingWorkflow_stayWithinTheCap() {
        for (file in rawFiles()) {
            if (!file.name.startsWith("iti_editing_")) continue
            val slots = capabilitiesOf(file).referenceSlots
            assertTrue("${file.name}: slots above ${ReferenceImages.MAX_SLOTS}", slots.all { it in 1..ReferenceImages.MAX_SLOTS })
            val declared = placeholdersOf(file)
                .mapNotNull { placeholderPattern.matchEntire("{{$it}}") }
                .count { ReferenceImages.isMarker(it.value) || ReferenceImages.slotOf(it.value) != null }
            assertEquals("${file.name}: placeholders read as slots", slots.size, declared)
        }
    }
}
