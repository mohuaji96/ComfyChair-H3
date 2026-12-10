package sh.hnet.comfychair.workflow

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TakeoverValuesTest {

    private fun node(id: String, classType: String, vararg inputs: Pair<String, InputValue>) = WorkflowNode(
        id = id, classType = classType, title = classType, category = NodeCategory.OTHER,
        inputs = linkedMapOf(*inputs), templateInputKeys = emptySet()
    )

    @Test
    fun aRatioGivesBothSidesRoundedToTheNodesStep() {
        val size = node(
            "76", "GoohaiRatioAndResolution",
            "比例" to InputValue.Literal("9:16"),
            "模式" to InputValue.Literal("固定短边"),
            "固定边像素" to InputValue.Literal(1080),
            "长边最小" to InputValue.Literal(512),
            "长边最大" to InputValue.Literal(2048),
            "倍数取整" to InputValue.Literal(16)
        )
        assertEquals(1072, TakeoverValues.deriveFrom(size, "width"))
        assertEquals(1920, TakeoverValues.deriveFrom(size, "height"))
    }

    @Test
    fun aLongEdgeModeFixesTheLongerSide() {
        val size = node(
            "76", "GoohaiRatioAndResolution",
            "比例" to InputValue.Literal("9:16"),
            "模式" to InputValue.Literal("固定长边"),
            "固定边像素" to InputValue.Literal(1920),
            "倍数取整" to InputValue.Literal(16)
        )
        assertEquals(1072, TakeoverValues.deriveFrom(size, "width"))
        assertEquals(1920, TakeoverValues.deriveFrom(size, "height"))
    }

    @Test
    fun aNumberUnderItsOwnNameIsTheStart() {
        val sampler = node("73", "KSamplerAdvanced", "steps" to InputValue.Literal(8), "denoise" to InputValue.Literal(0.45))
        assertEquals(8, TakeoverValues.deriveFrom(sampler, "steps"))
        assertEquals(0.45, TakeoverValues.deriveFrom(sampler, "denoise"))
    }

    @Test
    fun anUnknownValueStaysUnknown() {
        val resolution = node("49", "ResolutionSelector", "megapixels" to InputValue.Literal(1))
        assertNull(TakeoverValues.deriveFrom(resolution, "width"))
    }

    @Test
    fun aTakenValueRemembersTheLinkItCameFrom() {
        val stored = JSONObject(
            """
            {
              "width": {
                "inputs": {"宽度": 544},
                "class_type": "EmptySD3LatentImage"
              }
            }
            """.trimIndent()
        )
        assertEquals(544, TakeoverValues.deriveFrom(stored.getJSONObject("width"), "width"))

        val link = TakeoverValues.linkOf(JSONObject("""{"width": ["76", 1]}"""), "width")
        assertEquals("76", link?.nodeId)
        assertEquals(1, link?.outputIndex)
        assertNull(TakeoverValues.linkOf(JSONObject("""{"width": 544}"""), "width"))
    }

    @Test
    fun takeoversSurviveTheirRoundTrip() {
        val taken = mapOf("width" to ("width" to FieldLink("76", 1, "比例与分辨率")))
        val back = Takeovers.fromJson(JSONObject().apply { put(Takeovers.KEY, Takeovers.toJson(taken)) })
        assertEquals("76", back["width"]?.nodeId)
        assertEquals(1, back["width"]?.outputIndex)
        assertEquals("比例与分辨率", back["width"]?.nodeName)
        assertEquals(emptyMap<String, FieldLink>(), Takeovers.fromJson(JSONObject()))
    }

    @Test
    fun aDynamicCombosOwnInputIsFoundUnderItsOption() {
        val combo = InputDefinition(
            name = "resize_type",
            type = "COMFY_DYNAMICCOMBO_V3",
            isRequired = true,
            options = listOf("scale by multiplier", "crop"),
            dynamicOptions = mapOf(
                "scale by multiplier" to listOf(InputDefinition(name = "scale", type = "INT", isRequired = true, min = 1, max = 8)),
                "crop" to listOf(InputDefinition(name = "width", type = "INT", isRequired = true))
            )
        )
        val upscale = node(
            "77", "RTXVideoSuperResolution",
            "resize_type" to InputValue.Literal("scale by multiplier"),
            "resize_type.scale" to InputValue.Literal(2)
        )
        val definition = NodeTypeDefinition(
            classType = "RTXVideoSuperResolution",
            category = "image/upscaling",
            inputs = listOf(combo),
            outputs = emptyList()
        )
        assertEquals(2, upscale.inputs["resize_type.scale"]?.let { (it as InputValue.Literal).value })
        assertEquals("INT", inputDefinitionOf(upscale, definition, "resize_type.scale")?.type)
        // Another option's inputs are not this one's
        assertNull(inputDefinitionOf(upscale, definition, "resize_type.width"))
        // The combo itself keeps its own definition
        assertEquals("COMFY_DYNAMICCOMBO_V3", inputDefinitionOf(upscale, definition, "resize_type")?.type)
        // A name with no dot in it is looked up as it stands
        assertNull(inputDefinitionOf(upscale, definition, "strength"))
    }
}
