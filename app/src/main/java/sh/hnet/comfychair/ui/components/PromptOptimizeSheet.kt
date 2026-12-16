package sh.hnet.comfychair.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.hnet.comfychair.R
import sh.hnet.comfychair.storage.NoveltyStore
import sh.hnet.comfychair.storage.OptimizeHistoryStore
import sh.hnet.comfychair.storage.OptimizeRecord
import sh.hnet.comfychair.storage.PromptTemplateStore
import sh.hnet.comfychair.storage.PromptTemplates
import sh.hnet.comfychair.viewmodel.PromptOptimizerViewModel

/**
 * Rewrite sheet for the composer output.
 *
 * The input field is pre-filled with what the tag library produced but stays fully
 * editable — typing a description over it is the free-text path, so there is no second
 * entry point to maintain.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptOptimizeSheet(
    libraryPrompt: String,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onApply: ((String) -> Unit)? = null,
    viewModel: PromptOptimizerViewModel = viewModel()
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.initialize(context) }

    val state by viewModel.optimize.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val currentId by viewModel.currentId.collectAsStateWithLifecycle()
    val provider = providers.firstOrNull { it.id == currentId } ?: providers.firstOrNull()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var input by remember { mutableStateOf(libraryPrompt) }
    var resultDraft by remember { mutableStateOf("") }
    var providerMenu by remember { mutableStateOf(false) }
    var templateMenu by remember { mutableStateOf(false) }
    var templateVersion by remember { mutableIntStateOf(0) }
    var noveltyEnabled by remember { mutableStateOf(NoveltyStore.isEnabled(context)) }
    var showNoveltyHelp by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var changeDraft by remember { mutableStateOf("") }
    var templateHasReport by remember { mutableStateOf(true) }
    var historyRows by remember { mutableStateOf(emptyList<OptimizeRecord>()) }

    val allTemplates = remember(templateVersion) { PromptTemplateStore.load(context) }
    val activeTemplate = remember(templateVersion, allTemplates) { PromptTemplateStore.active(context) }
    val isCreativeTemplate = activeTemplate.id == PromptTemplates.CREATIVE_ID ||
        activeTemplate.sourceName == stringResource(R.string.tpl_builtin_creative_name) ||
        activeTemplate.name == stringResource(R.string.tpl_builtin_creative_name)

    // Parsing up to a hundred records off the main thread: the sheet must open instantly.
    LaunchedEffect(Unit) {
        historyRows = withContext(Dispatchers.IO) { OptimizeHistoryStore.all(context) }
    }

    LaunchedEffect(templateVersion) {
        // A custom template saved before this feature has no report section, and the box must say
        // so instead of silently looking like the model forgot.
        templateHasReport = withContext(Dispatchers.IO) {
            val body = runCatching { PromptTemplateStore.active(context).body }.getOrDefault("")
            body.contains("CHANGE REPORT") || body.contains("[调整]")
        }
    }

    LaunchedEffect(state.result) {
        if (state.result.isNotBlank()) resultDraft = state.result
    }

    // Streaming keeps rewriting the body, so the detail needs a key of its own: on the final report
    // the body is already complete and only this value moves. It also covers clearing the run.
    LaunchedEffect(state.detail) {
        changeDraft = state.detail
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.opt_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { historyOpen = true }) {
                    Text(stringResource(R.string.opt_history, historyRows.size, OptimizeHistoryStore.MAX_RECORDS))
                }
                Spacer(Modifier.width(4.dp))
                Box {
                    AssistChip(
                        onClick = { templateMenu = true },
                        label = {
                            Text(
                                activeTemplate.name,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = templateMenu,
                        onDismissRequest = { templateMenu = false }
                    ) {
                        allTemplates.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Text(item.name, maxLines = 1)
                                },
                                leadingIcon = {
                                    if (item.id == activeTemplate.id) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    } else {
                                        Spacer(Modifier.width(24.dp))
                                    }
                                },
                                onClick = {
                                    PromptTemplateStore.setActive(context, item.id)
                                    templateVersion++
                                    templateMenu = false
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                Box {
                    AssistChip(
                        onClick = { providerMenu = true },
                        label = {
                            Text(
                                provider?.name?.ifBlank { stringResource(R.string.po_unnamed_provider) } ?: stringResource(R.string.po_status_unconfigured),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = providerMenu,
                        onDismissRequest = { providerMenu = false }
                    ) {
                        providers.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Text(item.name.ifBlank { stringResource(R.string.po_unnamed_provider) }, maxLines = 1)
                                },
                                leadingIcon = {
                                    if (item.id == currentId) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    } else {
                                        Spacer(Modifier.width(24.dp))
                                    }
                                },
                                onClick = {
                                    viewModel.select(item.id)
                                    viewModel.clearResult()
                                    input = libraryPrompt
                                    resultDraft = ""
                                    providerMenu = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.opt_input),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (isCreativeTemplate) {
                    FilterChip(
                        selected = noveltyEnabled,
                        onClick = {
                            noveltyEnabled = !noveltyEnabled
                            NoveltyStore.setEnabled(context, noveltyEnabled)
                        },
                        leadingIcon = if (noveltyEnabled) {
                            { Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp)) }
                        } else null,
                        label = { Text(stringResource(R.string.opt_novelty_title), fontSize = 11.5.sp) }
                    )
                    IconButton(
                        onClick = { showNoveltyHelp = true },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            Icons.Outlined.HelpOutline,
                            contentDescription = stringResource(R.string.opt_novelty_help_title),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    stringResource(R.string.opt_chars, input.length),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (input != libraryPrompt) {
                    TextButton(onClick = { input = libraryPrompt }) { Text(stringResource(R.string.opt_use_library)) }
                }
            }

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(stringResource(R.string.opt_input_hint)) },
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp, max = 220.dp)
            )

            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { viewModel.runOptimize(input) },
                    enabled = !state.running && input.isNotBlank()
                ) {
                    if (state.running) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(16.dp).height(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.opt_running))
                    } else {
                        Text(if (state.hasResult) stringResource(R.string.opt_rerun) else stringResource(R.string.opt_start))
                    }
                }
                Spacer(Modifier.width(12.dp))
                 Text(
                     when {
                         provider == null -> stringResource(R.string.opt_need_provider)
                         !provider.isUsable -> stringResource(R.string.opt_provider_incomplete)
                         state.hasResult && !state.running -> if (state.promptTokens > 0) {
                             stringResource(
                                 R.string.opt_summary_usage,
                                 formatSeconds(state.elapsedMs),
                                 state.promptTokens,
                                 state.completionTokens
                             )
                         } else {
                             stringResource(R.string.opt_summary_plain, formatSeconds(state.elapsedMs))
                         }
                         else -> stringResource(R.string.opt_output_lang, if (provider.english) stringResource(R.string.opt_lang_english) else stringResource(R.string.opt_lang_chinese))
                     },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.thinkingRejected) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.opt_fallback_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (state.running) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(
                            R.string.opt_progress,
                            formatSeconds(state.elapsedMs),
                            state.result.length
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.cancelOptimize() }) {
                        Text(stringResource(R.string.opt_stop), color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            state.error?.let { error ->
                Spacer(Modifier.height(10.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                state.errorDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.po_raw_response) + detail.take(220),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.hasResult ||
                (state.error == null && !state.running && resultDraft.isNotBlank())
            ) {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.opt_result),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        stringResource(R.string.opt_chars, resultDraft.length),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = resultDraft,
                    onValueChange = { resultDraft = it },
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp)
                )
                Spacer(Modifier.height(8.dp))
                ChangeReportBox(detail = changeDraft, templateHasReport = templateHasReport)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.opt_result_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.runOptimize(input, force = true) },
                        enabled = !state.running,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.opt_again)) }
                    if (onApply != null) {
                        OutlinedButton(
                            onClick = { onCopy(resultDraft) },
                            enabled = !state.running && resultDraft.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.common_copy)) }
                        Button(
                            onClick = { onApply(resultDraft) },
                            enabled = !state.running && resultDraft.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.opt_apply)) }
                    } else {
                        Button(
                            onClick = { onCopy(resultDraft) },
                            enabled = !state.running && resultDraft.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.common_copy)) }
                    }
                }
            }
        }
    }

    if (historyOpen) {
        OptimizeHistorySheet(
            rows = historyRows,
            onDismiss = { historyOpen = false },
            onPick = { record ->
                input = record.input
                resultDraft = record.output
                // Records written before this feature carry no detail; the box says so plainly.
                changeDraft = record.detail
                historyOpen = false
            },
            onToggleFavorite = { id ->
                historyRows = OptimizeHistoryStore.toggleFavorite(context, id)
            },
            onDelete = { id ->
                historyRows = OptimizeHistoryStore.remove(context, id)
            },
            onClear = {
                OptimizeHistoryStore.clear(context)
                historyRows = emptyList()
            }
        )
    }

    if (showNoveltyHelp) {
        AlertDialog(
            onDismissRequest = { showNoveltyHelp = false },
            title = { Text(stringResource(R.string.opt_novelty_help_title)) },
            text = { Text(stringResource(R.string.opt_novelty_help_content)) },
            confirmButton = {
                TextButton(onClick = { showNoveltyHelp = false }) {
                    Text(stringResource(R.string.h3_ok))
                }
            }
        )
    }
}

/** 58374 -> "58.4": the unit lives in the string so both languages can word it. */
private fun formatSeconds(ms: Long): String =
    String.format(java.util.Locale.US, "%.1f", ms / 1000.0)
