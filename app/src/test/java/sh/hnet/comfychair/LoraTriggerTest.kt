package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.comfychair.model.LoraSelection
import sh.hnet.comfychair.model.LoraTrigger
import sh.hnet.comfychair.storage.LoraTriggerStore
import sh.hnet.comfychair.util.LoraTriggerAssembly

/**
 * Trigger words of a LoRA: what the file records, and how they land in a prompt at submission.
 */
class LoraTriggerTest {

    // ---- Reading a LoRA's metadata ----

    @Test
    fun theTriggerPhraseIsTaken() {
        val words = LoraTrigger.parseMetadata("""{"modelspec.trigger_phrase": "ohwx man"}""")
        assertEquals(listOf("ohwx man"), words)
    }

    @Test
    fun aDatasetFolderNameBecomesTheToken() {
        // Kohya writes `<repeats>_<dataset>`; the repeats count is not part of the token
        val words = LoraTrigger.parseMetadata(
            """{"ss_tag_frequency": "{\"10_ohwx\": {\"ohwx\": 120}}"}"""
        )
        assertEquals(listOf("ohwx"), words)
    }

    @Test
    fun aMultiWordDatasetKeepsItsWords() {
        val words = LoraTrigger.parseMetadata(
            """{"ss_tag_frequency": "{\"20_ohwx_man\": {\"ohwx\": 40, \"man\": 30}}"}"""
        )
        assertEquals(listOf("ohwx man"), words)
    }

    @Test
    fun theMostTrainedDatasetComesFirst() {
        val words = LoraTrigger.parseMetadata(
            """{"ss_tag_frequency": "{\"5_rare\": {\"rare\": 2}, \"1_common\": {\"common\": 900}}"}"""
        )
        assertEquals(listOf("common", "rare"), words)
    }

    @Test
    fun civitaiTrainedWordsAreTaken() {
        val words = LoraTrigger.parseMetadata(
            """{"civitai": "{\"trainedWords\": [\"semireal\", \"photo\"]}"}"""
        )
        assertEquals(listOf("semireal", "photo"), words)
    }

    @Test
    fun theThreeSourcesAreMergedWithoutRepeats() {
        val words = LoraTrigger.parseMetadata(
            """
            {
              "modelspec.trigger_phrase": "ohwx",
              "ss_tag_frequency": "{\"10_ohwx\": {\"ohwx\": 10}}",
              "civitai": "{\"trainedWords\": [\"OHWX\", \"studio\"]}"
            }
            """.trimIndent()
        )
        assertEquals(listOf("ohwx", "studio"), words)
    }

    @Test
    fun aFileWithNoTriggerWordsYieldsNothing() {
        assertTrue(LoraTrigger.parseMetadata("""{"ss_network_dim": "32"}""").isEmpty())
    }

    @Test(expected = org.json.JSONException::class)
    fun aBodyThatIsNotJsonThrows() {
        // Callers tell "nothing recorded" from "couldn't read" by this throw
        LoraTrigger.parseMetadata("<html>404</html>")
    }

    // ---- LoRA Manager's own answer ----

    @Test
    fun loraManagerWordsAreTaken() {
        val words = LoraTrigger.parseLoraManagerWords(
            """{"success": true, "trigger_words": ["monochrome ink wash style"]}"""
        )
        assertEquals(listOf("monochrome ink wash style"), words)
    }

    @Test
    fun aLoraManagerEntryWithSeveralWordsIsSplit() {
        val words = LoraTrigger.parseLoraManagerWords(
            """{"success": true, "trigger_words": ["ohwx, studio", "photo"]}"""
        )
        assertEquals(listOf("ohwx", "studio", "photo"), words)
    }

    @Test
    fun loraManagerRepeatsAreDropped() {
        val words = LoraTrigger.parseLoraManagerWords(
            """{"success": true, "trigger_words": ["semireal", "SemiReal", "photo"]}"""
        )
        assertEquals(listOf("semireal", "photo"), words)
    }

    @Test
    fun aLoraManagerAnswerWithoutWordsIsNotAFoundOne() {
        // The plugin is installed but this file has none: the caller should still read the file itself
        assertEquals(null, LoraTrigger.parseLoraManagerWords("""{"success": true, "trigger_words": []}"""))
        assertEquals(null, LoraTrigger.parseLoraManagerWords("""{"success": false, "error": "boom"}"""))
        assertEquals(null, LoraTrigger.parseLoraManagerWords("<html>404</html>"))
    }

    @Test
    fun aLoraManagerAnswerWithOneStringIsTaken() {
        // Older sidecars hold a single comma-separated string rather than an array
        val words = LoraTrigger.parseLoraManagerWords(
            """{"success": true, "trigger_words": "monochrome ink wash style"}"""
        )
        assertEquals(listOf("monochrome ink wash style"), words)
    }

    // ---- Adding them to a prompt ----

    @Test
    fun wordsArePrependedBeforeAComma() {
        val result = LoraTriggerAssembly.append("a quiet room", listOf("semireal"))
        assertEquals("semireal, a quiet room", result)
    }

    @Test
    fun anEmptyPromptBecomesJustTheWords() {
        assertEquals("semireal", LoraTriggerAssembly.append("", listOf("semireal")))
    }

    @Test
    fun aLeadingCommaIsCleanedUp() {
        assertEquals("semireal, a room", LoraTriggerAssembly.append(", a room", listOf("semireal")))
    }

    @Test
    fun aWordAlreadyInThePromptIsNotAdded() {
        val result = LoraTriggerAssembly.append("semireal portrait", listOf("semireal"))
        assertEquals("semireal portrait", result)
    }

    @Test
    fun aLongerWordDoesNotCountAsTheToken() {
        val result = LoraTriggerAssembly.append("ohwxyz portrait", listOf("ohwx"))
        assertEquals("ohwx, ohwxyz portrait", result)
    }

    @Test
    fun aSwitchedOffEntryContributesNothing() {
        val trigger = LoraTrigger(words = listOf("semireal"), enabled = false)
        assertTrue(LoraTriggerAssembly.wordsFor("a room", listOf(trigger)).isEmpty())
    }

    @Test
    fun aWordOnTwoChainsIsAddedOnce() {
        val triggers = listOf(
            LoraTrigger(words = listOf("semireal"), source = LoraTrigger.Source.FETCHED),
            LoraTrigger(words = listOf("semireal", "photo"), source = LoraTrigger.Source.FETCHED, selectedWords = setOf("semireal", "photo"))
        )
        assertEquals(listOf("semireal", "photo"), LoraTriggerAssembly.wordsFor("a room", listOf(triggers[0], triggers[1])))
    }

    @Test
    fun chainsKeepTheirOrder() {
        val main = LoraTrigger(words = listOf("first"))
        val highNoise = LoraTrigger(words = listOf("second"))
        val chains = listOf(
            listOf(LoraSelection("krea2/darkbrush.safetensors")),
            listOf(LoraSelection("krea2/slender.safetensors")),
            emptyList<LoraSelection>()
        )
        val byName = mapOf("krea2/darkbrush.safetensors" to main, "krea2/slender.safetensors" to highNoise)
        val triggers = LoraTriggerAssembly.triggersOf(chains) { byName.getValue(it) }
        assertEquals(listOf("first", "second"), LoraTriggerAssembly.wordsFor("", triggers))
    }

    // ---- Words typed in by hand ----

    @Test
    fun typedWordsAreSplitAndDeduped() {
        val cleaned = LoraTriggerStore.cleanUp(listOf("semireal, photo", "Semireal", "  ", "studio"))
        assertEquals(listOf("semireal", "photo", "studio"), cleaned)
    }

    // ---- Selection and manual toggling ----

    @Test
    fun defaultsToSelectingFirstWordOnly() {
        val trigger = LoraTrigger(words = listOf("word1", "word2", "word3"))
        assertEquals(setOf("word1"), trigger.effectiveSelectedWords)
        assertEquals(listOf("word1"), trigger.activeWords)
    }

    @Test
    fun togglingWordsUpdatesActiveSelection() {
        var trigger = LoraTrigger(words = listOf("word1", "word2", "word3"))
        // Add word2
        trigger = trigger.toggleWord("word2")
        assertEquals(setOf("word1", "word2"), trigger.effectiveSelectedWords)
        assertEquals(listOf("word1", "word2"), trigger.activeWords)

        // Remove word1
        trigger = trigger.toggleWord("word1")
        assertEquals(setOf("word2"), trigger.effectiveSelectedWords)
        assertEquals(listOf("word2"), trigger.activeWords)
    }

    @Test
    fun disabledTriggerContributesNoActiveWords() {
        val trigger = LoraTrigger(words = listOf("word1", "word2"), enabled = false)
        assertTrue(trigger.activeWords.isEmpty())
    }
}
