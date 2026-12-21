package com.cloud123.app.data

import com.cloud123.app.core.AiSubtitleConfig
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PlayerLanguage
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class AiSubtitleTest {
    @Test fun stripsSdhAndFillersIndependentlyAndPreservesRealWords() {
        val raw = ">> JOHN: Uh, [MUSIC PLAYING] well, I um think we should leave.\n(sighs) ♪ Singing ♪"

        // 同时去除语气词和听障词
        assertEquals(
            "I think we should leave.",
            SubtitleCleaner.cleanSubtitleText(raw, removeFillers = true, removeSdh = true),
        )
        // 只去听障词，保留语气词
        assertEquals(
            "Uh, well, I um think we should leave.",
            SubtitleCleaner.cleanSubtitleText(raw, removeFillers = false, removeSdh = true),
        )
        // 只去语气词，保留听障词与说话人标签
        assertEquals(
            ">> JOHN: [MUSIC PLAYING] I think we should leave.\n(sighs) ♪ Singing ♪",
            SubtitleCleaner.cleanSubtitleText(raw, removeFillers = true, removeSdh = false),
        )
        // 两者都不去除，仅移除格式标签
        val assRaw = "{\\an8}<i>Uh, [door slams]</i> hello\\Nworld"
        assertEquals(
            "Uh, [door slams] hello\nworld",
            SubtitleCleaner.cleanSubtitleText(assRaw, removeFillers = false, removeSdh = false),
        )
    }

    @Test fun cleansChineseFillersAndSdhWithoutBreakingNormalWords() {
        assertEquals(
            "我们去哈尔滨吧，干嘛呢？",
            SubtitleCleaner.cleanSubtitleText("旁白：（笑声）呃，我们去哈尔滨吧，干嘛呢？嗯…", removeFillers = true, removeSdh = true),
        )
        assertEquals(
            "",
            SubtitleCleaner.cleanSubtitleText("[背景音乐] （掌声）", removeFillers = true, removeSdh = true),
        )
        assertEquals(
            "",
            SubtitleCleaner.cleanSubtitleText("呃，嗯…", removeFillers = true, removeSdh = true),
        )
    }

    @Test fun parsesSrtAndAssSubtitleFilesAndFindsActiveCues() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,000
            <i>[music]</i> Hello world!

            2
            00:00:05,000 --> 00:00:08,250
            Second line
        """.trimIndent()
        val srtCues = SubtitleCleaner.parseSubtitleFile(srt, "movie.srt")
        assertEquals(2, srtCues.size)
        assertEquals(1500L, srtCues[0].startMs)
        assertEquals(4000L, srtCues[0].endMs)
        assertEquals(listOf("<i>[music]</i> Hello world!"), SubtitleCleaner.findActiveCues(srtCues, 2000L).map { it.text })
        assertTrue(SubtitleCleaner.findActiveCues(srtCues, 4500L).isEmpty())

        val ass = """
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:01:02.50,0:01:05.80,Default,,0,0,0,,{\pos(100,200)}First\NLine
        """.trimIndent()
        val assCues = SubtitleCleaner.parseSubtitleFile(ass, "ep01.ass")
        assertEquals(1, assCues.size)
        assertEquals(62_500L, assCues[0].startMs)
        assertEquals(65_800L, assCues[0].endMs)
        assertEquals("First\nLine", assCues[0].text)
    }

    @Test fun normalizesOpenAiCompatibleUrlsAndLocalEndpointConfig() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiSubtitleTranslator.normalizeChatCompletionsUrl("https://api.deepseek.com"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiSubtitleTranslator.normalizeChatCompletionsUrl("https://api.deepseek.com/v1/"),
        )
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            AiSubtitleTranslator.normalizeChatCompletionsUrl("https://open.bigmodel.cn/api/paas/v4"),
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            AiSubtitleTranslator.normalizeChatCompletionsUrl("http://127.0.0.1:11434/v1/chat/completions"),
        )

        assertTrue(AiSubtitleConfig("http://127.0.0.1:11434/v1", "", "qwen2.5:7b").isConfigured)
        assertTrue(AiSubtitleConfig("http://[::1]:11434/v1", "", "qwen2.5:7b").isConfigured)
        assertTrue(AiSubtitleConfig("http://192.168.31.10:8000/v1", "", "qwen2.5:7b").isConfigured)
        assertTrue(AiSubtitleConfig("http://172.20.0.5:8000/v1", "", "qwen2.5:7b").isConfigured)
        assertFalse(AiSubtitleConfig("https://api.openai.com/v1", "", "gpt-4o-mini").isConfigured)
        assertFalse(AiSubtitleConfig("https://api.evil.com/v1?ref=localhost", "", "demo").isConfigured)
        assertFalse(AiSubtitleConfig("https://127.0.0.1.evil.com/v1", "", "demo").isConfigured)
        assertFalse(AiSubtitleConfig("https://evil.com/192.168.1.1/v1", "", "demo").isConfigured)
        assertTrue(AiSubtitleConfig("https://api.openai.com/v1", "sk-test", "gpt-4o-mini").isConfigured)
    }

    @Test fun promptReflectsFillerAndSdhTogglesAndParserHandlesFences() {
        val strictPrompt = AiSubtitleTranslator.buildSystemPrompt(
            AiTranslationOptions(PlayerLanguage.ZH, removeFillers = true, removeSdh = true),
        )
        assertTrue("去除无实义的语气词" in strictPrompt)
        assertTrue("去除所有听障辅助描述" in strictPrompt)

        val keepPrompt = AiSubtitleTranslator.buildSystemPrompt(
            AiTranslationOptions(PlayerLanguage.ZH, removeFillers = false, removeSdh = false),
        )
        assertTrue("保留说话人的语气词" in keepPrompt)
        assertTrue("保留听障辅助描述" in keepPrompt)

        val fenced = "```json\n{\"items\":[\"你好\",\"再见\"]}\n```"
        assertEquals(listOf("你好", "再见"), AiSubtitleTranslator.parseTranslationResponse(fenced, 2))
        assertEquals(listOf("Hi"), AiSubtitleTranslator.parseTranslationResponse("[\"Hi\"]", 1))
    }

    @Test fun translateBatchSkipsPureSdhAndAppliesPostCleanSafetyNet() = runBlocking {
        var capturedBody = ""
        var capturedAuth = ""
        var callCount = 0
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                callCount += 1
                val req = chain.request()
                capturedAuth = req.header("Authorization").orEmpty()
                val buffer = Buffer()
                req.body?.writeTo(buffer)
                capturedBody = buffer.readUtf8()
                val reply = """
                    {"choices":[{"message":{"content":"{\"items\":[\"呃，（笑声）你好，世界！\"]}"}}]}
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(reply.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val result = AiSubtitleTranslator.translateBatch(
            config = AiSubtitleConfig("https://api.example.com/v1", "sk-demo", "demo-model"),
            rawTexts = listOf("[MUSIC PLAYING]", "Uh, [sighs] hello world!"),
            options = AiTranslationOptions(PlayerLanguage.ZH, removeFillers = true, removeSdh = true),
            client = client,
        )
        assertEquals(1, callCount)
        assertEquals("Bearer sk-demo", capturedAuth)
        assertFalse("MUSIC PLAYING" in capturedBody)
        assertEquals(listOf("", "你好，世界！"), result)
    }

    @Test(expected = ApiException::class)
    fun translateBatchSurfacesUnauthorizedErrorsClearly() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body("""{"error":{"message":"invalid api key"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        AiSubtitleTranslator.translateBatch(
            config = AiSubtitleConfig("https://api.example.com/v1", "bad-key", "demo"),
            rawTexts = listOf("Hello"),
            options = AiTranslationOptions(),
            client = client,
        )
        Unit
    }

    @Test fun cacheDecoderHandlesUtf8Utf16BomAndGb18030Fallback() {
        val sample = "你好，字幕测试！"
        assertEquals(sample, AiSubtitleCache.decodeTextWithFallback(sample.toByteArray(Charsets.UTF_8)))
        assertEquals(sample, AiSubtitleCache.decodeTextWithFallback(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)))
        assertEquals(sample, AiSubtitleCache.decodeTextWithFallback(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)))
        assertEquals(sample, AiSubtitleCache.decodeTextWithFallback(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)))
        assertEquals(sample, AiSubtitleCache.decodeTextWithFallback(sample.toByteArray(Charset.forName("GB18030"))))
    }
}
