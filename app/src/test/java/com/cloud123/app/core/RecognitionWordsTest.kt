package com.cloud123.app.core

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class RecognitionWordsTest {
    private fun apply(value: String, vararg rules: String) = RecognitionWords.apply(value, rules.toList(), RecognitionWords.HARMONY)
    private fun reject(action: () -> Unit) { try { action(); fail("must reject") } catch (_: IllegalArgumentException) { } }
    @Test fun regexAnchorCaseAndCapturesMatchHarmonyRatherThanLiteral() {
        assertEquals("Film.QHStudio", apply("Film.DDHDTV", "DDHDTV$ => QHStudio"))
        assertEquals("Film.DDHDTV.more", apply("Film.DDHDTV.more", "DDHDTV$ => QHStudio"))
        assertEquals("Film.ddhdtv", apply("Film.ddhdtv", "DDHDTV$ => QHStudio"))
        assertEquals("S01E02", apply("1x2", "(1)x(2) => S0\\1E0$2"))
        assertEquals("abc\$abc", apply("abc", "(abc) => $1$$$&"))
        assertEquals("Show", apply("TagShow", "^Tag"))
    }
    @Test fun oldAndroidModeRemainsLiteralAndCaseInsensitive() {
        assertEquals("Film.DDHDTV", RecognitionWords.apply("Film.DDHDTV", listOf("DDHDTV$ => X")))
        assertEquals("Film.X", RecognitionWords.apply("Film.ddhdtv", listOf("DDHDTV => X")))
    }
    @Test fun offsetChangesOnlyBetweenMarkersAndPreservesPadding() {
        assertEquals("Show.S01E004.2025", apply("Show.S01E001.2025", "E <> \\. >> EP+3"))
        assertEquals("Show.S01E008", apply("Show.S01E003", "E <> $ >> EP*2+2"))
        assertEquals("第13集", apply("第十二集", "第 <> 集 >> EP+1"))
        assertEquals("S01E02", apply("S01E01", "(E) <> $ >> EP+1"))
    }
    @Test fun combinedOffsetRequiresSuccessfulReplacement() {
        val rule = "Old => New && E <> $ >> EP+2"
        assertEquals("New.S01E03", apply("Old.S01E01", rule))
        assertEquals("Other.S01E01", apply("Other.S01E01", rule))
    }
    @Test fun expressionAndChineseNumbersAreBoundedAndDoNotExecuteCode() {
        assertEquals(5, RecognitionWords.evaluate("(EP*2+1)/3",7))
        assertEquals(23, RecognitionWords.chineseNumber("廿三"))
        assertEquals(10021, RecognitionWords.chineseNumber("一万零二十一"))
        reject { RecognitionWords.chineseNumber("99999999999999999999") }
        reject { RecognitionWords.chineseNumber("") }
        reject { RecognitionWords.evaluate("EP/0",1) }
        reject { RecognitionWords.evaluate("EP+alert(1)",1) }
        reject { RecognitionWords.evaluate("(".repeat(40)+"1"+")".repeat(40),1) }
        reject { RecognitionWords.validate(listOf("(?<=E)01 => 2"),RecognitionWords.HARMONY) }
        reject { RecognitionWords.validate(listOf("E <> $ >> EP/0"),RecognitionWords.HARMONY) }
        reject { RecognitionWords.apply("a".repeat(4096),listOf("a => bb"),RecognitionWords.HARMONY) }
    }
    @Test fun checksCancellationBeforeEachRule() {
        try {
            RecognitionWords.apply("file", listOf("a => b"), RecognitionWords.HARMONY) { throw CancellationException("stop") }
            fail("must cancel")
        } catch (_: CancellationException) { }
    }
}
