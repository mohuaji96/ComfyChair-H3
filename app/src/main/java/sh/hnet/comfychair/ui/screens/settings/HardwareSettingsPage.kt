package sh.hnet.comfychair.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.ui.components.settings.SettingsPage

/**
 * 状态灯浮层里的硬件读数：开不开、显示哪几项、多久读一次。
 *
 * 这些读数只在浮层打开时去问服务器，所以这里的间隔不是常驻轮询的节拍——它决定的是
 * 你盯着那个浮层看的时候，数字多久跳一次。
 */
@Composable
fun HardwareSettingsPage(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    var monitor by remember { mutableStateOf(AppSettings.isHardwareMonitorEnabled(context)) }
    var interval by remember { mutableStateOf(AppSettings.getHardwareIntervalSeconds(context)) }
    var ram by remember { mutableStateOf(AppSettings.isHardwareShown(context, AppSettings.HardwareItem.RAM)) }
    var gpu by remember { mutableStateOf(AppSettings.isHardwareShown(context, AppSettings.HardwareItem.GPU_UTIL)) }
    var vram by remember { mutableStateOf(AppSettings.isHardwareShown(context, AppSettings.HardwareItem.VRAM)) }
    var temp by remember { mutableStateOf(AppSettings.isHardwareShown(context, AppSettings.HardwareItem.GPU_TEMP)) }

    SettingsPage(stringResource(R.string.title_settings_hardware), onNavigateBack) {
        Text(
            text = stringResource(R.string.desc_settings_hardware_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        Spacer(Modifier.height(6.dp))

        GroupCard {
            ToggleRow(
                title = stringResource(R.string.hw_setting_monitor),
                note = stringResource(R.string.hw_setting_monitor_note),
                checked = monitor,
                onChange = {
                    monitor = it
                    AppSettings.setHardwareMonitorEnabled(context, it)
                }
            )
        }

        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.hw_setting_items))
        GroupCard {
            // 总开关关着的时候这四项留着但按不动：位置先记住，回头打开开关就恢复。
            ItemRow(
                stringResource(R.string.h3_hw_ram),
                ram,
                monitor
            ) { ram = it; AppSettings.setHardwareShown(context, AppSettings.HardwareItem.RAM, it) }
            ItemRow(
                stringResource(R.string.h3_hw_gpu_util),
                gpu,
                monitor
            ) { gpu = it; AppSettings.setHardwareShown(context, AppSettings.HardwareItem.GPU_UTIL, it) }
            ItemRow(
                stringResource(R.string.h3_hw_vram),
                vram,
                monitor
            ) { vram = it; AppSettings.setHardwareShown(context, AppSettings.HardwareItem.VRAM, it) }
            ItemRow(
                stringResource(R.string.h3_hw_gpu_temp),
                temp,
                monitor
            ) { temp = it; AppSettings.setHardwareShown(context, AppSettings.HardwareItem.GPU_TEMP, it) }
        }

        Spacer(Modifier.height(14.dp))
        SectionLabel(stringResource(R.string.hw_setting_interval))
        GroupCard {
            AppSettings.HARDWARE_INTERVALS.forEach { seconds ->
                IntervalRow(
                    label = stringResource(R.string.hw_setting_interval_value, seconds),
                    selected = interval == seconds,
                    enabled = monitor
                ) {
                    interval = seconds
                    AppSettings.setHardwareIntervalSeconds(context, seconds)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.hw_setting_intro),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
    ) {
        content()
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 22.dp, top = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun ToggleRow(
    title: String,
    note: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ItemRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = if (enabled) onChange else null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun IntervalRow(label: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onSelect() }
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = if (enabled) onSelect else null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
