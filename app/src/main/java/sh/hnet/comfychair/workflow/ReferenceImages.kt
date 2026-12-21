package sh.hnet.comfychair.workflow

/**
 * Reference image slots of a workflow (Editing mode): `{{reference_image_N}}` or `{{reference_N}}` in a LoadImage, or
 * the older fixed marker `reference_image_N.png [input]`. The screen fills the slots in their order with the references
 * added, so no slot is left empty in between; the slots that got no image are removed before submitting, together
 * with the inputs connected to them.
 */
object ReferenceImages {
    /** The most references a workflow may take (Qwen Image 2.1 takes 15 beside the source). */
    const val MAX_SLOTS = 16

    private val PLACEHOLDER = Regex("""reference(?:_image)?_(\d+)""")
    private val VALUE = Regex("""\{\{reference(?:_image)?_(\d+)\}\}|reference_image_(\d+)\.png \[input]""")
    private val MARKER = Regex("""reference_image_\d+\.png \[input]""")

    /** The slot numbers among a workflow's placeholders, ascending. */
    fun slots(placeholders: Set<String>): List<Int> = placeholders
        .mapNotNull { PLACEHOLDER.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
        .filter { it in 1..MAX_SLOTS }
        .distinct()
        .sorted()

    /** The slot a LoadImage's image value stands for (placeholder or fixed marker); null for any other value. */
    fun slotOf(value: String): Int? = VALUE.matchEntire(value)?.let { match ->
        (match.groupValues[1].ifEmpty { match.groupValues[2] }).toIntOrNull()
    }

    /** Whether a value is the older fixed marker, which the app replaces with an uploaded reference as it does placeholders. */
    fun isMarker(value: String): Boolean = MARKER.matches(value)

    /** [json] with [slot] filled with an uploaded file ([annotated]: the name followed by " [input]"). */
    fun fill(json: String, slot: Int, annotated: String): String = json
        .replace("{{reference_image_$slot}}", annotated)
        .replace("{{reference_$slot}}", annotated)
        .replace("reference_image_$slot.png [input]", annotated)
}
