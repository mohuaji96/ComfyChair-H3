package sh.hnet.comfychair.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.hnet.comfychair.R
import sh.hnet.comfychair.model.LoraTrigger
import sh.hnet.comfychair.model.LoraTriggerRead
import sh.hnet.comfychair.storage.LoraTriggerStore

/**
 * What one LoRA needs in the prompt: the words themselves, a switch for whether they go in, and a
 * way to type them by hand when the file records none.
 *
 * The chips are the words, tappable to copy one out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoraTriggerSummary(
    trigger: LoraTrigger,
    onEnabledChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleWord: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copied = stringResource(R.string.msg_lora_trigger_copied)
    val switchLabel = stringResource(R.string.label_lora_trigger_switch)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.label_lora_trigger),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )

            // Status sits next to the label; tapping it is the way to fill words in
            Text(
                text = statusOf(context, trigger),
                style = MaterialTheme.typography.bodySmall,
                color = if (trigger.failure != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp)
                    .clickable(onClick = onEdit)
            )

            if (trigger.words.isNotEmpty()) {
                Switch(
                    checked = trigger.enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics { contentDescription = switchLabel }
                )
            }
        }

        if (trigger.words.isNotEmpty()) {
            val selected = trigger.effectiveSelectedWords
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                trigger.words.forEach { word ->
                    val isSelected = trigger.enabled && word in selected
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.pointerInput(word) {
                            detectTapGestures(
                                onTap = { onToggleWord?.invoke(word) },
                                onLongPress = {
                                    clipboard.setText(AnnotatedString(word))
                                    Toast.makeText(context, copied.format(word), Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    ) {
                        Text(
                            text = word,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The words of one LoRA, read only.
 *
 * The H3 page never appends trigger words to its own description — that field is a natural-language
 * paragraph, and a bare token dropped into it breaks the sentence it lands in — so there is nothing
 * to switch here. The row exists to be read and copied: the words still have to go somewhere, and
 * copying one out is the shortest path there. Nothing is drawn when the file records none.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoraTriggerReadOnly(
    name: String,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true
) {
    if (name.isBlank()) return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copied = stringResource(R.string.msg_lora_trigger_copied)
    val known by LoraTriggerStore.triggers.collectAsState()
    val trigger = known[name] ?: LoraTrigger()

    LaunchedEffect(name) { LoraTriggerStore.ensureFetched(context, name) }
    if (trigger.words.isEmpty()) return

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showTitle) {
            Text(
                text = stringResource(R.string.label_lora_trigger_readonly_title),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            trigger.words.forEach { word ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.pointerInput(word) {
                        detectTapGestures(
                            onTap = {
                                clipboard.setText(AnnotatedString(word))
                                Toast.makeText(context, copied.format(word), Toast.LENGTH_SHORT).show()
                            },
                            onLongPress = {
                                clipboard.setText(AnnotatedString(word))
                                Toast.makeText(context, copied.format(word), Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                ) {
                    Text(
                        text = word,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/** Why a LoRA has no words, in the words the user reads; a tap on it opens the editor. */
private fun statusOf(context: Context, trigger: LoraTrigger): String = when {
    trigger.words.isNotEmpty() && trigger.enabled -> context.getString(R.string.desc_lora_trigger_on)
    trigger.words.isNotEmpty() -> context.getString(R.string.desc_lora_trigger_off)
    trigger.failure != null -> context.getString(
        R.string.error_lora_trigger_read_failed,
        reasonOf(context, trigger.failure)
    )
    trigger.source == LoraTrigger.Source.MANUAL -> context.getString(R.string.desc_lora_trigger_manual)
    else -> context.getString(R.string.desc_lora_trigger_none)
}

/** The technical half of a failed read, as short as it can be and still be useful. */
private fun reasonOf(context: Context, failure: LoraTriggerRead.Failed): String = when (failure.reason) {
    LoraTriggerRead.Failed.Reason.OFFLINE -> context.getString(R.string.reason_lora_trigger_offline)
    LoraTriggerRead.Failed.Reason.HTTP -> failure.detail ?: context.getString(R.string.reason_lora_trigger_http)
    LoraTriggerRead.Failed.Reason.IO -> failure.detail ?: context.getString(R.string.reason_lora_trigger_io)
    LoraTriggerRead.Failed.Reason.PARSE -> failure.detail ?: context.getString(R.string.reason_lora_trigger_parse)
}

/**
 * Type or correct one LoRA's trigger words. Saving them marks them as hand-written, so a re-read of
 * the file does not throw them away.
 */
@Composable
fun LoraTriggerEditDialog(
    name: String,
    words: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
    onResetToDefault: (() -> Unit)? = null
) {
    var text by remember { mutableStateOf(words.joinToString(", ")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.title_lora_trigger_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = name.replace('\\', '/').substringAfterLast('/').removeSuffix(".safetensors"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.hint_lora_trigger_words)) },
                    placeholder = { Text(stringResource(R.string.placeholder_lora_trigger_words)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    minLines = 2,
                    maxLines = 4
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.split(',', ';', '\n')) }) {
                Text(stringResource(R.string.button_save))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onResetToDefault != null) {
                    TextButton(onClick = onResetToDefault) {
                        Text(
                            text = stringResource(R.string.button_lora_trigger_restore_default),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        }
    )
}

/**
 * Standard interactive LoRA trigger row:
 * - Summary row with trigger chips
 * - Single-tap to toggle selection (multi-select, default first)
 * - Long-press to copy text to clipboard with Toast
 * - Switch to toggle appending trigger words to prompt
 * - Edit button to open LoraTriggerEditDialog (supports manual edits and reset to default)
 */
@Composable
fun LoraTriggerField(name: String, modifier: Modifier = Modifier) {
    if (name.isBlank()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val known by LoraTriggerStore.triggers.collectAsState()
    val trigger = known[name] ?: LoraTrigger()
    var editing by remember(name) { mutableStateOf(false) }

    LaunchedEffect(name) { LoraTriggerStore.ensureFetched(context, name) }

    LoraTriggerSummary(
        trigger = trigger,
        onEnabledChange = { LoraTriggerStore.setEnabled(context, name, it) },
        onToggleWord = { LoraTriggerStore.toggleWord(context, name, it) },
        onEdit = { editing = true },
        modifier = modifier
    )

    if (editing) {
        LoraTriggerEditDialog(
            name = name,
            words = trigger.words,
            onDismiss = { editing = false },
            onSave = { words ->
                LoraTriggerStore.setManualWords(context, name, words)
                editing = false
            },
            onResetToDefault = {
                scope.launch {
                    LoraTriggerStore.resetToDefault(context, name)
                    Toast.makeText(context, R.string.msg_lora_trigger_restored, Toast.LENGTH_SHORT).show()
                    editing = false
                }
            }
        )
    }
}

