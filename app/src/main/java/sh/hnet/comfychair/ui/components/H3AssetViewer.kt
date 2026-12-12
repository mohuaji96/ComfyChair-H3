package sh.hnet.comfychair.ui.components

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.util.ServerInputs
import sh.hnet.comfychair.viewmodel.MediaViewerItem
import java.io.File
import java.util.UUID

/** 「长按能放大」这条提示只讲一次，主屏与连拍共用同一条记录。 */
private const val H3_UI_HINTS = "h3_ui_hints"
private const val KEY_VIEW_HINT_SEEN = "asset_view_hint_seen"

fun h3ViewHintSeen(context: Context): Boolean =
    context.getSharedPreferences(H3_UI_HINTS, Context.MODE_PRIVATE)
        .getBoolean(KEY_VIEW_HINT_SEEN, false)

fun h3MarkViewHintSeen(context: Context) {
    context.getSharedPreferences(H3_UI_HINTS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_VIEW_HINT_SEEN, true).apply()
}

/**
 * 素材图在本地的那份预览缓存。
 *
 * 上传或选取时写过一份，格子上的缩略图就是读它；大图查看也先吃这一份，服务器断了也能放大。
 */
fun h3PreviewCacheFile(context: Context, workflowId: String, filename: String): File =
    File(
        context.filesDir,
        "h3_previews/$workflowId/${UUID.nameUUIDFromBytes(filename.toByteArray())}.png"
    )

/**
 * 服务器 input 里的素材 → 查看器条目。
 *
 * 名字可能带子目录（`h3_refs/xxx.png`），拆成子目录与文件名两段，与选素材面板走同一套地址，
 * 于是缓存命中的也是同一格。
 */
fun h3ServerAssetItem(context: Context, workflowId: String, filename: String): MediaViewerItem {
    val normalized = filename.replace('\\', '/')
    val name = normalized.substringAfterLast('/')
    val folder = normalized.substringBeforeLast('/', "")
    val cached = h3PreviewCacheFile(context, workflowId, filename)
    return MediaViewerItem(
        promptId = "${ServerInputs.TYPE}:$folder",
        filename = name,
        subfolder = folder,
        type = ServerInputs.TYPE,
        isVideo = false,
        localPath = cached.takeIf { it.exists() && it.length() > 0L }?.absolutePath
    )
}

/** 连拍素材是手机上的一份文件：按文件打开，不碰服务器。 */
fun h3LocalAssetItem(path: String, fileName: String): MediaViewerItem =
    MediaViewerItem(
        promptId = "local",
        filename = fileName,
        subfolder = "",
        type = ServerInputs.TYPE,
        isVideo = false,
        localOnly = true,
        localPath = path.takeIf { it.isNotBlank() }
    )

/**
 * 「长按能放大」只讲一次。
 *
 * 行内一条，不弹窗、不挡操作：第一次真正看到素材图时才出现，点「知道了」之后不再来；主屏与
 * 连拍共用同一条记录，不会各弹一遍。
 */
@Composable
fun H3AssetViewHintRow(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.ZoomIn,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.h3_view_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.h3_view_hint_ok), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
