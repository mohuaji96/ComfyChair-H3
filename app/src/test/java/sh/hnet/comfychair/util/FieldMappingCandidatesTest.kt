package sh.hnet.comfychair.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.workflow.InputValue
import sh.hnet.comfychair.workflow.NodeCategory
import sh.hnet.comfychair.workflow.NodeTypeRegistry
import sh.hnet.comfychair.workflow.TakeoverValues
import sh.hnet.comfychair.workflow.WorkflowGraph
import sh.hnet.comfychair.workflow.WorkflowNode

class FieldMappingCandidatesTest {

    private fun node(id: String, classType: String, vararg inputs: Pair<String, InputValue>) = WorkflowNode(
        id = id, classType = classType, title = classType, category = NodeCategory.OTHER,
        inputs = linkedMapOf(*inputs), templateInputKeys = emptySet()
    )

    private fun candidates(field: String, vararg nodes: WorkflowNode) = FieldMappingAnalyzer.findCandidatesForField(
        field,
        WorkflowGraph(name = "", description = "", nodes = nodes.toList(), edges = emptyList(), templateVariables = emptySet()),
        emptyMap(),
        NodeTypeRegistry()
    ).map { it.nodeId to it.inputKey }

    @Test
    fun valueLinkedFromANodeWithNoNumberIsOfferedToTakeOver() {
        val resolution = node("49", "ResolutionSelector", "megapixels" to InputValue.Literal(1))
        val latent = node(
            "5", "EmptyLatentImage",
            "width" to InputValue.Connection("49", 0),
            "height" to InputValue.Literal(1024)
        )
        // The link is offered (choosing it takes that one link over), but the source holds no number to start from
        val taken = FieldMappingAnalyzer.findCandidatesForField(
            "width",
            WorkflowGraph(name = "", description = "", nodes = listOf(resolution, latent), edges = emptyList(), templateVariables = emptySet()),
            emptyMap(),
            NodeTypeRegistry()
        ).single()
        assertEquals("5" to "width", taken.nodeId to taken.inputKey)
        assertEquals("49", taken.linkedFrom?.nodeId)
        assertEquals(null, taken.currentValue)
        assertEquals(listOf("5" to "height"), candidates("height", resolution, latent))
    }

    @Test
    fun onlyNumbersAreTakenOver() {
        // Text, models and option lists belong to the graph: breaking their link would leave them empty
        assertTrue(TakeoverValues.isTakeoverField("width"))
        assertTrue(TakeoverValues.isTakeoverField("seed"))
        assertFalse(TakeoverValues.isTakeoverField("positive_text"))
        assertFalse(TakeoverValues.isTakeoverField("ckpt_name"))
        assertFalse(TakeoverValues.isTakeoverField("sampler_name"))
    }

    @Test
    fun aSizeNodesRatioGivesTheTakenValuesStart() {
        val size = node(
            "76", "GoohaiRatioAndResolution",
            "比例" to InputValue.Literal("9:16"),
            "模式" to InputValue.Literal("固定短边"),
            "固定边像素" to InputValue.Literal(555),
            "长边最小" to InputValue.Literal(512),
            "长边最大" to InputValue.Literal(2048),
            "倍数取整" to InputValue.Literal(16)
        )
        val latent = node(
            "68", "EmptySD3LatentImage",
            "width" to InputValue.Connection("76", 1),
            "height" to InputValue.Connection("76", 2)
        )
        assertEquals(listOf("68" to "width"), candidates("width", size, latent))
        assertEquals(listOf("68" to "height"), candidates("height", size, latent))
        assertEquals(544, TakeoverValues.deriveFrom(size, "width"))
        assertEquals(976, TakeoverValues.deriveFrom(size, "height"))
    }

    @Test
    fun aSeedNodeGivesTheTakenSeedsStart() {
        val seeds = node(
            "75", "AdvancedSeedGenerator",
            "mode" to InputValue.Literal("random"),
            "seed" to InputValue.Literal(130810137258124L)
        )
        val sampler = node("73", "KSamplerAdvanced", "noise_seed" to InputValue.Connection("75", 0))
        // The seed node's own seed comes first (a value standing on its own); the sampler's linked one is the takeover
        assertEquals(listOf("75" to "seed", "73" to "noise_seed"), candidates("seed", seeds, sampler))
        val taken = FieldMappingAnalyzer.findCandidatesForField(
            "seed",
            WorkflowGraph(name = "", description = "", nodes = listOf(seeds, sampler), edges = emptyList(), templateVariables = emptySet()),
            emptyMap(),
            NodeTypeRegistry()
        ).single { it.requiresTakeover }
        assertEquals("75", taken.linkedFrom?.nodeId)
        assertEquals(130810137258124L, taken.currentValue)
        assertEquals(130810137258124L, TakeoverValues.deriveFrom(seeds, "seed"))
    }

    @Test
    fun primitiveSourceIsOfferedOnce() {
        val size = node("7", "PrimitiveInt", "value" to InputValue.Literal(768))
        val latent = node(
            "5", "EmptyLatentImage",
            "width" to InputValue.Connection("7", 0),
            "height" to InputValue.Connection("7", 0)
        )
        val upscale = node("9", "ImageScale", "width" to InputValue.Connection("7", 0))
        assertEquals(listOf("7" to "value"), candidates("width", size, latent, upscale))
    }

    @Test
    fun listPassedOnIsOfferedAtItsSource() {
        val registry = NodeTypeRegistry().apply {
            parseObjectInfo(
                org.json.JSONObject(
                    """
                    {
                      "KSampler": {"input": {"required": {"sampler_name": [["euler", "heun"], {}], "scheduler": [["simple", "karras"], {}]}},
                        "output": ["LATENT"], "output_name": ["LATENT"], "category": "sampling"},
                      "KSampler Config (rgthree)": {"input": {"required": {"sampler_name": [["euler", "heun"], {}], "scheduler": [["simple", "karras"], {}]}},
                        "output": [["euler", "heun"], ["simple", "karras"]], "output_name": ["SAMPLER", "SCHEDULER"], "category": "rgthree"}
                    }
                    """.trimIndent()
                )
            )
        }
        val config = node("14", "KSampler Config (rgthree)", "sampler_name" to InputValue.Literal("heun"), "scheduler" to InputValue.Literal("simple"))
        val sampler = node("7", "KSampler", "sampler_name" to InputValue.Connection("14", 0), "scheduler" to InputValue.Literal("karras"))
        val found = FieldMappingAnalyzer.findCandidatesForField(
            "sampler_name",
            WorkflowGraph(name = "", description = "", nodes = listOf(sampler, config), edges = emptyList(), templateVariables = emptySet()),
            emptyMap(),
            registry
        ).map { it.nodeId to it.inputKey }
        // The list the link carries comes first, once
        assertEquals(listOf("14" to "sampler_name"), found)
    }
}
