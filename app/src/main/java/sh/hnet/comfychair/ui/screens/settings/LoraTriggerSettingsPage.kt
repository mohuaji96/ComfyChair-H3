package sh.hnet.comfychair.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.hnet.comfychair.R
import sh.hnet.comfychair.model.LoraTrigger
import sh.hnet.comfychair.storage.LoraTriggerStore
import sh.hnet.comfychair.ui.components.LoraTriggerEditDialog
import sh.hnet.comfychair.ui.components.LoraTriggerSummary
import sh.hnet.comfychair.ui.components.settings.SettingsGroup
import sh.hnet.comfychair.ui.components.settings.SettingsPage

/**
 * Every LoRA whose trigger words are known or can be filled in, in one place.
 *
 * A LoRA is listed once it has been picked on a generation screen (that is when its file is read), so
 * this page shows what the app already knows rather than scanning the whole `loras` folder: reading
 * every file's header would take a request per file on large libraries.
 */
@Composable
fun LoraTriggerSettingsPage(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val known by LoraTriggerStore.triggers.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { LoraTriggerStore.ensureLoaded(context) }

    SettingsPage(stringResource(R.string.title_settings_lora_triggers), onNavigateBack) {
        if (known.isEmpty()) {
            SettingsGroup {
                row { shapes ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = shapes.shape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.msg_lora_trigger_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        } else {
            SettingsGroup(stringResource(R.string.title_settings_lora_triggers_known)) {
                known.forEach { (name, trigger) ->
                    row { shapes ->
                        LoraTriggerSettingsRow(
                            name = name,
                            trigger = trigger,
                            shapes = shapes,
                            busy = busy == name,
                            onEdit = { editing = name },
                            onRefetch = {
                                scope.launch {
                                    busy = name
                                    LoraTriggerStore.ensureFetched(context, name, refetch = true)
                                    busy = null
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    editing?.let { name ->
        LoraTriggerEditDialog(
            name = name,
            words = known[name]?.words.orEmpty(),
            onDismiss = { editing = null },
            onSave = { words ->
                LoraTriggerStore.setManualWords(context, name, words)
                editing = null
            },
            onResetToDefault = {
                scope.launch {
                    LoraTriggerStore.resetToDefault(context, name)
                    Toast.makeText(context, R.string.msg_lora_trigger_restored, Toast.LENGTH_SHORT).show()
                    editing = null
                }
            }
        )
    }
}

/**
 * One LoRA: what it is, whether its words go into the prompt, and the one action that helps next —
 * read the file again, or fill the words in by hand (tapping the row).
 */
@Composable
private fun LoraTriggerSettingsRow(
    name: String,
    trigger: LoraTrigger,
    shapes: ListItemShapes,
    busy: Boolean,
    onEdit: () -> Unit,
    onRefetch: () -> Unit
) {
    val context = LocalContext.current
    val folder = name.replace('\\', '/').substringBeforeLast('/', "")
    val fileName = name.replace('\\', '/').substringAfterLast('/').removeSuffix(".safetensors")

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = shapes.shape,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    if (folder.isNotEmpty()) {
                        Text(
                            text = folder,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TextButton(onClick = if (trigger.words.isEmpty()) onEdit else onRefetch, enabled = !busy) {
                    Text(
                        text = when {
                            busy -> stringResource(R.string.label_lora_trigger_reading)
                            trigger.words.isNotEmpty() -> stringResource(R.string.button_lora_trigger_refetch)
                            trigger.failure != null -> stringResource(R.string.button_lora_trigger_retry)
                            else -> stringResource(R.string.button_lora_trigger_fill)
                        },
                        maxLines = 1
                    )
                }
            }

            LoraTriggerSummary(
                trigger = trigger,
                onEnabledChange = { LoraTriggerStore.setEnabled(context, name, it) },
                onToggleWord = { LoraTriggerStore.toggleWord(context, name, it) },
                onEdit = onEdit,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

