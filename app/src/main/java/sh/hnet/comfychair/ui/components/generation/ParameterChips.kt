package sh.hnet.comfychair.ui.components.generation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import sh.hnet.comfychair.R
import sh.hnet.comfychair.ui.components.config.CommonGenerationState
import sh.hnet.comfychair.ui.components.shared.ConstrainedNumberField
import sh.hnet.comfychair.ui.components.shared.NumberParameter
import sh.hnet.comfychair.ui.components.shared.TooltipIconButton
import sh.hnet.comfychair.viewmodel.base.BaseGenerationViewModel

private val PopupWidth = 280.dp

/** One of the shapes the size popup offers, as width : height. */
internal data class SizeRatio(val label: String, val width: Int, val height: Int)

/**
 * The shapes the popup offers, four to a row, from square outwards.
 *
 * 21:9 是最后一档：手机上看片用得上，挨着 16:9 排，往下试的时候是一路的。
 */
internal val SizeRatioRows = listOf(
    listOf(SizeRatio("1:1", 1, 1), SizeRatio("3:4", 3, 4), SizeRatio("4:3", 4, 3), SizeRatio("2:3", 2, 3)),
    listOf(SizeRatio("3:2", 3, 2), SizeRatio("9:16", 9, 16), SizeRatio("16:9", 16, 9), SizeRatio("21:9", 21, 9))
)

/** Flat view of the same shapes, for the popup's readout of which one the numbers already make. */
internal val SizeRatios: List<SizeRatio> = SizeRatioRows.flatten()

/** 常用尺寸：真正会点的六个，两行三个。 */
internal val CommonSizes: List<Pair<Int, Int>> = listOf(
    512 to 512, 768 to 1024, 1024 to 1024,
    1080 to 1920, 1920 to 1080, 2048 to 2048
)

// The width and height fields step by 8, so a computed side is snapped to that grid.
private const val SIZE_ALIGN = 8
private const val SIZE_MIN = 16
private const val SIZE_MAX = 16384
private const val SIZE_DEFAULT_SIDE = 1024

/** 这条边对齐到 8 的格子并夹进允许范围；算出来的边都要过这一道。 */
internal fun snapSide(value: Int): Int =
    ((value.toDouble() / SIZE_ALIGN).roundToInt() * SIZE_ALIGN).coerceIn(SIZE_MIN, SIZE_MAX)

/** 竖向、横向还是方形。有一边说不出来就返回 null，界面就不写方向。 */
internal enum class SizeOrientation { PORTRAIT, LANDSCAPE, SQUARE }

internal fun orientationOf(width: Int, height: Int): SizeOrientation? = when {
    width <= 0 || height <= 0 -> null
    width > height -> SizeOrientation.LANDSCAPE
    width < height -> SizeOrientation.PORTRAIT
    else -> SizeOrientation.SQUARE
}

/** 这组数字正好是哪一个比例；不在名单上（比如 1080×1921）就返回 null。 */
internal fun ratioOf(width: Int, height: Int): SizeRatio? =
    if (width <= 0 || height <= 0) null
    else SizeRatios.firstOrNull { it.width * height == it.height * width }

/**
 * 锁定宽高比例时，改了一边，另一边该是多少。
 *
 * [refWidth]/[refHeight] 是改之前那一对（选中的比例优先），算不出来就返回 null——宁可不动，
 * 也不要拿「上次碰巧配成对的一组数字」去猜一个更离谱的值。
 */
internal fun partnerSide(typed: Int, refWidth: Int, refHeight: Int, typedIsWidth: Boolean): Int? {
    if (typed <= 0 || refWidth <= 0 || refHeight <= 0) return null
    val factor = if (typedIsWidth) refHeight.toDouble() / refWidth else refWidth.toDouble() / refHeight
    return snapSide((typed * factor).roundToInt())
}

/**
 * The two sides for [ratio], keeping the side that was typed and filling the other in: with 1080
 * typed and 9:16 picked, this answers 1080×1920. The typed side is kept exactly as it stands, only
 * the side the app fills is aligned to the grid the fields step on.
 */
internal fun sizeFromAnchor(anchor: Int, ratio: SizeRatio, keepWidth: Boolean): Pair<Int, Int> {
    val base = if (anchor > 0) anchor else SIZE_DEFAULT_SIDE
    val factor = if (keepWidth) ratio.height.toDouble() / ratio.width else ratio.width.toDouble() / ratio.height
    val filled = ((base * factor / SIZE_ALIGN).roundToInt() * SIZE_ALIGN).coerceIn(SIZE_MIN, SIZE_MAX)
    return if (keepWidth) base to filled else filled to base
}

/**
 * The dock's parameter chips, after the workflow chip: one fixed set in a fixed order (size or megapixels,
 * steps, seed, length, scale), each only when the workflow has that field – the options sheet's quick fields. A chip shows the value; tapping it opens
 * a small popup above it with the same control as the options sheet. Values apply at once; tapping outside closes it.
 */
@Composable
fun ParameterChips(state: CommonGenerationState, viewModel: BaseGenerationViewModel<*>) {
    val caps = state.capabilities
    val workflowName = state.selectedWorkflow

    // Size leads the row: it is read at a glance far more often than the seed, and the row is cut off
    // on a narrow dock, so the two numbers people reach for should not be the ones pushed out.
    if (caps.hasWidth && caps.hasHeight) {
        ParameterChip(
            title = stringResource(R.string.label_size),
            label = "${state.width}×${state.height}",
            isError = state.widthError != null || state.heightError != null,
            onReset = {
                viewModel.onWidthChange(SIZE_DEFAULT_SIDE.toString())
                viewModel.onHeightChange(SIZE_DEFAULT_SIDE.toString())
            }
        ) {
            SizePanel(
                widthText = state.width,
                heightText = state.height,
                widthError = state.widthError,
                heightError = state.heightError,
                onWidth = viewModel::onWidthChange,
                onHeight = viewModel::onHeightChange
            )
        }
    } else if (caps.hasMegapixels) {
        ParameterChip(
            title = stringResource(R.string.label_megapixels),
            label = stringResource(R.string.label_megapixels_value, state.megapixels),
            isError = state.megapixelsError != null
        ) {
            ConstrainedNumberField(
                NumberParameter.MEGAPIXELS, workflowName, state.megapixels, viewModel::onMegapixelsChange, state.megapixelsError
            )
        }
    }
    if (caps.hasSteps) {
        val steps = state.steps.toIntOrNull()
        ParameterChip(
            title = stringResource(R.string.label_steps),
            label = steps?.let { pluralStringResource(R.plurals.label_steps_count, it, it) } ?: state.steps,
            isError = state.stepsError != null
        ) {
            ConstrainedNumberField(NumberParameter.STEPS, workflowName, state.steps, viewModel::onStepsChange, state.stepsError)
        }
    }
    if (caps.hasSeed) SeedChip(state, viewModel)
    if (caps.hasLength) {
        val length = state.length.toIntOrNull()
        ParameterChip(
            title = stringResource(R.string.label_length),
            label = length?.let { pluralStringResource(R.plurals.label_frames_count, it, it) } ?: state.length,
            isError = state.lengthError != null
        ) {
            ConstrainedNumberField(NumberParameter.LENGTH, workflowName, state.length, viewModel::onLengthChange, state.lengthError)
        }
    }
    if (caps.hasScaleBy) {
        ParameterChip(
            title = stringResource(R.string.label_scale_by),
            label = stringResource(R.string.label_scale_value, state.scaleBy),
            isError = state.scaleByError != null
        ) {
            ConstrainedNumberField(NumberParameter.SCALE_BY, workflowName, state.scaleBy, viewModel::onScaleByChange, state.scaleByError)
        }
    }
}

/** Seed: a die when random, a lock and the number when fixed; the popup switches between them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeedChip(state: CommonGenerationState, viewModel: BaseGenerationViewModel<*>) {
    val lastSeed by viewModel.lastSeed.collectAsState()
    ParameterChip(
        title = stringResource(R.string.label_seed),
        label = if (state.randomSeed) stringResource(R.string.option_seed_random) else state.seed,
        icon = if (state.randomSeed) Icons.Rounded.Casino else Icons.Rounded.Lock,
        isError = !state.randomSeed && state.seedError != null
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            ToggleButton(
                checked = state.randomSeed,
                onCheckedChange = { if (it && !state.randomSeed) viewModel.onRandomSeedToggle() },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.option_seed_random)) }
            ToggleButton(
                checked = !state.randomSeed,
                onCheckedChange = { if (it && state.randomSeed) viewModel.onRandomSeedToggle() },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.option_seed_fixed)) }
        }
        // A plain field across the popup: a seed has up to 19 digits, and stepping it by one means nothing
        OutlinedTextField(
            value = state.seed,
            onValueChange = viewModel::onSeedChange,
            label = { Text(stringResource(R.string.label_seed)) },
            enabled = !state.randomSeed,
            singleLine = true,
            isError = state.seedError != null,
            supportingText = state.seedError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            trailingIcon = {
                TooltipIconButton(
                    Icons.Rounded.Casino,
                    stringResource(R.string.label_randomize_seed),
                    viewModel::onRandomizeSeed,
                    enabled = !state.randomSeed
                )
            },
            modifier = Modifier.fillMaxWidth()
        )
        // The seed the last job of this screen actually got, also when it was random
        TextButton(onClick = viewModel::onReuseLastSeed, enabled = lastSeed != null) {
            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.button_reuse_last_seed),
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

/**
 * 尺寸弹窗：先给读数，再按比例点，最后填数字。
 *
 * 四块各答一个问题：
 * - 头上一行是读数：现在多大、什么形状，不用去数两个输入框；
 * - 画面比例是「换个形状」，点一下只改被填的那一边；
 * - 计算基准说清点比例时保住哪一边。以前这句是一行小字提示（「以宽度为准 · 点比例只改高度」），
 *   现在做成能点的开关：提示是读的，开关是用的；
 * - 锁定宽高比例管手输：勾上以后改一边，另一边跟着算。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SizePanel(
    widthText: String,
    heightText: String,
    widthError: String?,
    heightError: String?,
    onWidth: (String) -> Unit,
    onHeight: (String) -> Unit
) {
    val width = widthText.toIntOrNull() ?: 0
    val height = heightText.toIntOrNull() ?: 0
    val ratio = ratioOf(width, height)
    // 基准边：一开场跟着「上一次填的那一边」——只填了宽度就是宽度，只填了高度就是高度。
    var keepWidth by remember { mutableStateOf(!(height > 0 && width <= 0)) }
    var lockAspect by remember { mutableStateOf(false) }
    val lockLabel = stringResource(R.string.size_lock_aspect)

    // 锁比例时，改这一边，另一边跟着走。基准优先用选中的比例；这组数字不在名单上（1080×1921）
    // 就退回它自己的宽高比，仍然不猜。打字打到一半（"1"、"19"）不去动另一边：那不是尺寸，是过程。
    fun appliedWidth(text: String) {
        onWidth(text)
        if (!lockAspect) return
        val typed = text.toIntOrNull() ?: return
        if (typed < SIZE_MIN) return
        val refWidth = ratio?.width ?: width
        val refHeight = ratio?.height ?: height
        partnerSide(typed, refWidth, refHeight, typedIsWidth = true)?.let { onHeight(it.toString()) }
    }

    fun appliedHeight(text: String) {
        onHeight(text)
        if (!lockAspect) return
        val typed = text.toIntOrNull() ?: return
        if (typed < SIZE_MIN) return
        val refWidth = ratio?.width ?: width
        val refHeight = ratio?.height ?: height
        partnerSide(typed, refWidth, refHeight, typedIsWidth = false)?.let { onWidth(it.toString()) }
    }

    // 弹窗浮在生成栏上面，纵向每省一行都是给画面留的：基准并进「画面比例」那一行，段间距收到 8，
    // 格高收到 30 上下，一屏之内读数和常用尺寸能同时看见。
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SizeReadout(widthText, heightText, width, height, ratio)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.label_aspect_ratio), modifier = Modifier.weight(1f))
                // 这个开关只管点比例时保住哪一边，本来就不必单独占一行。
                SizeBaseToggle(keepWidth = keepWidth) { keepWidth = it }
            }
            // 两行四个，不滚动：七个以上的比例挤进一行，滑出去的那几个看着像按钮被切掉了。
            SizeRatioRows.forEach { ratios ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ratios.forEach { shape ->
                        SizeRatioChip(
                            ratio = shape,
                            selected = shape == ratio,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val anchor = if (keepWidth) width else height
                                val (nextWidth, nextHeight) = sizeFromAnchor(anchor, shape, keepWidth)
                                onWidth(nextWidth.toString())
                                onHeight(nextHeight.toString())
                            }
                        )
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SizeSideField(
                label = stringResource(R.string.label_width),
                value = widthText,
                error = widthError,
                onValueChange = ::appliedWidth,
                modifier = Modifier.weight(1f)
            )
            SizeSwapButton { onWidth(heightText); onHeight(widthText) }
            SizeSideField(
                label = stringResource(R.string.label_height),
                value = heightText,
                error = heightError,
                onValueChange = ::appliedHeight,
                modifier = Modifier.weight(1f)
            )
        }

        // 勾自己画：Material 的 Checkbox 自带 48dp 触摸目标，塞进这一行会把行高顶到 48。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { lockAspect = !lockAspect }
                .semantics { contentDescription = lockLabel }
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (lockAspect) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .border(
                        width = 1.dp,
                        color = if (lockAspect) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(4.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (lockAspect) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(lockLabel, style = MaterialTheme.typography.labelMedium)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.5.dp)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionLabel(stringResource(R.string.label_common_sizes))
            // 六个常见尺寸，两行三个。点它就是直接把两个数字写进去，和打字等价。
            CommonSizes.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { (presetWidth, presetHeight) ->
                        SizePresetChip(
                            label = "$presetWidth×$presetHeight",
                            selected = presetWidth == width && presetHeight == height,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onWidth(presetWidth.toString())
                                onHeight(presetHeight.toString())
                            }
                        )
                    }
                }
            }
        }
    }
}

/** 头上一行：一个画着形状的小方框，旁边是「600 × 1920」和「9:16 · 竖向」，一行说完。 */
@Composable
private fun SizeReadout(
    widthText: String,
    heightText: String,
    width: Int,
    height: Int,
    ratio: SizeRatio?
) {
    val orientationText = when (orientationOf(width, height)) {
        SizeOrientation.PORTRAIT -> stringResource(R.string.size_orientation_portrait)
        SizeOrientation.LANDSCAPE -> stringResource(R.string.size_orientation_landscape)
        SizeOrientation.SQUARE -> stringResource(R.string.size_orientation_square)
        null -> null
    }
    val subtitle = listOfNotNull(ratio?.label, orientationText).joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            // 对不上任何比例时，画它自己那组数字的形状。
            val shape = ratio ?: SizeRatio("", width.coerceAtLeast(1), height.coerceAtLeast(1))
            RatioGlyph(shape, MaterialTheme.colorScheme.primary, glyphSize = 16.dp)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "$widthText × $heightText",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/** 计算基准：点比例时保住哪一边。两个连着的开关，和种子那一格的写法一样，只是压到一行高。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SizeBaseToggle(keepWidth: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        ToggleButton(
            checked = keepWidth,
            onCheckedChange = { if (it) onChange(true) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text(
                stringResource(R.string.size_base_keep_width),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
        ToggleButton(
            checked = !keepWidth,
            onCheckedChange = { if (it) onChange(false) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text(
                stringResource(R.string.size_base_keep_height),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/** 一边的数字：标签在外面、数字居中。整格压到 38dp 高，两条并排也占不到原来一格的地方。 */
@Composable
private fun SizeSideField(
    label: String,
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                textAlign = TextAlign.Center,
                fontFeatureSettings = "tnum",
                color = MaterialTheme.colorScheme.onSurface
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp)
        )
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 横竖对调：把两个数字换过来，基准边不动——换的是这张图，不是「哪一边是准的」。 */
@Composable
private fun SizeSwapButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(bottom = 1.dp)
            .size(32.dp)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Rounded.SwapHoriz,
            contentDescription = stringResource(R.string.size_cd_swap),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * 一个比例：一个按比例画的方框加它的数字。宽度靠外层的 weight 平分，四列对齐。
 */
@Composable
private fun SizeRatioChip(
    ratio: SizeRatio,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = ratio.label },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RatioGlyph(ratio, content, glyphSize = 12.dp)
        Spacer(Modifier.width(4.dp))
        Text(ratio.label, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

/** 一个常用尺寸：只有数字，选中的描边高亮。 */
@Composable
private fun SizePresetChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

/** The rectangle itself, longest side fixed so the shapes stay comparable at a glance. */
@Composable
private fun RatioGlyph(ratio: SizeRatio, color: Color, glyphSize: Dp = 14.dp) {
    Canvas(Modifier.size(glyphSize)) {
        val long = size.minDimension
        val wide = ratio.width >= ratio.height
        val width = if (wide) long else long * ratio.width / ratio.height
        val height = if (wide) long * ratio.height / ratio.width else long
        drawRoundRect(
            color = color,
            topLeft = Offset((size.width - width) / 2f, (size.height - height) / 2f),
            size = Size(width, height),
            cornerRadius = CornerRadius(2.dp.toPx()),
            style = Stroke(width = 1.2.dp.toPx())
        )
    }
}

/**
 * A chip with a value that opens a small popup above it; the chip looks selected while the popup is open.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ParameterChip(
    title: String,
    label: String,
    isError: Boolean = false,
    icon: ImageVector? = null,
    /** 右上角的「重置」：只在有默认值可回的格子上给（尺寸有，种子没有）。 */
    onReset: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = open,
            onClick = { open = true },
            label = {
                Text(
                    label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            leadingIcon = icon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) } },
            modifier = Modifier.semantics { contentDescription = "$title, $label" }
        )
        DropdownMenuPopup(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                Column(
                    modifier = Modifier
                        .width(PopupWidth)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (onReset != null) {
                            TextButton(
                                onClick = onReset,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.button_reset),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                            }
                        }
                    }
                    content()
                }
            }
        }
    }
}
