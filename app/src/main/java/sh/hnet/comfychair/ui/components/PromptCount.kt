package sh.hnet.comfychair.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import sh.hnet.comfychair.R

/**
 * Prompt length counted one per character typed: every Chinese character, letter or digit counts 1;
 * spaces, punctuation, line breaks and emoji count 0.
 */
internal fun countPromptChars(text: String): Int {
    var count = 0
    var index = 0
    while (index < text.length) {
        val c = text.codePointAt(index)
        index += Character.charCount(c)
        when {
            Character.isIdeographic(c) || c in 0x3041..0x3096 || c in 0x30A1..0x30FA || c in 0xAC00..0xD7A3 -> count++
            // A keycap emoji (1️⃣) is one picture, not the digit it is built from
            c in '0'.code..'9'.code && (text.startsWith("\uFE0F\u20E3", index) || text.startsWith("\u20E3", index)) -> Unit
            Character.isLetterOrDigit(c) -> count++
            Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> Unit
            else -> Unit
        }
    }
    return count
}

@Composable
internal fun promptCharCount(text: String): Int = remember(text) { countPromptChars(text) }

@Composable
internal fun PromptCount(text: String, modifier: Modifier = Modifier, showLines: Boolean = false) {
    val chars = promptCharCount(text)
    if (chars == 0) return
    val label = if (showLines) {
        val lines = remember(text) { text.lineSequence().count() }
        stringResource(R.string.tpl_body_stats, lines, chars)
    } else stringResource(R.string.opt_chars, chars)
    Text(
        text = label,
        modifier = modifier,
        maxLines = 1,
        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
