@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package sh.hnet.comfychair.ui.screens.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.storage.MediaStorageMode
import sh.hnet.comfychair.ui.components.settings.ConfirmDestructiveDialog
import sh.hnet.comfychair.ui.components.settings.SettingsDescription
import sh.hnet.comfychair.ui.components.settings.SettingsGroup
import sh.hnet.comfychair.ui.components.settings.SettingsPage
import sh.hnet.comfychair.ui.components.settings.SettingsRadioRow
import sh.hnet.comfychair.ui.components.settings.SettingsSwitchRow
import sh.hnet.comfychair.ui.components.settings.SettingsValueNavRow
import sh.hnet.comfychair.viewmodel.SettingsViewModel

/** Connection: auto-connect, and offline mode (only with media stored on the device, where its cache lives). */
@Composable
fun ConnectionSettingsPage(viewModel: SettingsViewModel, onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val autoConnect by viewModel.isAutoConnectEnabled.collectAsState()
    val offlineMode by viewModel.isOfflineMode.collectAsState()
    val mediaStorageMode by viewModel.mediaStorageMode.collectAsState()
    val offlineAvailable = mediaStorageMode == MediaStorageMode.DEVICE

    SettingsPage(stringResource(R.string.title_settings_connection), onNavigateBack) {
        SettingsGroup {
            row { shapes ->
                SettingsSwitchRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_auto_connect),
                    supporting = stringResource(R.string.desc_auto_connect),
                    checked = autoConnect,
                    onCheckedChange = { viewModel.setAutoConnectEnabled(context, it) }
                )
            }
            row { shapes ->
                SettingsSwitchRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_offline_mode),
                    supporting = stringResource(
                        if (offlineAvailable) R.string.desc_offline_mode else R.string.msg_offline_mode_requires_disk_cache
                    ),
                    checked = offlineMode,
                    enabled = offlineAvailable,
                    onCheckedChange = { viewModel.setOfflineMode(context, it) }
                )
            }
        }
    }
}

/** Generation: live preview, prompt spell check, and the burst notification. */
@Composable
fun GenerationSettingsPage(viewModel: SettingsViewModel, onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val livePreview by viewModel.isLivePreviewEnabled.collectAsState()
    val spellCheck by viewModel.isPromptSpellCheckEnabled.collectAsState()
    val h3Preview by viewModel.isH3PreviewEnabled.collectAsState()
    val burstTimeout by viewModel.burstSegmentTimeoutSec.collectAsState()
    val burstNotify by viewModel.isBurstNotifyEnabled.collectAsState()
    var showBurstTimeout by remember { mutableStateOf(false) }
    // 常驻通知要用户点头才能显示。Android 13 起是运行时权限，之前装好就有。
    val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    fun needsNotificationPermission(): Boolean =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.refreshH3Preview(context)
    }

    SettingsPage(stringResource(R.string.title_settings_generation), onNavigateBack) {
        SettingsGroup {
            row { shapes ->
                SettingsSwitchRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_live_preview),
                    supporting = stringResource(R.string.desc_live_preview),
                    checked = livePreview,
                    onCheckedChange = { viewModel.setLivePreviewEnabled(context, it) }
                )
            }
            // H3 only, and only about the step-by-step frames: off removes the preview node from the
            // payload, so a long video run does not pay for a picture it never looks at.
            row { shapes ->
                SettingsSwitchRow(
                    shapes = shapes,
                    title = stringResource(R.string.settings_h3_preview_title),
                    supporting = stringResource(R.string.settings_h3_preview_sub),
                    checked = h3Preview && livePreview,
                    onCheckedChange = { viewModel.setH3PreviewEnabled(context, it) }
                )
            }
            row { shapes ->
                SettingsSwitchRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_prompt_spell_check),
                    supporting = stringResource(R.string.desc_prompt_spell_check),
                    checked = spellCheck,
                    onCheckedChange = { viewModel.setPromptSpellCheckEnabled(context, it) }
                )
            }
            // 连拍每段等多久由手机决定：提交时随链发给服务器，超时这一段被取消、整条链停下。
            row { shapes ->
                SettingsValueNavRow(
                    shapes = shapes,
                    title = stringResource(R.string.settings_burst_timeout_title),
                    supporting = stringResource(R.string.settings_burst_timeout_sub),
                    value = burstTimeoutLabel(context, burstTimeout),
                    onClick = { showBurstTimeout = true }
                )
            }
            // 连拍在服务器上跑，手机锁屏后没人读进度；这个开关就是让它在后台继续读。
            row { shapes ->
                SettingsSwitchRow(
                    shapes = shapes,
                    title = stringResource(R.string.settings_burst_notify_title),
                    supporting = stringResource(R.string.settings_burst_notify_sub),
                    checked = burstNotify,
                    onCheckedChange = { enabled ->
                        // 权限被拒也照样记下开关：设置是自己的选择，通知由系统决定能不能显示。
                        if (enabled && needsNotificationPermission()) {
                            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        viewModel.setBurstNotifyEnabled(context, enabled)
                    }
                )
            }
        }
    }

    if (showBurstTimeout) {
        BurstTimeoutDialog(
            current = burstTimeout,
            onPick = {
                viewModel.setBurstSegmentTimeoutSeconds(context, it)
                showBurstTimeout = false
            },
            onDismiss = { showBurstTimeout = false }
        )
    }
}

/** 秒数说成人话：整小时按小时，其余按分钟。 */
private fun burstTimeoutLabel(context: Context, seconds: Int): String =
    if (seconds % 3600 == 0) {
        context.getString(R.string.settings_burst_timeout_value_hours, seconds / 3600)
    } else {
        context.getString(R.string.settings_burst_timeout_value_minutes, seconds / 60)
    }

/**
 * 单段最长等待的选择：几个常用档位加一项自定义分钟数。
 * 取值范围跟着插件走（30 分钟到 24 小时），越界的输入在这里就被挡住。
 */
@Composable
private fun BurstTimeoutDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val presets = listOf(1800, 3600, 7200, 14400)
    var custom by remember { mutableStateOf(false) }
    var minutes by remember { mutableStateOf((current / 60).toString()) }

    val minMinutes = AppSettings.BURST_SEGMENT_TIMEOUT_MIN / 60
    val maxMinutes = AppSettings.BURST_SEGMENT_TIMEOUT_MAX / 60

    if (custom) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.settings_burst_timeout_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = minutes,
                        onValueChange = { minutes = it.filter { ch -> ch.isDigit() }.take(4) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_burst_timeout_custom_label)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        )
                    )
                    Text(
                        stringResource(R.string.settings_burst_timeout_custom_range),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            },
            confirmButton = {
                val parsed = minutes.toIntOrNull()
                TextButton(
                    enabled = parsed != null && parsed in minMinutes..maxMinutes,
                    onClick = { parsed?.let { onPick(it * 60) } }
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_burst_timeout_title)) },
        text = {
            Column {
                presets.forEach { seconds ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(seconds) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = current == seconds, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(burstTimeoutLabel(context, seconds))
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { custom = true }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = current !in presets, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_burst_timeout_custom))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

/**
 * Media and privacy: where generated media are kept, each option with its consequences. Switching to memory only
 * deletes the media stored on the device, so it's confirmed when there are any.
 */
@Composable
fun MediaPrivacySettingsPage(viewModel: SettingsViewModel, onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val mode by viewModel.mediaStorageMode.collectAsState()
    var confirmMemoryOnly by remember { mutableStateOf(false) }

    SettingsPage(stringResource(R.string.title_settings_media_privacy), onNavigateBack) {
        SettingsDescription(stringResource(R.string.desc_settings_cache))
        SettingsGroup {
            row { shapes ->
                SettingsRadioRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_media_storage_memory_only),
                    supporting = stringResource(R.string.desc_media_storage_memory_only),
                    selected = mode == MediaStorageMode.MEMORY_ONLY,
                    onSelect = {
                        if (mode == MediaStorageMode.MEMORY_ONLY) return@SettingsRadioRow
                        if (viewModel.hasStoredMedia(context)) confirmMemoryOnly = true
                        else viewModel.setMediaStorageMode(context, MediaStorageMode.MEMORY_ONLY)
                    }
                )
            }
            row { shapes ->
                SettingsRadioRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_media_storage_memory_persisted),
                    supporting = stringResource(R.string.desc_media_storage_memory_persisted),
                    selected = mode == MediaStorageMode.MEMORY_PERSISTED,
                    onSelect = { viewModel.setMediaStorageMode(context, MediaStorageMode.MEMORY_PERSISTED) }
                )
            }
            row { shapes ->
                SettingsRadioRow(
                    shapes = shapes,
                    title = stringResource(R.string.label_media_storage_device),
                    supporting = stringResource(R.string.desc_media_storage_device),
                    selected = mode == MediaStorageMode.DEVICE,
                    onSelect = { viewModel.setMediaStorageMode(context, MediaStorageMode.DEVICE) }
                )
            }
        }
    }

    if (confirmMemoryOnly) {
        ConfirmDestructiveDialog(
            title = stringResource(R.string.title_media_storage_memory_only_confirm),
            text = stringResource(R.string.msg_media_storage_memory_only_confirm),
            confirmLabel = stringResource(R.string.button_delete),
            icon = Icons.Rounded.Memory,
            onConfirm = { viewModel.setMediaStorageMode(context, MediaStorageMode.MEMORY_ONLY) },
            onDismiss = { confirmMemoryOnly = false }
        )
    }
}

/** A language the app is translated to, by its own name; an empty tag follows the system. */
class LanguageOption(val localeTag: String, @StringRes val nameRes: Int)

/** System default first, then by native name. */
val appLanguages = listOf(
    LanguageOption("", R.string.language_system_default),
    LanguageOption("en", R.string.language_name_en),
    LanguageOption("zh", R.string.language_name_zh)
)

/** The app's language tag; empty when it follows the system. */
fun currentLanguageTag(context: Context): String {
    val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
    return if (locales.isEmpty) "" else locales.get(0)?.language ?: ""
}

/** Language: one choice among the translations; the system recreates the activity in the new language. */
@Composable
fun LanguageSettingsPage(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val current = remember { currentLanguageTag(context) }

    SettingsPage(stringResource(R.string.title_settings_language_page), onNavigateBack) {
        SettingsGroup {
            appLanguages.forEach { language ->
                row { shapes ->
                    SettingsRadioRow(
                        shapes = shapes,
                        title = stringResource(language.nameRes),
                        selected = language.localeTag == current,
                        onSelect = {
                            if (language.localeTag == current) return@SettingsRadioRow
                            context.getSystemService(LocaleManager::class.java).applicationLocales =
                                if (language.localeTag.isEmpty()) LocaleList.getEmptyLocaleList()
                                else LocaleList.forLanguageTags(language.localeTag)
                        }
                    )
                }
            }
        }
    }
}

/** Edge routers of the workflow editor, with their names. */
val edgeRouters = listOf("hermite" to R.string.option_edge_router_hermite, "bezier" to R.string.option_edge_router_bezier)

/** Workflow editor: how connections are drawn. */
@Composable
fun WorkflowEditorSettingsPage(viewModel: SettingsViewModel, onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val routerId by viewModel.edgeRouterId.collectAsState()

    SettingsPage(stringResource(R.string.title_settings_workflow_editor), onNavigateBack) {
        // How connections are drawn: one choice
        SettingsGroup(stringResource(R.string.label_edge_style)) {
            edgeRouters.forEach { (id, label) ->
                row { shapes ->
                    SettingsRadioRow(
                        shapes = shapes,
                        title = stringResource(label),
                        selected = id == routerId,
                        onSelect = { viewModel.setEdgeRouterId(context, id) }
                    )
                }
            }
        }
    }
}

