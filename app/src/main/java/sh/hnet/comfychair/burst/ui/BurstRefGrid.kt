package sh.hnet.comfychair.burst.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R

/**
 * 只解码缩略图需要的大小：先读文件头拿尺寸（inJustDecodeBounds），再按目标边长算
 * inSampleSize 降采样解码。直接 decodeFile 会把整张原图的像素全铺进内存，几张手机原图
 * 就能把列表页顶到 OOM。
 */
internal fun decodeBurstThumbnail(path: String, targetPx: Int = 256): android.graphics.Bitmap? =
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx ||
            bounds.outHeight / (sample * 2) >= targetPx
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, options)
    }.getOrNull()

/**
 * 一格参考位：要么是一张图，要么是尾帧占位，要么是空着的「选择」格。
 *
 * [locked] 表示这一格来自公共素材，本段不能单独改；要改就先断开引用。
 */
data class BurstRefCell(
    val assetId: String? = null,
    val number: Int,
    val fileName: String = "",
    val localPath: String = "",
    val isTail: Boolean = false,
    val locked: Boolean = false,
    val disabled: Boolean = false
)

/**
 * 参考图网格：与主屏「参考素材」同一副样子，三列、方形、左上角编号。
 *
 * 连拍里它同时服务「公共素材」和「每段参考素材」两块，尺寸与操作条都不另造。
 */
@Composable
fun BurstRefGrid(
    cells: List<BurstRefCell>,
    selectedIndex: Int,
    canAdd: Boolean,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    /** 有图的那几格能放大看：长按整格或点右上角放大镜，回的是格子下标。 */
    onView: ((Int) -> Unit)? = null
) {
    val columns = 3
    val total = cells.size + if (canAdd) 1 else 0
    val rows = (total + columns - 1) / columns
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0 until rows.coerceAtLeast(1)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (column in 0 until columns) {
                    val index = row * columns + column
                    Box(Modifier.weight(1f)) {
                        when {
                            index < cells.size -> {
                                val cell = cells[index]
                                BurstRefTile(
                                    cell = cell,
                                    selected = index == selectedIndex,
                                    onClick = { onSelect(index) },
                                    // 尾帧占位、读不出文件的格子没有可放大的东西，就不挂入口。
                                    onView = onView?.let { view ->
                                        if (cell.localPath.isNotBlank() && !cell.isTail) {
                                            { view(index) }
                                        } else null
                                    }
                                )
                            }
                            index == cells.size && canAdd -> AddTile(onClick = onAdd)
                            else -> Spacer(Modifier)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BurstRefTile(
    cell: BurstRefCell,
    selected: Boolean,
    onClick: () -> Unit,
    /** 放大看：长按整格或点右上角的放大镜，两个入口都走同一个查看器。 */
    onView: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(12.dp)
    val haptics = LocalHapticFeedback.current
    val border = when {
        selected -> MaterialTheme.colorScheme.primary
        cell.disabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .border(if (selected) 2.dp else 1.dp, border, shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onView?.let { view ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        view()
                    }
                }
            )
    ) {
        when {
            cell.isTail -> Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Outlined.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.h3_burst_tail_cell),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                )
            }
            cell.localPath.isNotBlank() -> {
                val bitmap = remember(cell.localPath) {
                    decodeBurstThumbnail(cell.localPath, 256)?.asImageBitmap()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = cell.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        cell.fileName,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(6.dp)
                    )
                }
            }
            else -> Text(
                cell.fileName,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(6.dp)
            )
        }
        // 编号徽标：与主屏的 P1/P2 一致，位置就是提交顺序。
        Surface(
            color = if (cell.locked) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(topStart = 12.dp, bottomEnd = 8.dp),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            Text(
                text = "P${cell.number}",
                color = if (cell.locked) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        // 尾帧格子的编号照旧按顺序挂在左上角，另外在右下角标一个「尾」：编号连成 P1..PN，
        // 一眼就知道提示词里的 <Picture N> 指的是那张；「尾」是它的身份，不该顶掉编号。
        if (cell.isTail) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(topStart = 8.dp, bottomEnd = 12.dp),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Text(
                    text = stringResource(R.string.h3_burst_tail_badge),
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        // 右上角空着（左上 P 编号、右下尾帧徽标），放大镜落这一角。
        // 视觉 15dp、触摸区 40dp：三列并排的格子小，点空就落到选中，看着像「按了没反应」。
        if (onView != null && cell.localPath.isNotBlank() && !cell.isTail) {
            // 圆圈贴触摸区上边，与左上角 P 编号徽标同一条水平线；居中会低一截。
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 2.dp)
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onView),
                contentAlignment = Alignment.TopEnd
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = if (selected) 0.72f else 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.ZoomIn,
                        contentDescription = stringResource(R.string.h3_view_asset),
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Outlined.AddPhotoAlternate,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.h3_burst_choose),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 选中一格后出现的操作条：与主屏那一条同宽同字。 */
@Composable
fun BurstRefActionRow(
    actions: List<Pair<String, (() -> Unit)?>>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 与主屏那一条同一套排法：几个按钮平分一行，两字标签才不至于被切掉。
            actions.forEach { (label, action) ->
                Text(
                    text = label,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    color = if (action != null) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = action != null) { action?.invoke() }
                        .padding(horizontal = 2.dp, vertical = 8.dp)
                )
            }
        }
    }
}
