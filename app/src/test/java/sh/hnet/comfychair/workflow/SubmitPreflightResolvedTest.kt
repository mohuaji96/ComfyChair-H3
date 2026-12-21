package sh.hnet.comfychair.workflow

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Item 16: the common submit entry refuses an unresolved template variable even without node definitions. */
class SubmitPreflightResolvedTest {

    private fun prompt(classType: String, input: String, value: String) = JSONObject()
        .put("1", JSONObject()
            .put("class_type", classType)
            .put("inputs", JSONObject().put(input, value)))
        .toString()

    @Test
    fun unresolvedPlaceholderIsRefusedWithoutDocumentation() {
        val issues = SubmitPreflight.checkResolved(prompt("LoraLoaderModelOnly", "lora_name", "{{lora_name}}"))
        assertTrue(issues.isNotEmpty())
        assertTrue(issues.single().args.joinToString().contains("{{lora_name}}"))
    }

    @Test
    fun unresolvedCustomFieldPlaceholderIsRefused() {
        val placeholder = "{{field_0123456789abcdef0123456789abcdef}}"
        val issues = SubmitPreflight.checkResolved(prompt("CLIPTextEncode", "text", placeholder))
        assertTrue(issues.isNotEmpty())
        assertTrue(issues.single().args.joinToString().contains(placeholder))
    }

    @Test
    fun ordinaryValuesPassUntouched() {
        val issues = SubmitPreflight.checkResolved(
            prompt("UNETLoader", "unet_name", "krea2/无审核/model.safetensors")
        )
        assertTrue(issues.isEmpty())
    }

    @Test
    fun malformedJsonIsRefused() {
        assertFalse(SubmitPreflight.checkResolved("{not json").isEmpty())
    }
}
