package sh.hnet.comfychair.burst.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.hnet.comfychair.R
import java.io.File

/**
 * 格式化连拍总时长：
 * 小于 60 秒显示为 `${s}s`；
 * 超过或等于 60 秒换算为 `${m}分${s}秒`（若整分且秒数为0，显示 `${m}分`）。
 * 英文环境下对应为 `${s}s` 与 `${m}m ${s}s`。
 */
fun formatBurstDuration(totalSeconds: Int, isZh: Boolean = true): String {
    if (totalSeconds <= 0) return if (isZh) "0s" else "0s"
    if (totalSeconds < 60) return "${totalSeconds}s"
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return if (isZh) {
        if (s == 0) "${m}分" else "${m}分${s}秒"
    } else {
        if (s == 0) "${m}m" else "${m}m ${s}s"
    }
}

/**
 * 任务状态在界面上的名字。
 *
 * 连拍任务页的徽章与队列抽屉的那一行共用这一处：两边原来各写一遍 `when`，队列那边最后一支
 * 直接把状态代号原样吐出来，于是「发送中」在队列里显示成 `submitting`。代号只在这里翻一次，
 * 将来加状态也只改这里。
 */
@Composable
fun burstStatusText(status: String): String = when (status) {
    "queued" -> stringResource(R.string.h3_burst_status_queued)
    "running" -> stringResource(R.string.h3_burst_status_running)
    "paused" -> stringResource(R.string.h3_burst_status_paused)
    "completed", "done" -> stringResource(R.string.h3_burst_status_completed)
    "failed" -> stringResource(R.string.h3_burst_status_failed)
    "stopped" -> stringResource(R.string.h3_burst_status_stopped)
    // 这两档以前根本没有记录，现在有：提交中断的、以及服务器上找不到也说不清结果的。
    // 它们必须能重新提交，否则只能在列表里删掉，把「到底交没交上去」一起删掉。
    "submitting" -> stringResource(R.string.h3_burst_status_submitting)
    "unknown" -> stringResource(R.string.h3_burst_status_unknown)
    // 按了停止/暂停到服务器认账之间那几秒：服务器还在报 running，但按钮点过了。
    "stopping" -> stringResource(R.string.h3_burst_status_stopping)
    "pausing" -> stringResource(R.string.h3_burst_status_pausing)
    else -> status
}

/**
 * 「12 分钟前」的三档说法。
 *
 * 一分钟后一律按分钟报，过了两小时没人再读得懂「137 分钟」；而毫秒数一旦是 0（从来没有读到过
 * 服务器），任何除法都只会得到一个天文数字，所以 0 交给调用方另行处理，不在这里变成「57 年前」。
 */
@Composable
fun burstAgoLabel(elapsedMs: Long): String {
    val minutes = elapsedMs / 60_000L
    return when {
        minutes < 1L -> stringResource(R.string.h3_burst_ago_now)
        minutes < 60L -> stringResource(R.string.h3_burst_ago_min, minutes)
        minutes < 1440L -> stringResource(R.string.h3_burst_ago_hour, minutes / 60L)
        else -> stringResource(R.string.h3_burst_ago_day, minutes / 1440L)
    }
}

/**
 * 连拍工作区通用 UI 组件
 */

@Composable
fun BurstAssetThumbnail(
    path: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(path) {
        if (path.isNullOrBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                if (file.exists() && file.length() > 0) {
                    val options = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    BitmapFactory.decodeFile(file.absolutePath, options)
                    val maxDim = maxOf(options.outWidth, options.outHeight)
                    var sample = 1
                    while (maxDim / (sample * 2) >= 200) {
                        sample *= 2
                    }
                    val decodeOptions = BitmapFactory.Options().apply {
                        inSampleSize = sample
                    }
                    BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
                } else null
            }.onSuccess {
                bitmap = it
            }.onFailure {
                bitmap = null
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Image,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
fun BurstStatusBadge(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun BurstConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    /** 正文下面再多一块，用来放「连视频一起删」这类勾选。 */
    extra: (@Composable () -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(message, fontSize = 14.sp, lineHeight = 20.sp)
                extra?.let {
                    Spacer(Modifier.height(10.dp))
                    it()
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (danger) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.h3_cancel))
            }
        }
    )
}

@Composable
fun BurstInputDialog(
    title: String,
    initialValue: String,
    label: String,
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.h3_cancel))
            }
        }
    )
}
