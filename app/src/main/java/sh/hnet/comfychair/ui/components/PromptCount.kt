package sh.hnet.comfychair.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import sh.hnet.comfychair.R

internal fun countPromptWords(text: String): Int {
    var words = 0
    var inWord = false
    var index = 0
    while (index < text.length) {
        val c = text.codePointAt(index)
        index += Character.charCount(c)
        when {
            Character.isIdeographic(c) || c in 0x3041..0x3096 || c in 0x30A1..0x30FA || c in 0xAC00..0xD7A3 -> {
                words++
                inWord = false
            }
            c in '0'.code..'9'.code && (text.startsWith("\uFE0F\u20E3", index) || text.startsWith("\u20E3", index)) -> inWord = false
            Character.isLetterOrDigit(c) -> {
                if (!inWord) words++
                inWord = true
            }
            inWord && (c == '-'.code || c == '_'.code || c == '\''.code || c == '.'.code || c == 0x2019 || c == 0x2010 || c == 0x2011) -> {
                val nextOk = index < text.length && if (c == '.'.code) {
                    text.codePointAt(index) in '0'.code..'9'.code
                } else {
                    Character.isLetterOrDigit(text.codePointAt(index))
                }
                inWord = nextOk
            }
            Character.getType(c) != Character.NON_SPACING_MARK.toInt() -> inWord = false
        }
    }
    return words
}

@Composable
internal fun promptWordCount(text: String): Int = remember(text) { countPromptWords(text) }

@Composable
internal fun PromptCount(text: String, modifier: Modifier = Modifier, showLines: Boolean = false) {
    val words = promptWordCount(text)
    if (words == 0) return
    val label = if (showLines) {
        val lines = remember(text) { text.lineSequence().count() }
        stringResource(R.string.tpl_body_stats, lines, words)
    } else stringResource(R.string.opt_chars, words)
    Text(
        text = label,
        modifier = modifier,
        maxLines = 1,
        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
