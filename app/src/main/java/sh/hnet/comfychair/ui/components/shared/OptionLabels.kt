package sh.hnet.comfychair.ui.components.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import sh.hnet.comfychair.R
import sh.hnet.comfychair.ui.components.H3_OPTION_NAMES

/**
 * A choice's name as the app shows it, for the values the server sends in English: the menu and the closed field read
 * the app's own word, while the value stored in the workflow stays exactly what the server gave. A value not listed
 * here is shown as it is, never guessed at.
 */
@Composable
fun optionLabel(value: String): String {
    val id = OPTION_LABELS[value] ?: H3_OPTION_NAMES[value] ?: return value
    return stringResource(id)
}

/** The values the app has a word of its own for: a node's mode, quality and encoding, a switch, a seed's behaviour. */
private val OPTION_LABELS: Map<String, Int> = mapOf(
    "scale by multiplier" to R.string.workflow_option_scale_by_multiplier,
    "MEDIUM" to R.string.workflow_option_quality_medium,
    "8-bit RGB" to R.string.workflow_option_encoding_8bit_rgb,
    "enable" to R.string.workflow_option_enable,
    "disable" to R.string.workflow_option_disable,
    "random" to R.string.workflow_option_random,
    "fixed" to R.string.workflow_option_fixed,
    "increment" to R.string.workflow_option_increment,
    "decrement" to R.string.workflow_option_decrement,
    "randomize" to R.string.workflow_option_randomize
)

/**
 * An input's name as the app shows it when it offers the value as a field ("quality" → 质量). The name goes into the
 * field, so only names the app has a word of its own for are translated; any other is offered as the server spells it.
 */
@Composable
fun fieldNameLabel(name: String): String {
    val id = FIELD_NAME_LABELS[name] ?: return name
    return stringResource(id)
}

/** Input names the app has a word of its own for: the ones a super-resolution or upscale node carries. */
private val FIELD_NAME_LABELS: Map<String, Int> = mapOf(
    "quality" to R.string.workflow_field_quality,
    "strength" to R.string.workflow_field_strength,
    "image_encoding" to R.string.workflow_field_image_encoding,
    "resize_type" to R.string.workflow_field_resize_type,
    "resize_type.scale" to R.string.workflow_field_resize_type_scale,
    "mode" to R.string.workflow_field_mode,
    "scale" to R.string.workflow_field_scale,
    "scale_by" to R.string.workflow_field_scale,
    "upscale" to R.string.workflow_field_upscale
)
