package sh.hnet.comfychair.viewmodel.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.connection.ModelCache
import sh.hnet.comfychair.model.CustomField
import sh.hnet.comfychair.model.FieldTarget
import sh.hnet.comfychair.model.FieldValueType
import sh.hnet.comfychair.model.WorkflowValues
import sh.hnet.comfychair.workflow.InputDefinition

/** Item 31: custom fields restored by `withWorkflow` are validated into `customErrors` instead of cleared. */
class GenerationParamsCustomFieldTest {

    private fun field(
        id: String,
        type: FieldValueType,
        default: String
    ) = CustomField(id, "Field $id", type, default, listOf(FieldTarget("1", "input")))

    private fun definition(
        min: Number? = null,
        max: Number? = null,
        options: List<String>? = null
    ) = InputDefinition(
        name = "input",
        type = "INT",
        isRequired = true,
        min = min,
        max = max,
        options = options
    )

    private fun load(
        fields: List<CustomField>,
        values: Map<String, String>? = null,
        definitions: Map<String, InputDefinition?> = emptyMap()
    ) = GenerationParams(models = ModelCache()).withWorkflow(
        workflowId = "wf",
        workflowName = "Workflow",
        placeholders = setOf("positive_prompt"),
        saved = values?.let { WorkflowValues(customValues = it) },
        defaults = null,
        options = { null },
        fallback = GenerationParams(),
        customFields = fields,
        customFieldDefinitions = definitions
    )

    @Test
    fun validCustomValuesHaveNoErrors() {
        val fields = listOf(
            field("int1", FieldValueType.INT, "10"),
            field("float1", FieldValueType.FLOAT, "0.5"),
            field("bool1", FieldValueType.BOOLEAN, "true"),
            field("list1", FieldValueType.LIST, "a"),
            field("str1", FieldValueType.STRING, "hello")
        )
        val definitions = mapOf(
            "int1" to definition(min = 1, max = 100),
            "float1" to definition(min = 0.0, max = 1.0),
            "list1" to definition(options = listOf("a", "b"))
        )
        val params = load(fields, values = null, definitions = definitions)
        assertTrue(params.customErrors.isEmpty())
        assertEquals("10", params.customValues["int1"])
    }

    @Test
    fun intOutOfRangeIsReported() {
        val f = field("int1", FieldValueType.INT, "10")
        val params = load(
            listOf(f),
            values = mapOf("int1" to "999"),
            definitions = mapOf("int1" to definition(min = 1, max = 100))
        )
        assertNotNull(params.customErrors["int1"])
        assertEquals("999", params.customValues["int1"])
        assertTrue(params.hasErrors)
    }

    @Test
    fun invalidDefaultIsReportedWhenNoSavedValueExists() {
        val f = field("int1", FieldValueType.INT, "200")
        val params = load(listOf(f), definitions = mapOf("int1" to definition(min = 1, max = 100)))
        assertNotNull(params.customErrors["int1"])
    }

    @Test
    fun mistypedNumberIsReportedEvenWithoutDefinition() {
        val fields = listOf(
            field("int1", FieldValueType.INT, "abc"),
            field("int2", FieldValueType.INT, "5"),
            field("float1", FieldValueType.FLOAT, "x"),
            field("float2", FieldValueType.FLOAT, "2.5")
        )
        val params = load(fields)
        assertNotNull(params.customErrors["int1"])
        assertNull(params.customErrors["int2"])
        assertNotNull(params.customErrors["float1"])
        assertNull(params.customErrors["float2"])
    }

    @Test
    fun blankRequiredNumberIsReported() {
        val fields = listOf(
            field("int1", FieldValueType.INT, "5"),
            field("float1", FieldValueType.FLOAT, "0.5")
        )
        val params = load(fields, values = mapOf("int1" to " ", "float1" to ""))
        assertNotNull(params.customErrors["int1"])
        assertNotNull(params.customErrors["float1"])
    }

    @Test
    fun floatOutOfRangeIsReported() {
        val f = field("float1", FieldValueType.FLOAT, "0.5")
        val params = load(
            listOf(f),
            values = mapOf("float1" to "9.0"),
            definitions = mapOf("float1" to definition(min = 0.0, max = 1.0))
        )
        assertNotNull(params.customErrors["float1"])
    }

    @Test
    fun booleanMustBeTrueOrFalse() {
        val fields = listOf(
            field("bool1", FieldValueType.BOOLEAN, "true"),
            field("bool2", FieldValueType.BOOLEAN, "true")
        )
        val params = load(fields, values = mapOf("bool1" to "yes", "bool2" to "false"))
        assertNotNull(params.customErrors["bool1"])
        assertNull(params.customErrors["bool2"])
    }

    @Test
    fun listValueMustBeOneOfTheOptions() {
        val fields = listOf(
            field("list1", FieldValueType.LIST, "a"),
            field("list2", FieldValueType.LIST, "a")
        )
        val params = load(
            fields,
            values = mapOf("list1" to "c", "list2" to "b"),
            definitions = mapOf("list1" to definition(options = listOf("a", "b")), "list2" to definition(options = listOf("a", "b")))
        )
        assertNotNull(params.customErrors["list1"])
        assertNull(params.customErrors["list2"])
    }

    @Test
    fun listWithoutDefinitionIsLeftAlone() {
        val f = field("list1", FieldValueType.LIST, "a")
        val params = load(listOf(f), values = mapOf("list1" to "c"))
        assertTrue(params.customErrors.isEmpty())
    }

    @Test
    fun stringAllowsEmptyButChecksLength() {
        val fields = listOf(
            field("str1", FieldValueType.STRING, "hi"),
            field("str2", FieldValueType.STRING, "hi")
        )
        val params = load(fields, values = mapOf("str1" to "", "str2" to "x".repeat(10_001)))
        assertNull(params.customErrors["str1"])
        assertNotNull(params.customErrors["str2"])
    }
}
