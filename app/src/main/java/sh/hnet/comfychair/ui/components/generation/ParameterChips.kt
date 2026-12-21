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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import sh.hnet.comfychair.viewmodel.base.changeStep
import sh.hnet.comfychair.viewmodel.base.toggleSizeLock
import sh.hnet.comfychair.viewmodel.base.dimensionSteps
import sh.hnet.comfychair.viewmodel.base.finishSize
import sh.hnet.comfychair.viewmodel.base.typeSide
import sh.hnet.comfychair.viewmodel.base.validSize
import sh.hnet.comfychair.viewmodel.base.withPreset
import sh.hnet.comfychair.viewmodel.base.withRatio
import sh.hnet.comfychair.viewmodel.base.swapSize
import sh.hnet.comfychair.viewmodel.base.alignedSide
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
import androidx.compose.ui.focus.onFocusChanged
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
 * Keep the original positions when appending portrait/landscape pairs.
 */
internal val SizeRatioRows = listOf(
    listOf(SizeRatio("1:1", 1, 1), SizeRatio("3:4", 3, 4), SizeRatio("4:3", 4, 3), SizeRatio("2:3", 2, 3)),
    listOf(SizeRatio("3:2", 3, 2), SizeRatio("9:16", 9, 16), SizeRatio("16:9", 16, 9), SizeRatio("21:9", 21, 9)),
    listOf(SizeRatio("4:5", 4, 5), SizeRatio("5:4", 5, 4), SizeRatio("1:2", 1, 2), SizeRatio("2:1", 2, 1))
)

/** Flat view of the same shapes, for the popup's readout of which one the numbers already make. */
internal val SizeRatios: List<SizeRatio> = SizeRatioRows.flatten()

/** 常用尺寸：真正会点的六个，两行三个。 */
internal val CommonSizes: List<Pair<Int, Int>> = listOf(
    512 to 512, 768 to 1024, 1024 to 1024,
    1080 to 1920, 1920 to 1080, 2048 to 2048
)

// The width and height fields step by 8 unless the user picks a wider multiple.
private const val SIZE_ALIGN = 8

/**
 * 倍数档位。对齐要求是模型的属性，不是全局偏好：经典图模型按 8 排，新的图模型多为 16，
 * 视频与放大常按 32，拼接翻倍按 64。
 */
internal val SizeSteps = listOf(8, 16, 32, 64)

/** 默认档就是原来写死的那个 8：不选就等于现状。 */
internal const val SIZE_STEP_DEFAULT = SIZE_ALIGN

private const val SIZE_MIN = 16

/**
 * 上限跟输入框的校验口径对齐（那个是 1..4096）。
 *
 * 软件算出来的边必须是能填回输入框的数，否则「宽 4096 点 9:16」会当场在高度上报超出范围，
 * 等于自己算一个自己不肯收的值。
 */
private const val SIZE_MAX = 4096
private const val SIZE_DEFAULT_SIDE = 1024

/** 这条边对齐到 [step] 的格子并夹进允许范围；算出来的边都要过这一道。 */
internal fun snapSide(value: Int, step: Int = SIZE_ALIGN): Int {
    val unit = if (step >= 1) step else SIZE_ALIGN
    return ((value.coerceIn(1, SIZE_MAX).toDouble() / unit).roundToInt() * unit)
        .coerceIn(maxOf(SIZE_MIN, unit), SIZE_MAX)
}

/** 竖向、横向还是方形。有一边说不出来就返回 null，界面就不写方向。 */
internal enum class SizeOrientation { PORTRAIT, LANDSCAPE, SQUARE }

internal fun orientationOf(width: Int, height: Int): SizeOrientation? = when {
    width <= 0 || height <= 0 -> null
    width > height -> SizeOrientation.LANDSCAPE
    width < height -> SizeOrientation.PORTRAIT
    else -> SizeOrientation.SQUARE
}

/**
 * 这组数字正好是哪一个比例；认不出来就返回 null。
 *
 * 先按严格相等认。认不到再反算一次：对齐到格子以后，比例算出来的那一对数字本来就不会再
 * 严格等于比例——16:9 拿 1024 的当高，应该是 1820.4，被挪到 1824，于是 1824×1024 谁也认不出，
 * 八个比例一个都不亮、读数里也只剩「横向」。
 *
 * 反算只从踩在格子上的那一边出发。手输的 1080×1921 差一个像素，宽在格子上、高不在，用宽反算
 * 出来是 1920，对不上，仍旧当没选中，不替玩家认领一个他没点的比例。
 *
 * 只从格上的边出发还有一层用处：换到更大的倍数以后，保住的那一边可能整条腿悬在格子外面
 * （1080 不是 16 的整数倍）。这时另一边仍然在格子上，反算出来的宽 1088 对不上 1080，
 * 于是这一组不亮——它本来就该被拉进格子里，见 [pulledToStep]。
 */
internal fun ratioOf(width: Int, height: Int, step: Int = SIZE_ALIGN): SizeRatio? {
    if (width !in 1..SIZE_MAX || height !in 1..SIZE_MAX || step <= 0) return null
    SizeRatios.firstOrNull { it.width * height == it.height * width }?.let { return it }
    if (width % step != 0 || height % step != 0) return null
    return SizeRatios.filter { candidate ->
        val h = width.toDouble() * candidate.height / candidate.width
        val w = height.toDouble() * candidate.width / candidate.height
        (h <= SIZE_MAX && (h / step).roundToInt() * step == height) ||
            (w <= SIZE_MAX && (w / step).roundToInt() * step == width)
    }.minByOrNull { kotlin.math.abs(width.toDouble() / height - it.width.toDouble() / it.height) }
}

/**
 * 换倍数档时把两个数字一起拉进新格子；本来就齐就返回 null，一个数字都不动。
 *
 * 只落格保住的那一边是不够的：倍数从 8 拨到 16，1080 不是 16 的整数倍，它悬在两个格子中间，
 * 无论另一边怎么算这一组都读不出比例。所以保住的那一边也得先落格，另一边再按原来的宽高比重算。
 */
internal fun pulledToStep(
    width: Int,
    height: Int,
    step: Int,
    keepWidth: Boolean = true
): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val unit = if (step >= 1) step else SIZE_ALIGN
    if (width % unit == 0 && height % unit == 0) return null
    return if (keepWidth) {
        val pulledWidth = snapSide(width, unit)
        pulledWidth to snapSide((pulledWidth.toDouble() * height / width).roundToInt(), unit)
    } else {
        val pulledHeight = snapSide(height, unit)
        snapSide((pulledHeight.toDouble() * width / height).roundToInt(), unit) to pulledHeight
    }
}

/**
 * 锁定宽高比例时，改了一边，另一边该是多少。
 *
 * [refWidth]/[refHeight] 是改之前那一对（选中的比例优先），算不出来就返回 null——宁可不动，
 * 也不要拿「上次碰巧配成对的一组数字」去猜一个更离谱的值。
 */
internal fun partnerSide(
    typed: Int,
    refWidth: Int,
    refHeight: Int,
    typedIsWidth: Boolean,
    step: Int = SIZE_ALIGN
): Int? {
    if (typed <= 0 || refWidth <= 0 || refHeight <= 0) return null
    val factor = if (typedIsWidth) refHeight.toDouble() / refWidth else refWidth.toDouble() / refHeight
    return snapSide((typed * factor).roundToInt(), step)
}

/**
 * The two sides for [ratio], keeping the side that was typed and filling the other in: with 1080
 * typed and 9:16 picked, this answers 1080×1920. The typed side is kept exactly as it stands, only
 * the side the app fills is aligned to the grid the fields step on.
 */
internal fun sizeFromAnchor(
    anchor: Int,
    ratio: SizeRatio,
    keepWidth: Boolean,
    step: Int = SIZE_ALIGN
): Pair<Int, Int> {
    val base = if (anchor > 0) anchor else SIZE_DEFAULT_SIDE
    val factor = if (keepWidth) ratio.height.toDouble() / ratio.width else ratio.width.toDouble() / ratio.height
    val filled = snapSide((base * factor).roundToInt(), step)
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
        SizeControl(state, viewModel)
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
 * 五块各答一个问题：
 * - 头上一行是读数：现在多大、什么形状，不用去数两个输入框；
 * - 画面比例是「换个形状」，点一下只改被填的那一边；
 * - 计算基准说清点比例时保住哪一边。以前这句是一行小字提示（「以宽度为准 · 点比例只改高度」），
 *   现在做成能点的开关：提示是读的，开关是用的；
 * - 锁定宽高比例管手输：勾上以后改一边，另一边跟着算；
 * - 倍数管「对齐到几」：算出来的边按它落格，手输的数字打完才对齐（不边打边改）。
 */
@Composable
internal fun SizeControl(state: CommonGenerationState, viewModel: BaseGenerationViewModel<*>) {
    val id = state.selectedWorkflowId
    val invalid = state.widthError != null || state.heightError != null
    ParameterChip(
        title = stringResource(R.string.label_size),
        label = if (invalid) stringResource(R.string.label_size) else "${state.width}×${state.height}",
        isError = invalid,
        onReset = viewModel::resetSize
    ) {
        DisposableEffect(viewModel, id) { onDispose { viewModel.commitSize(id) } }
        SizePanel(state, viewModel)
    }
}

@Composable
private fun SizePanel(state: CommonGenerationState, viewModel: BaseGenerationViewModel<*>) {
    val id = state.selectedWorkflowId
    val widthText = state.width
    val heightText = state.height
    val width = widthText.toIntOrNull() ?: 0
    val height = heightText.toIntOrNull() ?: 0
    val step = state.sizeStep
    val keepWidth = state.sizeKeepWidth
    val lockAspect = state.sizeLocked
    val ref = state.sizeReference
    val ratio = when {
        state.sizeClipped || width !in 1..SIZE_MAX || height !in 1..SIZE_MAX -> null
        ref != null -> SizeRatios.firstOrNull { it.width * ref.second == it.height * ref.first }
        else -> ratioOf(width, height, step)
    }
    var alignedNote by remember(id, step) { mutableStateOf<String?>(null) }
    val alignedText = stringResource(R.string.size_step_aligned, step)
    val lockLabel = stringResource(R.string.size_lock_aspect)
    fun type(text: String, isWidth: Boolean) {
        alignedNote = null
        viewModel.editSize(id, save = false) { it.typeSide(text, isWidth) }
    }
    fun commit(text: String, isWidth: Boolean) {
        val value = text.toIntOrNull()
        if (value != null && value in 1..SIZE_MAX && snapSide(value, step) != value) alignedNote = alignedText
        viewModel.commitSize(id, isWidth)
    }

    // 弹窗浮在生成栏上面，纵向每省一行都是给画面留的：基准并进「画面比例」那一行，段间距收到 8，
    // 格高收到 30 上下，一屏之内读数和常用尺寸能同时看见。
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SizeReadout(widthText, heightText, width, height, ratio)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.label_aspect_ratio), modifier = Modifier.weight(1f))
                SizeBaseToggle(keepWidth) { selected ->
                    viewModel.editSize(id) { params ->
                        val next = params.finishSize().copy(sizeKeepWidth = selected)
                        if (next.sizeLocked && next.validSize() == null) next.copy(editingWidth = null) else next
                    }
                }
            }
            SizeRatioRows.forEach { ratios ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ratios.forEach { shape ->
                        SizeRatioChip(
                            ratio = shape,
                            selected = shape == ratio,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                viewModel.editSize(id) { it.withRatio(shape.width to shape.height) }
                                alignedNote = null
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
                error = state.widthError,
                readOnly = lockAspect && !keepWidth,
                onValueChange = { type(it, true) },
                onCommit = { commit(it, true) },
                modifier = Modifier.weight(1f)
            )
            SizeSwapButton {
                viewModel.editSize(id) { it.swapSize() }
                alignedNote = null
            }
            SizeSideField(
                label = stringResource(R.string.label_height),
                value = heightText,
                error = state.heightError,
                readOnly = lockAspect && keepWidth,
                onValueChange = { type(it, false) },
                onCommit = { commit(it, false) },
                modifier = Modifier.weight(1f)
            )
        }
        if (state.sizeClipped) {
            Text(stringResource(R.string.size_clipped), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error)
        } else alignedNote?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 倍数和锁定是同一类事（都在管数字怎么来），挤一行，不再多占一段。
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(26.dp)) {
            // 勾自己画：Material 的 Checkbox 自带 48dp 触摸目标，塞进这一行会把行高顶到 48。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        viewModel.editSize(id) { it.toggleSizeLock() }
                    }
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
                Text(lockLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            Text(
                text = stringResource(R.string.size_step_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.width(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                SizeSteps.forEach { candidate ->
                    SizeStepChip(
                        step = candidate,
                        selected = candidate == step,
                        onClick = {
                            viewModel.editSize(id) { it.changeStep(candidate) }
                            alignedNote = null
                        }
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.5.dp)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionLabel(stringResource(R.string.label_common_sizes))
            // 六个常见尺寸，两行三个。点它就是直接把两个数字写进去，和打字等价。
            CommonSizes.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { (w, h) ->
                        val presetWidth = snapSide(w, step)
                        val presetHeight = snapSide(h, step)
                        SizePresetChip(
                            label = "$presetWidth×$presetHeight",
                            selected = presetWidth == width && presetHeight == height,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                viewModel.editSize(id) { it.withPreset(w, h) }
                                alignedNote = null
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
    readOnly: Boolean,
    onValueChange: (String) -> Unit,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
    // 只有这一次真的改过才在离开时对齐：只是点进来看一眼就走，别把预设的数字也改了。
    var edited by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        BasicTextField(
            value = value,
            onValueChange = {
                edited = true
                onValueChange(it)
            },
            singleLine = true,
            readOnly = readOnly,
            enabled = !readOnly,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                textAlign = TextAlign.Center,
                fontFeatureSettings = "tnum",
                color = if (readOnly) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.padding(horizontal = if (readOnly) 13.dp else 0.dp)) { inner() }
                    if (readOnly) Icon(Icons.Rounded.Lock, null, Modifier.align(Alignment.CenterEnd).size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(if (readOnly) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(10.dp))
                .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp)
                .onFocusChanged { state ->
                    if (!state.isFocused && edited) {
                        edited = false
                        onCommit(value)
                    }
                }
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

/** 一档倍数：22dp 高的小格，四档并排在锁定开关右边。 */
@Composable
private fun SizeStepChip(step: Int, selected: Boolean, onClick: () -> Unit) {
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val hint = stringResource(R.string.size_step_cd)
    Box(
        modifier = Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = "$hint $step" }
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("$step", style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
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
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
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
