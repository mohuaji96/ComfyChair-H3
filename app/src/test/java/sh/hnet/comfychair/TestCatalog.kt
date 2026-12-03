package sh.hnet.comfychair

import org.junit.Assume.assumeTrue
import sh.hnet.comfychair.model.TagLibrary
import sh.hnet.comfychair.model.TagLibraryJson
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Parsed catalogues, shared for the lifetime of the test JVM.
 *
 * Parsing `tag_catalog.json` is not free, and every test class used to redo it once per case — a
 * handful of them several times per case. The parsed result is immutable ([TagLibrary] is a data
 * class of `val`s) and the composer engines only keep their own draw state, so one copy can safely
 * serve every test. Engines are still built per test: those carry mutable draw state.
 */
object TestCatalog {

    private const val TAG = "src/main/assets/tag_catalog.json"

    private val tag = ConcurrentHashMap<String, TagLibrary>()

    /** The tag catalogue at [path], parsed once per JVM. */
    fun tag(path: String = TAG): TagLibrary {
        tag[path]?.let { return it }
        val file = File(path)
        // Tests that need the catalogue skip rather than fail when it is not checked out.
        assumeTrue("$path is missing", file.exists())
        return tag.computeIfAbsent(path) {
            TagLibraryJson.parse(file.readText(Charsets.UTF_8))
        }
    }
}
