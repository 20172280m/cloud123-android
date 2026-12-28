package com.cloud123.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtTitleTranslatorTest {
    @Test
    fun `needsTranslation detects japanese korean english and ignores codes or chinese`() {
        assertTrue(ExtTitleTranslator.needsTranslation("ONEX-081 思い出のアイドルと午後の記録", "ONEX-081"))
        assertTrue(ExtTitleTranslator.needsTranslation("DEMO-100 한국어 제목 테스트", "DEMO-100"))
        assertTrue(ExtTitleTranslator.needsTranslation("DEMO-200 Amazing Documentary Journey", "DEMO-200"))
        assertFalse(ExtTitleTranslator.needsTranslation("ONEX-081 示例作品一：中文字幕收藏版 1080p HD", "ONEX-081"))
        assertFalse(ExtTitleTranslator.needsTranslation("DEMO-700 4K WEB-DL H265", "DEMO-700"))
        assertFalse(ExtTitleTranslator.needsTranslation("   ", ""))
    }

    @Test
    fun `splitCodePrefix preserves leading movie code`() {
        assertEquals(
            "ONEX-081 " to "思い出のアイドル",
            ExtTitleTranslator.splitCodePrefix("ONEX-081 思い出のアイドル", "ONEX-081"),
        )
        assertEquals(
            "" to "纯标题没有番号",
            ExtTitleTranslator.splitCodePrefix("纯标题没有番号", "ONEX-081"),
        )
        assertEquals(
            "" to "ONEX-081",
            ExtTitleTranslator.splitCodePrefix("ONEX-081", "ONEX-081"),
        )
    }

    @Test
    fun `detectSourceLang identifies kana hangul and fallback english`() {
        assertEquals("ja", ExtTitleTranslator.detectSourceLang("星奈あい 午後の記録"))
        assertEquals("ko", ExtTitleTranslator.detectSourceLang("오후의 기록"))
        assertEquals("en", ExtTitleTranslator.detectSourceLang("Afternoon Memories"))
    }

    @Test
    fun `parseGoogleGtxResponse concatenates multi-segment translations`() {
        val raw = """[[["回忆中的偶像","思い出のアイドル",null,null,1],["与午后记录","と午後の記録",null,null,1]],null,"ja"]"""
        assertEquals("回忆中的偶像与午后记录", ExtTitleTranslator.parseGoogleGtxResponse(raw))
        assertEquals("", ExtTitleTranslator.parseGoogleGtxResponse("not json"))
    }

    @Test
    fun `parseMyMemoryResponse validates status and rejects quota warnings`() {
        val ok = """{"responseStatus":200,"responseData":{"translatedText":"午后的记忆"}}"""
        assertEquals("午后的记忆", ExtTitleTranslator.parseMyMemoryResponse(ok))
        val warn = """{"responseStatus":200,"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS"}}"""
        assertEquals("", ExtTitleTranslator.parseMyMemoryResponse(warn))
        val err = """{"responseStatus":403,"responseData":{"translatedText":"Error"}}"""
        assertEquals("", ExtTitleTranslator.parseMyMemoryResponse(err))
    }

    @Test
    fun `buildAiTitleRequestPayload serializes model and items JSON`() {
        val payload = ExtTitleTranslator.buildAiTitleRequestPayload("deepseek-chat", listOf("タイトルA", "タイトルB"))
        val obj = JSONObject(payload)
        assertEquals("deepseek-chat", obj.getString("model"))
        val messages = obj.getJSONArray("messages")
        assertEquals(2, messages.length())
        val userItems = JSONObject(messages.getJSONObject(1).getString("content")).getJSONArray("items")
        assertEquals(2, userItems.length())
        assertEquals("タイトルA", userItems.getString(0))
        assertEquals("タイトルB", userItems.getString(1))
    }
}
