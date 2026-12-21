package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Test
import sh.hnet.comfychair.ui.components.countPromptWords

class PromptCountTest {
    @Test fun mixed() {
        assertEquals(6, countPromptWords("雨后，soft light 1234。风"))
        assertEquals(4, countPromptWords("photo-realistic don't film_grain 16"))
        assertEquals(3, countPromptWords("123你好"))
        assertEquals(3, countPromptWords("cafe\u0301，光\uD840\uDC00"))
        assertEquals(3, countPromptWords("1.5 0.8 v2.0"))
        assertEquals(2, countPromptWords("1.5. 2."))
    }

    @Test fun blankAndSymbols() {
        assertEquals(0, countPromptWords(""))
        assertEquals(0, countPromptWords(" \n\t，!。\uD83D\uDE00 1\uFE0F\u20E3"))
        assertEquals(2, countPromptWords("one\ntwo"))
    }

    @Test fun longPasteAndClear() {
        val text = "雨夜 soft light 2026\n".repeat(5000)
        assertEquals(listOf(25000, 0, 25000), listOf(text, "", text).map(::countPromptWords))
    }
}
