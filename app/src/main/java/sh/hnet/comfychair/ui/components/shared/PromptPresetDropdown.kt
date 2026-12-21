package sh.hnet.comfychair.ui.components.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.model.PromptPreset
import sh.hnet.comfychair.task.OptimizeRunner

/**
 * The prompt library menu (Expressive grouped menu, like the workflow menu): favorites with the one in use checked, then
 * the library and saving the current prompt, and apart, resetting the prompt.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PromptPresetDropdown(
    favorites: List<PromptPreset>,
    activePresetId: String?,
    currentPromptIsEmpty: Boolean,
    onPresetSelected: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onSaveCurrentPrompt: () -> Unit,
    onResetPrompt: () -> Unit = {},
    onOptimizePrompt: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /**
     * The "still running" chip next to the icon. The full-screen editor turns it off because the
     * same chip now lives in its top bar, where there is room for the full wording.
     */
    showRunningChip: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }
    val close = { expanded = false }

    val optimizeTask by OptimizeRunner.task.collectAsState()

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box {
        IconButton(onClick = { expanded = true }) {
            // The open notebook replaced the plain bookmark in both cases: at 24 dp the star perched on
            // the bookmark's edge read as noise, while a page with a spark says "saved prompts" and
            // still carries the AI mark. The filled form marks the preset in use.
            Icon(
                painter = painterResource(
                    if (activePresetId != null) R.drawable.ic_prompt_library_filled
                    else R.drawable.ic_prompt_library_outline
                ),
                contentDescription = stringResource(R.string.button_prompt_presets),
                tint = if (activePresetId != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val groupCount = if (favorites.isNotEmpty()) 3 else 2
        DropdownMenuPopup(expanded = expanded, onDismissRequest = close) {
            var group = 0
            if (favorites.isNotEmpty()) {
                // The favorites can be many: they scroll in what the actions below leave. The weight goes on a box around the
                // group, as the group puts its modifier on its inner column, where the menu's column can't see it
                Box(Modifier.weight(1f, fill = false)) {
                    DropdownMenuGroup(shapes = MenuDefaults.groupShape(group++, groupCount), modifier = Modifier.menuScroll()) {
                        Text(
                            text = stringResource(R.string.prompt_library_filter_favorites),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
                        )
                        favorites.forEachIndexed { index, preset ->
                            val selected = preset.id == activePresetId
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            preset.prompt,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                shape = MenuDefaults.itemShape(index, favorites.size).shape,
                                leadingIcon = {
                                    if (selected) Icon(Icons.Rounded.Check, contentDescription = null) else Spacer(Modifier.size(24.dp))
                                },
                                onClick = {
                                    close()
                                    onPresetSelected(preset.id)
                                },
                                modifier = Modifier
                                    .widthIn(max = 280.dp)
                                    .semantics {
                                        role = Role.RadioButton
                                        this.selected = selected
                                    }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            }
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(group++, groupCount)) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.prompt_presets_open_library)) },
                    shape = MenuDefaults.itemShape(0, 2).shape,
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.LibraryBooks, contentDescription = null) },
                    onClick = {
                        close()
                        onOpenLibrary()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.prompt_presets_save_current)) },
                    shape = MenuDefaults.itemShape(1, 2).shape,
                    enabled = !currentPromptIsEmpty,
                    leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, contentDescription = null) },
                    onClick = {
                        close()
                        onSaveCurrentPrompt()
                    }
                )
            }
            Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(group, groupCount)) {
                if (onOptimizePrompt != null) {
                    val primary = MaterialTheme.colorScheme.primary
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.preset_optimize_prompt), color = primary) },
                        shape = MenuDefaults.itemShape(0, 1).shape,
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = primary) },
                        onClick = {
                            close()
                            onOptimizePrompt()
                        }
                    )
                } else {
                    val error = MaterialTheme.colorScheme.error
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.prompt_preset_reset_prompt), color = error) },
                        shape = MenuDefaults.itemShape(0, 1).shape,
                        leadingIcon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = error) },
                        onClick = {
                            close()
                            onResetPrompt()
                        }
                    )
                }
            }
        }
        }

        // A rewrite keeps running after the sheet closes; without this the only sign of life
        // was the queue sheet, which nobody opens at that moment. Next to a three-line field the
        // wording has to stay short: a spinner plus the clock says the same thing in ~60dp
        // instead of ~130dp, and the dock has no room to spare.
        if (showRunningChip) optimizeTask?.let { task ->
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(start = 7.dp, end = 9.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(10.dp),
                        strokeWidth = 1.4.dp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        shortElapsed(task.elapsedMs),
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

/** 23000 ms -> "00:23"; the chip is a glance, so no decimals. Shared with the full-screen top bar. */
internal fun shortElapsed(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
