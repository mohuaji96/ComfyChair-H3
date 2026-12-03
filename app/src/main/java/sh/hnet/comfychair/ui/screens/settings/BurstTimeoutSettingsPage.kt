package sh.hnet.comfychair.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.ui.components.settings.SettingsPage

/**
 * 连拍的两个时间上限。
 *
 * 它们是两件事：排队兜底管的是「轮到之前能等多久」，单段最长等待管的是「上卡之后能跑多久」。
 * 以前只有一个总时长、从提交那刻开始算，于是排在别人后面等了一小时的段，刚上卡三分钟就被
 * 当成超时撤掉了。插件 1.3.8 起两个口径分开，这里也是分开的两组。
 */
@Composable
fun BurstTimeoutSettingsPage(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    var queueTimeout by remember { mutableStateOf(AppSettings.getBurstQueueTimeoutSeconds(context)) }
    var segmentTimeout by remember { mutableStateOf(AppSettings.getBurstSegmentTimeoutSeconds(context)) }

    val queueOptions = listOf(
        2 * 3600,
        6 * 3600,
        12 * 3600,
        24 * 3600,
        AppSettings.BURST_QUEUE_TIMEOUT_UNLIMITED
    )
    val segmentOptions = listOf(30 * 60, 3600, 2 * 3600, 6 * 3600, 24 * 3600)

    SettingsPage(stringResource(R.string.title_settings_burst_timeouts), onNavigateBack) {
        Text(
            text = stringResource(R.string.desc_settings_burst_timeouts),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        Spacer(Modifier.height(6.dp))

        Text(
            text = stringResource(R.string.settings_burst_timeout_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, top = 4.dp)
        )
        Text(
            text = stringResource(R.string.settings_burst_timeout_sub),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 6.dp)
        )
        GroupCard {
            segmentOptions.forEach { seconds ->
                OptionRow(
                    label = if (seconds < 3600) {
                        stringResource(R.string.settings_burst_timeout_value_minutes, seconds / 60)
                    } else {
                        stringResource(R.string.settings_burst_timeout_value_hours, seconds / 3600)
                    },
                    selected = segmentTimeout == seconds
                ) {
                    segmentTimeout = seconds
                    AppSettings.setBurstSegmentTimeoutSeconds(context, seconds)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.burst_queue_timeout_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, top = 4.dp)
        )
        Text(
            text = stringResource(R.string.burst_queue_timeout_sub),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 6.dp)
        )
        GroupCard {
            queueOptions.forEach { seconds ->
                val unlimited = seconds == AppSettings.BURST_QUEUE_TIMEOUT_UNLIMITED
                OptionRow(
                    label = if (unlimited) {
                        stringResource(R.string.burst_queue_timeout_unlimited)
                    } else {
                        stringResource(R.string.settings_burst_timeout_value_hours, seconds / 3600)
                    },
                    selected = queueTimeout == seconds
                ) {
                    queueTimeout = seconds
                    AppSettings.setBurstQueueTimeoutSeconds(context, seconds)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.burst_timeout_note),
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
private fun OptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
