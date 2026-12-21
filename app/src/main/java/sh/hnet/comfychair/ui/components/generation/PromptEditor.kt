package sh.hnet.comfychair.ui.components.generation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.hnet.comfychair.R
import sh.hnet.comfychair.model.PromptComposition
import sh.hnet.comfychair.model.PromptPreset
import sh.hnet.comfychair.model.PromptTemplates
import sh.hnet.comfychair.task.OptimizeRunner
import sh.hnet.comfychair.ui.components.LocalAppSnackbarHostState
import sh.hnet.comfychair.ui.components.DialogStatusBarIcons
import sh.hnet.comfychair.ui.components.PromptClearUndo
import sh.hnet.comfychair.ui.components.PromptCount
import sh.hnet.comfychair.ui.components.PromptOptimizeSheet
import sh.hnet.comfychair.ui.components.config.CommonGenerationState
import sh.hnet.comfychair.ui.components.shared.PromptPresetDropdown
import sh.hnet.comfychair.ui.components.shared.TooltipIconButton
import sh.hnet.comfychair.ui.components.shared.rememberSpellCheckVisualTransformation
import sh.hnet.comfychair.ui.components.shared.shortElapsed
import sh.hnet.comfychair.viewmodel.PromptPresetUiState
import sh.hnet.comfychair.viewmodel.PromptPresetViewModel

/** The two prompts of a workflow, as tabs of the prompt editor. */
enum class PromptTab { POSITIVE, NEGATIVE }

private val ComposerShape = RoundedCornerShape(24.dp)

/**
 * The prompt in the dock and its full-screen editor.
 * The dock allows direct inline editing (fixed 3-line height), with top-right Clear and bottom-right Fullscreen expand.
 */
@Composable
fun PromptDock(
    state: CommonGenerationState,
    onPositiveChange: (String) -> Unit,
    onNegativeChange: (String) -> Unit,
    preview: Bitmap?,
    presetViewModel: PromptPresetViewModel,
    presetUiState: PromptPresetUiState,
    spellCheckEnabled: Boolean,
    generateEnabled: Boolean,
    onGenerate: () -> Unit,
    /** 记住「清空的是哪一格」：离开这一页再回来，只要还在时限里且那一格还空着，原文还能撤销回来 */
    undoKey: String,
    // The optimizer's template is written for still images, so only the image-from-text screen offers it.
    optimizeEnabled: Boolean = false
) {
    val hasPositive = state.capabilities.hasPositivePrompt
    val hasNegative = state.capabilities.hasNegativePrompt
    if (!hasPositive && !hasNegative) return
    val context = LocalContext.current
    var editorTab by rememberSaveable { mutableStateOf<PromptTab?>(null) }
    var showOptimizeSheet by rememberSaveable { mutableStateOf(false) }
    val optimizeAction: (() -> Unit)? = if (optimizeEnabled) ({ showOptimizeSheet = true }) else null

    val snackbar = LocalAppSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val positiveKey = "$undoKey:positive"
    val negativeKey = "$undoKey:negative"
    fun keyOf(tab: PromptTab) = if (tab == PromptTab.POSITIVE) positiveKey else negativeKey

    val positiveChange: (String) -> Unit = {
        PromptClearUndo.onTyped(positiveKey, it)
        onPositiveChange(it)
        presetViewModel.clearActivePreset()
    }

    val negativeChange: (String) -> Unit = {
        PromptClearUndo.onTyped(negativeKey, it)
        onNegativeChange(it)
    }

    /**
     * Clearing takes the whole prompt away in one tap, and undoing happened to live nowhere, so
     * one wrong thumb press cost the text. Every clear now offers it back for a few seconds; the
     * preset marker comes back too, otherwise the next save would store a second copy of it.
     * 记录留在 PromptClearUndo 里，不跟这一页走：切去别的页签再回来，提示条会再摆一次。
     */
    fun offerUndo(tab: PromptTab, cleared: String, preset: String?) {
        val host = snackbar ?: return
        scope.launch {
            val result = host.showSnackbar(
                message = context.getString(R.string.prompt_cleared),
                actionLabel = context.getString(R.string.button_undo),
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                PromptClearUndo.clear()
                if (tab == PromptTab.POSITIVE) {
                    onPositiveChange(cleared)
                    presetViewModel.restoreActivePreset(preset)
                } else {
                    onNegativeChange(cleared)
                }
            }
        }
    }

    fun clearWithUndo(tab: PromptTab) {
        val cleared = if (tab == PromptTab.POSITIVE) state.positivePrompt else state.negativePrompt
        if (cleared.isEmpty()) return
        val preset = presetUiState.activePresetId
        if (tab == PromptTab.POSITIVE) positiveChange("") else negativeChange("")
        PromptClearUndo.record(keyOf(tab), cleared, tag = if (tab == PromptTab.POSITIVE) preset else null)
        offerUndo(tab, cleared, preset)
    }

    // 回到这一页时（或全屏编辑关掉之后）：记录没过期、那一格还空着，就把「已清空 · 撤销」再摆出来
    LaunchedEffect(editorTab) {
        if (editorTab != null) return@LaunchedEffect
        for (tab in listOf(PromptTab.POSITIVE, PromptTab.NEGATIVE)) {
            val text = if (tab == PromptTab.POSITIVE) state.positivePrompt else state.negativePrompt
            val offer = PromptClearUndo.pending(keyOf(tab), text) ?: continue
            offerUndo(tab, offer.text, offer.tag)
        }
    }

    if (hasPositive) {
        PromptComposer(
            text = state.positivePrompt,
            onTextChange = positiveChange,
            placeholderRes = R.string.hint_describe_generation,
            spellCheckEnabled = spellCheckEnabled,
            onOpenFullscreen = { editorTab = PromptTab.POSITIVE },
            onClear = { clearWithUndo(PromptTab.POSITIVE) },
            leading = {
                PromptLibraryButton(
                    positivePrompt = state.positivePrompt,
                    presetViewModel = presetViewModel,
                    presetUiState = presetUiState,
                    onOptimizePrompt = optimizeAction
                )
            }
        )
    } else {
        PromptComposer(
            text = state.negativePrompt,
            onTextChange = negativeChange,
            placeholderRes = R.string.hint_negative_prompt,
            spellCheckEnabled = spellCheckEnabled,
            onOpenFullscreen = { editorTab = PromptTab.NEGATIVE },
            onClear = { clearWithUndo(PromptTab.NEGATIVE) }
        )
    }

    editorTab?.let { tab ->
        PromptEditor(
            initialTab = tab,
            hasPositive = hasPositive,
            hasNegative = hasNegative,
            positive = state.positivePrompt,
            onPositiveChange = positiveChange,
            negative = state.negativePrompt,
            onNegativeChange = negativeChange,
            positiveKey = positiveKey,
            negativeKey = negativeKey,
            preview = preview,
            presetViewModel = presetViewModel,
            presetUiState = presetUiState,
            spellCheckEnabled = spellCheckEnabled,
            generateEnabled = generateEnabled,
            onOptimizePrompt = optimizeAction,
            onGenerate = {
                onGenerate()
                editorTab = null
            },
            onDismiss = { editorTab = null }
        )
    }

    if (showOptimizeSheet) {
        PromptOptimizeSheet(
            libraryPrompt = state.positivePrompt,
            onDismiss = { showOptimizeSheet = false },
            onCopy = { text ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("prompt", text))
                Toast.makeText(context, context.getString(R.string.pe_copied), Toast.LENGTH_SHORT).show()
                showOptimizeSheet = false
            },
            onApply = { text ->
                positiveChange(text)
                showOptimizeSheet = false
            }
        )
    }
}

/**
 * Inline-editable 3-line prompt field in the dock.
 * Left: bookmark menu. Center: 3-line editable text field.
 * Right: top-right Clear (×) and bottom-right Fullscreen (⤢), vertically separated to prevent accidental taps.
 */
@Composable
private fun PromptComposer(
    text: String,
    onTextChange: (String) -> Unit,
    placeholderRes: Int,
    spellCheckEnabled: Boolean,
    onOpenFullscreen: () -> Unit,
    onClear: () -> Unit,
    leading: (@Composable () -> Unit)? = null
) {
    val visualTransformation = rememberSpellCheckVisualTransformation(text = text, enabled = spellCheckEnabled)
    Surface(
        shape = ComposerShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 92.dp)
                .padding(
                    start = if (leading != null) 4.dp else 20.dp,
                    end = 4.dp,
                    top = 4.dp,
                    bottom = 4.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leading?.invoke()
            // 三行正文保持原样；字数另起一行放在正文下方、参数条上方，靠右，不占正文也不挡右侧按钮。
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 76.dp)
                    .padding(vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopStart
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = stringResource(placeholderRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            autoCorrectEnabled = spellCheckEnabled
                        ),
                        visualTransformation = visualTransformation,
                        minLines = 3,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    PromptCount(text)
                }
            }
            Column(
                modifier = Modifier.height(84.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (text.isNotEmpty()) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.content_description_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.size(36.dp))
                }
                IconButton(
                    onClick = onOpenFullscreen,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Rounded.OpenInFull,
                        contentDescription = stringResource(R.string.pe_cd_fullscreen),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PromptLibraryButton(
    positivePrompt: String,
    presetViewModel: PromptPresetViewModel,
    presetUiState: PromptPresetUiState,
    onOptimizePrompt: (() -> Unit)? = null,
    showRunningChip: Boolean = true
) {
    PromptPresetDropdown(
        favorites = presetUiState.favorites,
        activePresetId = presetUiState.activePresetId,
        currentPromptIsEmpty = positivePrompt.isBlank(),
        onPresetSelected = { presetViewModel.onPresetSelected(it) },
        onOpenLibrary = { presetViewModel.showLibrary() },
        onSaveCurrentPrompt = { presetViewModel.showSaveDialog(positivePrompt) },
        onResetPrompt = { presetViewModel.resetPrompt() },
        onOptimizePrompt = onOptimizePrompt,
        showRunningChip = showRunningChip
    )
}

/**
 * Full-screen editor for the positive and negative prompts.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PromptEditor(
    initialTab: PromptTab,
    hasPositive: Boolean,
    hasNegative: Boolean,
    positive: String,
    onPositiveChange: (String) -> Unit,
    negative: String,
    onNegativeChange: (String) -> Unit,
    positiveKey: String,
    negativeKey: String,
    preview: Bitmap?,
    presetViewModel: PromptPresetViewModel,
    presetUiState: PromptPresetUiState,
    spellCheckEnabled: Boolean,
    generateEnabled: Boolean,
    onOptimizePrompt: (() -> Unit)?,
    onGenerate: () -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val text = when (tab) {
        PromptTab.POSITIVE -> positive
        PromptTab.NEGATIVE -> negative
    }
    val onTextChange = when (tab) {
        PromptTab.POSITIVE -> onPositiveChange
        PromptTab.NEGATIVE -> onNegativeChange
    }
    // The templates around the words (positive prompt only): the field holds the words written, the template text
    // stays around them
    val composition = if (tab == PromptTab.POSITIVE) presetUiState.compositionOf(positive) else null
    val fieldText = composition?.original ?: text
    var fieldValue by remember(tab) { mutableStateOf(TextFieldValue(fieldText, TextRange(fieldText.length))) }
    if (fieldValue.text != fieldText) {
        fieldValue = fieldValue.copy(text = fieldText, selection = TextRange(fieldText.length))
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(tab) { focusRequester.requestFocus() }

    val optimizeTask by OptimizeRunner.task.collectAsState()

    // Clearing is one tap away from a blank field, so it always leaves a way back. The sheet is
    // its own window: the page's snackbar sits behind it and would never be seen.
    var undoText by remember { mutableStateOf<String?>(null) }
    var undoPreset by remember { mutableStateOf<String?>(null) }
    var undoTab by remember { mutableStateOf<PromptTab?>(null) }
    LaunchedEffect(undoText) {
        if (undoText != null) {
            delay(6000)
            undoText = null
        }
    }
    val clearCurrent: () -> Unit = {
        if (text.isNotEmpty()) {
            undoText = text
            undoPreset = presetUiState.activePresetId
            undoTab = tab
            // 这里也记一份：关掉全屏编辑之后，页面上的提示条还能把原文放回来
            PromptClearUndo.record(
                if (tab == PromptTab.POSITIVE) positiveKey else negativeKey,
                text,
                tag = if (tab == PromptTab.POSITIVE) undoPreset else null
            )
            onTextChange("")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        DialogStatusBarIcons()
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    preview?.let { bitmap ->
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    if (hasPositive && hasNegative) {
                        PromptTabGroup(tab = tab, onTabChange = { tab = it })
                    } else {
                        Text(
                            text = stringResource(
                                if (hasPositive) R.string.tab_prompt_positive else R.string.tab_prompt_negative
                            ),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TooltipIconButton(Icons.Rounded.Check, stringResource(R.string.button_done), onDismiss)
                }

                // Rewriting in the background, said in the one place with room for the full
                // wording. It sits under the top bar rather than in it: preview + tabs + done
                // already fill a 360dp row, and the chip was what pushed Generate into a column.
                optimizeTask?.let { task ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            stringResource(R.string.opt_chip_running, shortElapsed(task.elapsedMs)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Templates around the words written: chips to add one, take one off or keep the text plain
                if (tab == PromptTab.POSITIVE) {
                    TemplateRow(
                        composition = composition,
                        templates = presetUiState.templates,
                        // 套了模板按合成后的完整正文统计
                        countText = positive,
                        onApply = { presetViewModel.onTemplateApplied(it.id, positive) },
                        onRemove = { index -> presetViewModel.onTemplateRemoved(positive, index) },
                        onMerge = { presetViewModel.onTemplateMerged(positive) },
                        onNewTemplate = { presetViewModel.showSaveDialog(PromptTemplates.PLACEHOLDER) }
                    )
                }
                composition?.before?.takeIf { it.isNotBlank() }?.let { shell ->
                    Text(
                        text = shell,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp)
                    )
                }

                // 负向没有模板行，字数放在输入框上方靠右
                if (tab == PromptTab.NEGATIVE) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        PromptCount(text)
                    }
                }

                // Writing area
                TextField(
                    value = fieldValue,
                    onValueChange = {
                        fieldValue = it
                        if (it.text != fieldText) {
                            val wrap = composition
                            if (wrap != null) {
                                // Only the words inside the templates change; the templates stay around them
                                val edited = wrap.copy(original = it.text)
                                onPositiveChange(edited.text)
                                presetViewModel.onCompositionEdited(wrap, edited)
                            } else {
                                onTextChange(it.text)
                            }
                        }
                    },
                    placeholder = {
                        Text(
                            stringResource(
                                when (tab) {
                                    PromptTab.POSITIVE -> R.string.hint_describe_generation
                                    PromptTab.NEGATIVE -> R.string.hint_negative_prompt
                                }
                            )
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        autoCorrectEnabled = spellCheckEnabled
                    ),
                    visualTransformation = rememberSpellCheckVisualTransformation(text = fieldValue.text, enabled = spellCheckEnabled),
                    shape = ComposerShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .focusRequester(focusRequester)
                )
                composition?.after?.takeIf { it.isNotBlank() }?.let { shell ->
                    Text(
                        text = shell,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp)
                    )
                }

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
                            if (undoTab == PromptTab.POSITIVE) onPositiveChange(saved) else onNegativeChange(saved)
                            presetViewModel.restoreActivePreset(undoPreset)
                            undoText = null
                        }) {
                            Text(stringResource(R.string.button_undo))
                        }
                    }
                }

                // Bottom bar. Everything that can change width sits in the weighted left group,
                // which is the only part allowed to take the loss; Generate keeps its size.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clipToBounds(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Deleting the whole prompt used to sit between "save" and "optimize",
                        // where a thumb reaching for optimize hit it first. A backspace icon
                        // promised one character, and the clear-all icon that replaced it still
                        // read as decoration — three bars say nothing on their own. The word does.
                        TextButton(
                            onClick = clearCurrent,
                            enabled = text.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text(
                                stringResource(R.string.prompt_clear_action),
                                fontSize = 14.sp,
                                color = if (text.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        else MaterialTheme.colorScheme.primary
                            )
                        }
                        if (tab == PromptTab.POSITIVE) {
                            PromptLibraryButton(
                                positivePrompt = positive,
                                presetViewModel = presetViewModel,
                                presetUiState = presetUiState,
                                onOptimizePrompt = onOptimizePrompt,
                                showRunningChip = false
                            )
                            if (onOptimizePrompt != null) {
                                Spacer(Modifier.width(4.dp))
                                FilledTonalButton(
                                    onClick = onOptimizePrompt,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.pe_optimize))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val size = ButtonDefaults.MediumContainerHeight
                    Button(
                        onClick = onGenerate,
                        enabled = generateEnabled,
                        modifier = Modifier.heightIn(min = size),
                        contentPadding = ButtonDefaults.contentPaddingFor(size)
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(size))
                        )
                        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(size)))
                        Text(stringResource(R.string.button_generate), fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PromptTabGroup(tab: PromptTab, onTabChange: (PromptTab) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        PromptTab.entries.forEachIndexed { index, item ->
            val selected = item == tab
            ToggleButton(
                checked = selected,
                onCheckedChange = { if (it) onTabChange(item) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    else -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                }
            ) {
                Text(
                    stringResource(
                        when (item) {
                            PromptTab.POSITIVE -> R.string.tab_prompt_positive
                            PromptTab.NEGATIVE -> R.string.tab_prompt_negative
                        }
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/** The templates around the words written: a chip each (tap its cross to take it off), adding one, and merging. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TemplateRow(
    composition: PromptComposition?,
    templates: List<PromptPreset>,
    countText: String,
    onApply: (PromptPreset) -> Unit,
    onRemove: (index: Int) -> Unit,
    onMerge: () -> Unit,
    onNewTemplate: () -> Unit
) {
    val bricks = composition?.bricks ?: emptyList()
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // 模板胶囊可横向滚动，字数固定在这一行右端，不跟着滚走
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bricks.forEachIndexed { index, brick ->
                    InputChip(
                        selected = true,
                        onClick = { onRemove(index) },
                        label = { Text(brick.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.prompt_template_remove),
                                modifier = Modifier.size(InputChipDefaults.IconSize)
                            )
                        }
                    )
                }
                AddTemplateChip(
                    templates = templates,
                    onApply = onApply,
                    onNewTemplate = onNewTemplate
                )
            }
            Spacer(Modifier.width(8.dp))
            PromptCount(countText)
        }
        if (bricks.isNotEmpty()) {
            TextButton(
                onClick = onMerge,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(stringResource(R.string.prompt_template_merge), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Add a template: the library's templates in a menu; a new one (a prompt with {prompt}) when there are none yet. */
@Composable
private fun AddTemplateChip(
    templates: List<PromptPreset>,
    onApply: (PromptPreset) -> Unit,
    onNewTemplate: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { if (templates.isEmpty()) onNewTemplate() else expanded = true },
            label = {
                Text(stringResource(if (templates.isEmpty()) R.string.prompt_template_new else R.string.prompt_template_add))
            },
            leadingIcon = {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
            }
        )
        DropdownMenuPopup(expanded = expanded, onDismissRequest = { expanded = false }) {
            val count = templates.size.coerceAtLeast(1)
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, count)) {
                templates.forEachIndexed { i, preset ->
                    DropdownMenuItem(
                        text = { Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        shape = MenuDefaults.itemShape(i, count).shape,
                        onClick = {
                            expanded = false
                            onApply(preset)
                        }
                    )
                }
            }
        }
    }
}
