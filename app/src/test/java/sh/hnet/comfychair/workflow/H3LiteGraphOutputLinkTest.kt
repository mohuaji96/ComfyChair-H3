package sh.hnet.comfychair.workflow

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A wire leaving a placed subgraph, as [H3LiteGraphAdapter] reads it.
 *
 * The instance is flattened away, so its output ports no longer exist under their own ids. A value
 * that crosses that boundary has to be followed into the definition — otherwise the reference
 * points at a node that isn't there, and everything upstream of it looks unused.
 *
 * `passThrough` wires the definition's output straight from its own input, which is how a file
 * says "hand this value on unchanged".
 */
class H3LiteGraphOutputLinkTest {

    private fun workflow(passThrough: Boolean): JSONObject {
        val outputWiredFrom = if (passThrough) "-10" else "20"
        return JSONObject(
            """
            {"nodes": [
               {"id": 1, "type": "LoadImage", "widgets_values": ["a.png", "image"],
                "inputs": [{"name": "image", "type": "COMBO", "widget": {"name": "image"}}]},
               {"id": 5, "type": "sg-core",
                "inputs": [{"name": "ref_images.ref_image_0", "type": "IMAGE", "link": 1}],
                "outputs": [{"name": "VIDEO", "type": "IMAGE", "links": [2]}]},
               {"id": 9, "type": "SaveVideo", "inputs": [{"name": "images", "type": "IMAGE", "link": 2}]}],
             "links": [[1, 1, 0, 5, 0, "IMAGE"], [2, 5, 0, 9, 0, "VIDEO"]],
             "definitions": {"subgraphs": [
               {"id": "sg-core", "name": "Core", "inputNode": {"id": -10}, "outputNode": {"id": -20},
                "inputs": [{"name": "ref_images.ref_image_0", "type": "IMAGE"}],
                "outputs": [{"name": "VIDEO", "type": "IMAGE"}],
                "nodes": [{"id": 20, "type": "MiniMaxH3ReferenceToVideo",
                           "inputs": [{"name": "ref_images.ref_image_0", "type": "IMAGE", "link": 1}],
                           "outputs": [{"name": "VIDEO", "type": "IMAGE", "links": [2]}]}],
                "links": [{"id": 1, "origin_id": -10, "origin_slot": 0, "target_id": 20, "target_slot": 0},
                          {"id": 2, "origin_id": $outputWiredFrom, "origin_slot": 0, "target_id": -20, "target_slot": 0}]}]}}
            """.trimIndent()
        )
    }

    private fun nodes(passThrough: Boolean = false) =
        H3LiteGraphAdapter.convert(workflow(passThrough)).getJSONObject("nodes")

    /** Every node an output can reach, the same walk the planner prunes with. */
    private fun reachable(n: JSONObject, from: String): Set<String> {
        val seen = mutableSetOf(from)
        val queue = ArrayDeque<String>().apply { add(from) }
        while (queue.isNotEmpty()) {
            val inputs = n.optJSONObject(queue.removeFirst())?.optJSONObject("inputs") ?: continue
            inputs.keys().asSequence().forEach { key ->
                val link = inputs.opt(key) as? org.json.JSONArray ?: return@forEach
                val next = link.optString(0, "")
                if (next.isNotEmpty() && seen.add(next) && n.has(next)) queue.add(next)
            }
        }
        return seen
    }

    @Test
    fun `a wire out of an instance comes from the node inside it`() {
        val n = nodes()
        val core = n.keys().asSequence().single { n.getJSONObject(it).getString("class_type") == "MiniMaxH3ReferenceToVideo" }
        val save = n.getJSONObject("9").getJSONObject("inputs").getJSONArray("images")

        assertEquals("the value is made by the node inside the definition", core, save.getString(0))
        assertTrue("and that node is in the flat map", n.has(core))
        assertEquals("the picture still reaches the output", setOf("1", core, "9"), reachable(n, "9"))
        assertEquals(
            "the loader keeps whatever file the user picked",
            "a.png",
            n.getJSONObject("1").getJSONObject("inputs").getString("image")
        )
    }

    @Test
    fun `a port handing its input on comes from whatever feeds the instance`() {
        val n = nodes(passThrough = true)
        val images = n.getJSONObject("9").getJSONObject("inputs").getJSONArray("images")
        assertEquals("1", images.getString(0))
        assertEquals(0, images.getInt(1))
    }

    @Test
    fun `an output fed by nothing leaves the socket unset`() {
        val doc = workflow(passThrough = false)
        // Drop the wire landing on the definition's output node: the port now produces nothing.
        val sg = doc.getJSONObject("definitions").getJSONArray("subgraphs").getJSONObject(0)
        sg.put("links", sg.getJSONArray("links").getJSONObject(0).let { org.json.JSONArray().put(it) })
        val n = H3LiteGraphAdapter.convert(doc).getJSONObject("nodes")
        assertNull(n.getJSONObject("9").getJSONObject("inputs").opt("images"))
        assertNotNull("the node itself is still written", n.optJSONObject("9"))
    }
}
