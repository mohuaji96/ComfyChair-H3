package sh.hnet.comfychair.util

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * 交给别的应用读的文件，只放这一个文件夹。
 *
 * FileProvider 声明的路径就是这里（`cache/share/`），外加缓存里的播放文件；内部存储整个
 * 目录都不再对外，分享某个视频时改成复制一份到这里，而不是把 `filesDir` 交出去。
 */
object ShareFiles {

    const val DIR_NAME = "share"

    /** 分享用的临时文件留一天；再读就是上一次分享的残留，留着只占空间。 */
    private const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    fun dir(context: Context): File =
        File(context.cacheDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    /** A file in the share folder, ready to write; older leftovers are cleared out first. */
    fun file(context: Context, name: String): File {
        val dir = dir(context)
        prune(dir)
        return File(dir, name)
    }

    /** The URI other apps get for [file]. Throws for a file outside the declared paths, as FileProvider does. */
    fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** 上一次分享留下的文件全部删掉，开机清缓存时用。 */
    fun clear(context: Context) {
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }

    private fun prune(dir: File) {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) file.delete()
            }
        }
    }
}
