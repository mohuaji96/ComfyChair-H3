package sh.hnet.comfychair

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 分享路径的收窄不能靠人记：provider 声明里一旦又出现整个缓存目录或整个内部存储，别的应用
 * 能拿到的就不只是这次分享的那一个文件。
 */
class SharePathsTest {

    private fun pathsXml(): String? {
        val file = File("src/main/res/xml/file_paths.xml")
        assumeTrue(file.isFile)
        return file.readText()
    }

    @Test
    fun providerExposesOnlyTheShareAndPlaybackFolders() {
        val xml = pathsXml()!!
        val declared = Regex("""<(\w+-path)\s+name="([^"]+)"\s+path="([^"]+)"""")
            .findAll(xml)
            .map { it.groupValues[1] to it.groupValues[3] }
            .toSet()

        assertEquals(
            setOf("cache-path" to "share/", "cache-path" to "gallery_cache/"),
            declared
        )
    }

    @Test
    fun noDeclaredPathCoversItsWholeDirectory() {
        val xml = pathsXml()!!
        val whole = Regex("""<\w+-path\s+name="[^"]+"\s+path="(\.|/+|)"""")
            .findAll(xml)
            .map { it.value }
            .toList()
        assertTrue("a share path covers its whole directory: $whole", whole.isEmpty())
    }

    @Test
    fun nothingDeclaresTheInternalStorageFolder() {
        val xml = pathsXml()!!
        assertTrue("files-path is still exposed", !xml.contains("files-path"))
    }
}
