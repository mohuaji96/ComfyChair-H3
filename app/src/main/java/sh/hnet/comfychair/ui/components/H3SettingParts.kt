package sh.hnet.comfychair.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.ui.components.shared.ChoiceMenu

/**
 * 卡内分组标题 + 一层浅底，与主屏「模型与 LoRA」「高级设置」里的分组同一套样式。
 *
 * 连拍工作区是独立的第三个模式，设置项要长成同一副样子，不能另造一套。
 */
@Composable
fun H3SettingGroup(
    title: String,
    hint: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            if (hint != null) Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            action?.invoke()
        }
        content()
    }
}

/**
 * 只读值 + 下拉菜单的字段，与主屏模型下拉同一副样子（42dp 高、圆角 10、描边一档）。
 *
 * 值显示只取文件名，路径藏在选项里，免得一行被长路径撑爆。名字再长也不截断：文案不折行、
 * 整句铺在框里，横向拖一下就能看全名，单击仍然打开菜单——截断加省略号是「知道有字看不见」，
 * 长文件名里差几个字符往往就是另一个文件。
 *
 * [notes] 是选项的辅助说明（键为选项值）：菜单里在主标题下面用一行小字解释它是什么，收起时不占地方。
 */
@Composable
fun H3ChoiceField(
    label: String,
    selectedValue: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 空值时显示的文案；不传就照旧显示字段名。 */
    placeholder: String? = null,
    notes: Map<String, String> = emptyMap()
) {
    var expanded by remember { mutableStateOf(false) }
    // 服务器把可选值当标识发下来（ULTRA、sla…）。收起时显示软件自己的说法，原值另行处理。
    val raw = selectedValue.substringAfterLast('\\').substringAfterLast('/')
    val headline = h3OptionName(raw) ?: raw
    // 菜单里中文在上、原值作灰色小字放下面：既看得懂是什么，也能对上工作流里的写法。
    // 调用方自己给了说明的那几项以调用方为准。
    val shownNotes = remember(notes, options) {
        options.filter { H3_OPTION_NAMES.containsKey(it) }.associateWith { it } + notes
    }
    val density = LocalDensity.current
    var rowWidth by remember { mutableStateOf<Dp?>(null) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "arrowRotation"
    )
    val scroll = rememberScrollState()

    Box(
        modifier = modifier.onSizeChanged { rowWidth = with(density) { it.width.toDp() } }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (headline.isNotBlank()) headline else (placeholder ?: label),
                style = MaterialTheme.typography.bodyMedium,
                color = if (headline.isNotBlank()) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scroll)
            )
            Icon(
                Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(arrowRotation)
            )
        }
        ChoiceMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            options = options,
            selectedValue = selectedValue,
            onSelect = {
                expanded = false
                onValueChange(it)
            },
            width = rowWidth,
            notes = shownNotes
        )
    }
}

/**
 * 单行数值/文本输入框，与下拉同一副骨架：42dp 高、圆角 10、浅底细描边。
 *
 * 之前这里用的是 Material 的 OutlinedTextField，最小高度 56dp，还带浮标标签，和下拉并排时
 * 矮一截、宽一截，看着就不像一套东西。主屏的高级设置早就是这一套，这里补齐。
 */
@Composable
fun H3TextBox(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String? = null
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty() && placeholder != null) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                inner()
            }
        },
        modifier = modifier
    )
}

/** 标签在上、控件在下的统一样式，与主屏高级设置逐字对齐。 */
@Composable
fun H3LabeledField(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        content()
    }
}

/** 带标签的下拉字段。 */
@Composable
fun H3LabeledChoice(
    label: String,
    selectedValue: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    notes: Map<String, String> = emptyMap()
) {
    H3LabeledField(label, modifier) {
        H3ChoiceField(
            label = label,
            selectedValue = selectedValue,
            options = options,
            onValueChange = onValueChange,
            enabled = enabled,
            notes = notes,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 布尔开关独占一整行的统一样式：标签占满整行、开关靠右，需要时下面跟一行小字说清关掉的代价。
 *
 * 开关塞进两列网格里时，长标签只能折两行再省略，右边的开关又贴着隔壁的下拉框，
 * 读起来像两块内容粘在一起。开关本来就要解释「关了会怎样」，给它整行才放得下这句话。
 */
@Composable
fun H3SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    enabled: Boolean = true
) {
    Column(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled
            )
        }
        if (!hint.isNullOrBlank()) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp, end = 4.dp)
            )
        }
    }
}

/** 带标签的输入字段。 */
@Composable
fun H3LabeledTextBox(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    H3LabeledField(label, modifier) {
        H3TextBox(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            keyboardType = keyboardType,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
