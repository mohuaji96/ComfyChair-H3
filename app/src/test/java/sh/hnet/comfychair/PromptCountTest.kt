package sh.hnet.comfychair

import org.junit.Assert.assertEquals
import org.junit.Test
import sh.hnet.comfychair.ui.components.countPromptChars

class PromptCountTest {
    @Test fun onePerCharacterTyped() {
        // 汉字 3 + 字母 9 + 数字 4, 标点与空格不算
        assertEquals(16, countPromptChars("雨后，soft light 1234。风"))
        // photo-realistic 14 + don't 4 + film_grain 9 + 16 2
        assertEquals(29, countPromptChars("photo-realistic don't film_grain 16"))
        // 数字 3 + 汉字 2
        assertEquals(5, countPromptChars("123你好"))
        // cafe 4 + 光 1 + 扩展汉字 𠀀 1，组合重音符号不算
        assertEquals(6, countPromptChars("cafe\u0301，光\uD840\uDC00"))
        // 1 5 0 8 v 2 0
        assertEquals(7, countPromptChars("1.5 0.8 v2.0"))
        assertEquals(3, countPromptChars("1.5. 2."))
    }

    @Test fun blankAndSymbols() {
        assertEquals(0, countPromptChars(""))
        assertEquals(0, countPromptChars("   \n\t"))
        assertEquals(0, countPromptChars(" \n\t，!。\uD83D\uDE00 1\uFE0F\u20E3"))
        assertEquals(0, countPromptChars("—…·「」《》【】"))
    }

    @Test fun newlinesAndFullWidthDigits() {
        assertEquals(6, countPromptChars("one\ntwo"))
        assertEquals(3, countPromptChars("１２３"))
    }

    @Test fun longPrompt() {
        val text = "中文"
        val hundred = text.repeat(12500)
        assertEquals(listOf(25000, 0, 25000), listOf(hundred, "", hundred).map(::countPromptChars))
    }
}
