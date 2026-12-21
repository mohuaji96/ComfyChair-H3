package sh.hnet.comfychair.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.hnet.comfychair.R

/**
 * The one prompt field the app uses, wherever a prompt is typed on a workbench.
 *
 * Fixed 112dp so a long prompt never pushes the rest of the page around; the whole text lives
 * in the full-screen editor behind the corner button, and the × clears it with an undo offered
 * for a moment, because a thumb slip used to cost the text for good.
 *
 * [fullscreenPrimaryText] is the button in the editor's bottom-right corner: screens that
 * submit from the editor pass their submit label, screens that submit elsewhere pass the
 * "done" label and close.
 */
@Composable
fun PromptBox(
    text: String,
    onTextChange: (String) -> Unit,
    placeholder: String,
    fullscreenTitle: String,
    /** 记住「清空的是哪一格」：离开这一页再回来，只要还在时限里且这一格还空着，原文还能撤销回来 */
    undoKey: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fullscreenPrimaryText: String = stringResource(R.string.h3_prompt_done),
    fullscreenPrimaryEnabled: Boolean = true,
    onFullscreenPrimary: () -> Unit = {},
    fullscreenExtras: (@Composable () -> Unit)? = null
) {
    var showFullscreen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbar = LocalAppSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(text)

    fun offerUndo(backup: String) {
        val host = snackbar ?: return
        scope.launch {
            val result = host.showSnackbar(
                message = context.getString(R.string.prompt_cleared),
                actionLabel = context.getString(R.string.button_undo),
                duration = SnackbarDuration.Short
            )
            // Only put it back when nothing new was typed in the meantime.
            if (result == SnackbarResult.ActionPerformed && latest.value.isEmpty()) {
                PromptClearUndo.clear()
                onTextChange(backup)
            }
        }
    }

    fun clearWithUndo() {
        if (text.isEmpty()) return
        val backup = text
        onTextChange("")
        // 原文记在这里，不跟着提示条走：切走这一页提示条会断，回来还照样能撤销
        PromptClearUndo.record(undoKey, backup)
        offerUndo(backup)
    }

    // 从别的页面回来、或者全屏编辑关掉之后：记录没过期、这一格还空着，就把「已清空 · 撤销」再摆出来
    LaunchedEffect(showFullscreen) {
        if (showFullscreen) return@LaunchedEffect
        val offer = PromptClearUndo.pending(undoKey, latest.value) ?: return@LaunchedEffect
        offerUndo(offer.text)
    }

    // The editor is its own window, so the page-level snackbar above would sit behind it and
    // never be seen. The way back is therefore drawn inside the sheet, right under the text —
    // the same place the image and video workbenches put theirs.
    var undoText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(undoText) {
        if (undoText != null) {
            delay(UNDO_WINDOW_MS)
            undoText = null
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                PromptClearUndo.onTyped(undoKey, it)
                onTextChange(it)
            },
            enabled = enabled,
            placeholder = {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(PROMPT_FIELD_HEIGHT)
        )
        if (text.isNotEmpty()) {
            // A scrim behind the glyph keeps it readable when text runs underneath.
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)
            ) {
                IconButton(onClick = { clearWithUndo() }, enabled = enabled, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.h3_prompt_clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 6.dp, end = 6.dp)
        ) {
            IconButton(onClick = { showFullscreen = true }, enabled = enabled, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Default.OpenInFull,
                    contentDescription = stringResource(R.string.h3_prompt_fullscreen),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }

    if (showFullscreen) {
        Dialog(
            onDismissRequest = { showFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            DialogStatusBarIcons()
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 小屏上标题先让位：单行省略，字数贴着完成勾左侧不换行
                        Text(
                            text = fullscreenTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        PromptCount(
                            text = text,
                            modifier = Modifier.padding(start = 6.dp, end = 2.dp)
                        )
                        IconButton(onClick = { showFullscreen = false }) {
                            Icon(Icons.Default.Check, contentDescription = stringResource(R.string.h3_prompt_done))
                        }
                    }
                    TextField(
                        value = text,
                        onValueChange = {
                            PromptClearUndo.onTyped(undoKey, it)
                            onTextChange(it)
                        },
                        enabled = enabled,
                        placeholder = { Text(placeholder) },
                        shape = RoundedCornerShape(24.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp)
                    )
                    // The way back, right where the text used to be.
                    undoText?.let { saved ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.prompt_cleared),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                PromptClearUndo.clear()
                                onTextChange(saved)
                                undoText = null
                            }) {
                                Text(stringResource(R.string.button_undo))
                            }
                        }
                    }
                    // Bottom bar. Everything that can change width sits in the weighted left group,
                    // which is the only part allowed to take the loss; the primary button keeps its size.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // A backspace glyph promises one character and reads as decoration;
                            // the image and video workbenches already settled on the word.
                            TextButton(
                                onClick = {
                                    if (text.isNotEmpty()) {
                                        undoText = text
                                        PromptClearUndo.record(undoKey, text)
                                        onTextChange("")
                                    }
                                },
                                enabled = enabled && text.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    stringResource(R.string.prompt_clear_action),
                                    fontSize = 14.sp,
                                    color = if (!enabled || text.isEmpty())
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                    else MaterialTheme.colorScheme.primary
                                )
                            }
                            fullscreenExtras?.invoke()
                        }
                        Button(
                            onClick = {
                                showFullscreen = false
                                onFullscreenPrimary()
                            },
                            enabled = enabled && fullscreenPrimaryEnabled
                        ) {
                            Text(fullscreenPrimaryText)
                        }
                    }
                }
            }
        }
    }
}

/** Height shared by every prompt field, so pages do not reflow as text grows. */
private val PROMPT_FIELD_HEIGHT = 112.dp

/** How long the in-sheet way back stays; the same window the image and video workbenches use. */
private const val UNDO_WINDOW_MS = 6000L
