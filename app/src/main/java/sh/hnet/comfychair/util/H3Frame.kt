package sh.hnet.comfychair.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Last-frame capture for chained generation.
 *
 * A clip's final keyframe is often not its final image, so we step back a little and skip frames
 * that decode to black (fade-outs and the padding some encoders leave at the tail).
 */
object H3Frame {
    private val backOffMs = longArrayOf(100L, 250L, 450L, 700L)
    private const val MAX_EDGE = 1280

    /**
     * 片尾的一张图，编成 PNG。
     *
     * 全部候选帧都是黑的就返回 null：一张全黑的图当下一段的开头，出来的片子会从黑场淡起，
     * 用户只会看到「第二段莫名黑了一下」，说不清是哪一步坏的。宁可不给这个尾帧，
     * 让调用方明确报「提不出尾帧」。
     */
    fun lastFramePng(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            for (back in backOffMs) {
                val us = (duration - back).coerceAtLeast(0L) * 1000L
                val frame = runCatching {
                    retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                }.getOrNull() ?: continue
                if (isBlack(frame)) {
                    // 黑帧直接放掉：一次提取要探四帧，1080p 下一张就是几兆。
                    frame.recycle()
                    continue
                }
                return encode(frame)
            }
            return null
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun isBlack(bitmap: Bitmap): Boolean {
        val small = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        var sum = 0L
        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val c = small.getPixel(x, y)
                sum += ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)) / 3
            }
        }
        val avg = sum.toDouble() / (small.width * small.height)
        if (small !== bitmap) small.recycle()
        return avg < 12.0
    }

    /**
     * 编成 PNG，并把中间那张缩放图还掉。
     *
     * 缩放图是新建的一张位图，原来编码完就丢在一边等回收，一张 1280 的图几兆，
     * 连着提几次就把内存挤满了；压缩失败也要给出 null，不能拿半截字节去当尾帧。
     */
    private fun encode(bitmap: Bitmap): ByteArray? {
        val longest = max(bitmap.width, bitmap.height)
        val scaled = if (longest > MAX_EDGE) {
            val factor = MAX_EDGE.toFloat() / longest
            Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * factor).toInt().coerceAtLeast(1),
                (bitmap.height * factor).toInt().coerceAtLeast(1), true
            )
        } else bitmap
        return try {
            ByteArrayOutputStream().use { out ->
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) null
                else out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } finally {
            // 源帧是 retriever 交出来的，缩放图才是这一层新建的，只还后者。
            if (scaled !== bitmap) scaled.recycle()
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}
