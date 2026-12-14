package sh.hnet.comfychair.workflow

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 高级设置里那几格可选值：清单没到手时是输入框还是下拉，靠节点清单自己说；
 * 稀疏两格随方法切换；超分的降噪与去模糊要说明倍率不生效。
 */
class H3AccelCellsTest {

    private fun extra(input: String, value: Any) =
        H3Plan.Extra(
            nodeId = "9", input = input, label = input, value = value, combo = false, accel = true,
            nodeClass = if (input.startsWith("selection")) H3SparseParams.NODE else H3RtxParams.NODE
        )

    private val sparse = listOf(
        extra("selection", "sla"),
        extra("selection.tau", H3SparseParams.TAU_DEFAULT),
        extra("selection.keep_percent", H3SparseParams.KEEP_DEFAULT),
        extra("start_percent", 0.2),
        extra("end_percent", 1.0)
    )

    private fun inputsOf(cells: List<H3Plan.Extra>) = cells.map { it.input }

    @Test
    fun `the threshold has no place while the method keeps a percentage`() {
        val shown = inputsOf(H3SparseParams.visible(sparse, emptyMap()))
        assertFalse("sla 不读阈值", shown.contains(H3SparseParams.TAU_INPUT))
        assertTrue(shown.contains(H3SparseParams.KEEP_INPUT))
    }

    @Test
    fun `the percentage has no place while the method uses the threshold`() {
        val shown = inputsOf(H3SparseParams.visible(sparse, mapOf("9:selection" to "sol-attn")))
        assertTrue(shown.contains(H3SparseParams.TAU_INPUT))
        assertFalse(shown.contains(H3SparseParams.KEEP_INPUT))
    }

    @Test
    fun `everything that is not one of the two parameters stays`() {
        val shown = inputsOf(H3SparseParams.visible(sparse, mapOf("9:selection" to "sol-attn")))
        assertEquals(listOf("selection", H3SparseParams.TAU_INPUT, "start_percent", "end_percent"), shown)
    }

    @Test
    fun `a workflow without the method cell keeps the percentage`() {
        val cells = listOf(extra("selection.keep_percent", H3SparseParams.KEEP_DEFAULT))
        assertEquals(1, H3SparseParams.visible(cells, emptyMap()).size)
    }

    @Test
    fun `denoise and deblur say the factor does not apply`() {
        val denoise = listOf(extra("quality", "DENOISE_HIGH"))
        val deblur = listOf(extra("quality", "DEBLUR_LOW"))
        val ultra = listOf(extra("quality", "ULTRA"))
        assertTrue(H3RtxParams.keepsInputSize(denoise, emptyMap()))
        assertTrue(H3RtxParams.keepsInputSize(deblur, emptyMap()))
        assertFalse(H3RtxParams.keepsInputSize(ultra, emptyMap()))
    }

    @Test
    fun `a chosen quality is read from the draft, not the template`() {
        val cells = listOf(extra("quality", "ULTRA"))
        assertTrue(H3RtxParams.keepsInputSize(cells, mapOf("9:quality" to "DENOISE_MEDIUM")))
    }

    /**
     * 动态下拉的选项藏在 options[].key 里，旧解析只认第一项是字符串的写法，
     * 结果服务器限定三种取值的格子被画成自由输入框。
     */
    @Test
    fun `a dynamic combo declares its keys as its options`() {
        val registry = NodeTypeRegistry()
        registry.parseObjectInfo(JSONObject(objectInfo()))
        val selection = registry.getInputDefinition(H3SparseParams.NODE, H3SparseParams.METHOD_INPUT)
        assertEquals(listOf("sol-attn", "sla", "vsa"), selection?.options)
        assertEquals(listOf("sol-attn", "sla", "vsa"), registry.getOptionsForNodeInput(H3SparseParams.NODE, H3SparseParams.METHOD_INPUT))
    }

    @Test
    fun `a dynamic combo keeps the inputs each option adds`() {
        val registry = NodeTypeRegistry()
        registry.parseObjectInfo(JSONObject(objectInfo()))
        val selection = registry.getInputDefinition(H3SparseParams.NODE, H3SparseParams.METHOD_INPUT)
        assertEquals(listOf("tau"), selection?.dynamicOptions?.get("sol-attn")?.map { it.name })
        assertEquals(listOf("keep_percent"), selection?.dynamicOptions?.get("sla")?.map { it.name })
    }

    private fun objectInfo(): String = """
        {
          "BlockSparseAttention": {
            "input": {
              "required": {
                "selection": [
                  "COMFY_DYNAMICCOMBO_V3",
                  {
                    "options": [
                      { "key": "sol-attn", "inputs": { "required": { "tau": ["FLOAT", {"default": 1.3, "min": 0, "max": 4, "step": 0.05}] } } },
                      { "key": "sla", "inputs": { "required": { "keep_percent": ["FLOAT", {"default": 10.0, "min": 0.5, "max": 95, "step": 0.5}] } } },
                      { "key": "vsa", "inputs": { "required": { "keep_percent": ["FLOAT", {"default": 10.0}] } } }
                    ]
                  }
                ],
                "start_percent": ["FLOAT", {"default": 0.2}],
                "end_percent": ["FLOAT", {"default": 1.0}]
              },
              "optional": {}
            },
            "output": ["BLOCKS_ATTENTION"],
            "output_name": ["attention"],
            "name": "BlockSparseAttention",
            "category": "attention"
          }
        }
    """.trimIndent()
}
