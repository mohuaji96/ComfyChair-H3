package sh.hnet.comfychair.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 存储口径：默认「仅内存」模式下原图（图片/视频字节）不落盘，但图库记录清单在任何模式下都保留。
 */
class MediaStoragePolicyTest {

    @Test
    fun `memory-only never writes originals to disk`() {
        assertFalse(MediaStoragePolicy.writesOriginalsToDisk(MediaStorageMode.MEMORY_ONLY))
    }

    @Test
    fun `other modes keep writing their originals to disk`() {
        assertTrue(MediaStoragePolicy.writesOriginalsToDisk(MediaStorageMode.MEMORY_PERSISTED))
        assertTrue(MediaStoragePolicy.writesOriginalsToDisk(MediaStorageMode.DEVICE))
    }

    @Test
    fun `gallery record list stays in every storage mode`() {
        MediaStorageMode.entries.forEach { mode ->
            assertTrue(MediaStoragePolicy.keepsGalleryRecordList(mode))
        }
    }

    @Test
    fun `only memory-only clears leftover image cache at startup`() {
        assertTrue(MediaStoragePolicy.clearsResidualImageCache(MediaStorageMode.MEMORY_ONLY))
        assertFalse(MediaStoragePolicy.clearsResidualImageCache(MediaStorageMode.MEMORY_PERSISTED))
        assertFalse(MediaStoragePolicy.clearsResidualImageCache(MediaStorageMode.DEVICE))
    }

    @Test
    fun `memory-only default resolves to the strictest policy`() {
        val mode = MediaStorageMode.fromKey("memory_only")
        assertTrue(mode == MediaStorageMode.MEMORY_ONLY)
        assertFalse(MediaStoragePolicy.writesOriginalsToDisk(mode!!))
        assertTrue(MediaStoragePolicy.keepsGalleryRecordList(mode))
    }
}
