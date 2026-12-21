package sh.hnet.comfychair.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The message bar, used by every window that can show one.
 *
 * The stock [androidx.compose.material3.Snackbar] is not used here. Forcing its width was enough to
 * break its row: the message was measured a couple of characters wide and the action was drawn on
 * top of it, so 「提示词已清空 · 撤销」 came out as overlapping glyphs. Here the message takes what it
 * needs (up to the width left by the action) and the action always keeps its own space at the end.
 *
 * One bar for the whole app also means one set of measurements: [AppSnackbarHost] owns the side
 * margins, so no window can end up with a differently inset bar.
 */
@Composable
fun AppMessageBar(data: SnackbarData, modifier: Modifier = Modifier) {
    val action = data.visuals.actionLabel
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(
                start = 20.dp,
                // The button brings its own inner padding, so the bar closes in on it
                end = if (action != null) 8.dp else 20.dp,
                top = 12.dp,
                bottom = 12.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = data.visuals.message,
                // 16sp: the stock body large was too small to read at a glance
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                // fill = false keeps the bar as wide as its text rather than the whole screen
                modifier = Modifier.weight(1f, fill = false)
            )
            if (action != null) {
                TextButton(
                    onClick = { data.performAction() },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.inversePrimary
                    )
                ) {
                    Text(action, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp), maxLines = 1)
                }
            }
        }
    }
}

/**
 * Host for [AppMessageBar]: same side margins everywhere, so two windows never disagree on how far
 * the bar sits from the edge. Callers only decide how high it goes.
 */
@Composable
fun AppSnackbarHost(
    state: SnackbarHostState,
    modifier: Modifier = Modifier,
    onBarHeight: (Int) -> Unit = {}
) {
    SnackbarHost(state, modifier.padding(horizontal = 12.dp)) { data ->
        AppMessageBar(data, Modifier.onSizeChanged { onBarHeight(it.height) })
    }
}
