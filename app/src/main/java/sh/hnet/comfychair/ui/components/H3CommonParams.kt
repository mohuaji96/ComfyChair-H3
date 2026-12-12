package sh.hnet.comfychair.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.workflow.H3Resolution

/**
 * 四个常用参数是主屏和连拍工作区共用的一套控件。
 *
 * 两边读的是不同的数据（主屏的草稿 / 项目里的默认参数），但长相、点击位置、抽屉里
 * 每格的预设都必须一致 —— 同一类字段两套样式，是最容易让人点错的地方。所以这里只认
 * 四个字符串值，不认任何一边的数据结构。
 */
enum class H3CommonParam { SECONDS, MEGAPIXELS, STEPS }

/**
 * 四宫格：时长｜比例，像素量｜步数。只读，点任意一格开参数面板。
 */
@Composable
fun H3CommonParamsGrid(
    seconds: String,
    ratioLabel: String,
    megapixels: String,
    steps: String,
    modifier: Modifier = Modifier,
    onOpenPanel: () -> Unit
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            H3PanelTile(
                label = stringResource(R.string.h3_panel_duration),
                value = stringResource(R.string.h3_seconds_value, seconds.ifBlank { "—" }),
                icon = "◷",
                modifier = Modifier.weight(1f),
                onClick = onOpenPanel
            )
            H3PanelTile(
                label = stringResource(R.string.h3_aspect_ratio),
                value = ratioLabel,
                icon = "▣",
                modifier = Modifier.weight(1f),
                onClick = onOpenPanel
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            H3PanelTile(
                label = stringResource(R.string.h3_megapixels),
                value = "$megapixels MP",
                icon = "▧",
                modifier = Modifier.weight(1f),
                onClick = onOpenPanel
            )
            H3PanelTile(
                label = stringResource(R.string.h3_sampling_steps),
                value = stringResource(R.string.h3_steps_value, steps.ifBlank { "—" }),
                icon = "◉",
                modifier = Modifier.weight(1f),
                onClick = onOpenPanel
            )
        }
    }
}

/**
 * 参数面板：四项基础参数收进底部弹层，每一项的预设仍是一格点到位。
 *
 * [footer] 给主屏塞随机种子那一格用；连拍工作区没有种子，不传即可。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun H3CommonParamsSheet(
    seconds: String,
    ratio: String,
    megapixels: String,
    steps: String,
    ratioPairs: List<Pair<String, Pair<Int, Int>>>,
    extraRatioPairs: List<Pair<String, Pair<Int, Int>>>,
    ratioEnabled: Boolean,
    busy: Boolean,
    onSeconds: (String) -> Unit,
    onRatio: (String) -> Unit,
    onMegapixels: (String) -> Unit,
    onSteps: (String) -> Unit,
    onCustom: (H3CommonParam, String) -> Unit,
    onDismiss: () -> Unit,
    /** 连拍项目的时长按段算，面板里就不该再出现一份整链时长。 */
    showSeconds: Boolean = true,
    footer: (@Composable ColumnScope.() -> Unit)? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isPicked = { value: String -> ratio == value }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.h3_panel_sheet_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.content_description_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showSeconds) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.h3_panel_duration),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                H3PanelChips(
                    presets = listOf("6", "10", "15"),
                    value = seconds,
                    enabled = !busy,
                    onPreset = onSeconds,
                    onCustom = { onCustom(H3CommonParam.SECONDS, seconds) }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.h3_aspect_ratio),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (ratioPairs.isEmpty()) {
                    Text(
                        stringResource(R.string.h3_no_ratio_editor),
                        style = MaterialTheme.typography.labelSmall
                    )
                } else {
                    H3ChipGrid(
                        items = ratioPairs.map { H3Resolution.label(context, it.first) to it.first },
                        selected = isPicked,
                        enabled = ratioEnabled
                    ) { onRatio(it) }
                    if (extraRatioPairs.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        H3ChipGrid(
                            items = extraRatioPairs.map { H3Resolution.label(context, it.first) to it.first },
                            selected = isPicked,
                            enabled = ratioEnabled
                        ) { onRatio(it) }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.h3_megapixels),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                H3PanelChips(
                    presets = H3Resolution.megapixelPresets.map { it.toString() },
                    value = megapixels,
                    enabled = ratioEnabled,
                    onPreset = onMegapixels,
                    onCustom = { onCustom(H3CommonParam.MEGAPIXELS, megapixels) }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.h3_sampling_steps),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                H3PanelChips(
                    presets = listOf("4", "8", "20"),
                    value = steps,
                    enabled = !busy,
                    onPreset = onSteps,
                    onCustom = { onCustom(H3CommonParam.STEPS, steps) }
                )
            }

            footer?.invoke(this)
        }
    }
}

/** 四宫格里的一格：标签在上、当前值在下，只读，点开进面板。 */
@Composable
fun H3PanelTile(
    label: String,
    value: String,
    icon: String = "",
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(12.dp)
            )
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon.isNotBlank()) {
                Text(
                    icon,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
                Spacer(Modifier.width(3.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(3.dp))
        // 关键参数值按 20sp 拉一级：四宫格里最先被看的就是这四个数。
        Text(
            value,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 若干预设 + 一格自定义。
 *
 * 自定义那一格分到比预设多一半的宽度：「自定义」三个字比「0.5」这类预设长得多，五格等宽
 * 时它正好被切掉最后一笔，露出半个字边。预设本身有富余，把富余挪过去即可，字号与格数都不动。
 */
@Composable
fun H3PanelChips(
    presets: List<String>,
    value: String,
    enabled: Boolean,
    onPreset: (String) -> Unit,
    onCustom: () -> Unit
) {
    val customActive = value.isNotBlank() && value !in presets
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        presets.forEach { preset ->
            H3ParamChip(preset, preset == value, enabled, Modifier.weight(1f)) { onPreset(preset) }
        }
        H3ParamChip(
            if (customActive) value else stringResource(R.string.h3_custom),
            customActive, enabled, Modifier.weight(1.5f), onCustom
        )
    }
}

/**
 * 参数小标题，末尾可挂一个问号。
 *
 * 问号只挂在「看名字不知道是什么」的那一项上：不是硬件告警，只是把功能本身讲一遍，所以
 * 图标比标题小一号，跟着标题同一行，不占正文位置。
 */
@Composable
fun H3ChipLabel(text: String, modifier: Modifier = Modifier, onHelp: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (onHelp != null) {
            // 图标 14、触摸区 28：比标题小一号，又不至于点不准。
            IconButton(onClick = onHelp, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = stringResource(R.string.h3_param_help),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/** 参数说明弹窗：一句一段，最后一行自己带「需…」这类前提。 */
@Composable
fun H3ParamHelpDialog(title: String, lines: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.h3_view_hint_ok)) }
        }
    )
}

/**
 * One dialog for all three numbers. 确定 is the only write, so 取消 is a true discard rather than
 * a reverse patch. The unit rides inside the field so the number itself stays centred.
 */
@Composable
fun H3NumberDialog(
    title: String,
    unit: String,
    hint: String,
    value: String,
    valid: Boolean,
    wholeNumbers: Boolean = false,
    onChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { raw ->
                        onChange(raw.filter { c -> c.isDigit() || (!wholeNumbers && c == '.') })
                    },
                    singleLine = true,
                    isError = !valid,
                    trailingIcon = { Text(unit, style = MaterialTheme.typography.bodyMedium) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (valid) hint else stringResource(R.string.h3_out_of_range),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = onConfirm) { Text(stringResource(R.string.h3_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.h3_cancel)) } }
    )
}

@Composable
fun H3ParamChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        label = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(text, maxLines = 1, softWrap = false)
            }
        }
    )
}

/**
 * 等宽芯片网格。一行挤六个比例时每格只剩约 49dp，「21:9」会被折成两行；
 * 每行三个才能让每个标签留在同一行。
 */
@Composable
fun H3ChipGrid(
    items: List<Pair<String, String>>,
    selected: (String) -> Boolean,
    enabled: Boolean,
    columns: Int = 3,
    onClick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, value) ->
                    FilterChip(
                        selected = selected(value),
                        onClick = { onClick(value) },
                        label = {
                            Text(
                                label,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        enabled = enabled,
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
