package com.cloud123.app

import com.cloud123.app.data.parseSharedLink
import com.cloud123.app.data.isDefinitiveShareLinkFailure
import com.cloud123.app.core.ApiException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedLinkParseTest {
    @Test
    fun parsesKeyAndPwd() {
        val ref = parseSharedLink("https://www.123pan.com/s/oec7Vv-CIYWh?pwd=abcd")
        assertEquals("oec7Vv-CIYWh", ref?.shareKey)
        assertEquals("abcd", ref?.sharePwd)
    }

    @Test
    fun parsesMshare123panPathAndPwd() {
        val ref = parseSharedLink(
            "https://1849243207.mshare.123pan.cn/123pan/Ir4Evd-akyQA?notoken=1&pwd=I7fI",
        )
        assertEquals("Ir4Evd-akyQA", ref?.shareKey)
        assertEquals("I7fI", ref?.sharePwd)
    }

    @Test
    fun parsesAlternateAndPercentEncodedPasswordParameters() {
        for (parameter in listOf("p", "password", "passcode", "code", "secret")) {
            val ref = parseSharedLink("https://www.123pan.com/s/abc123?$parameter=abcd")
            assertEquals(parameter, "abcd", ref?.sharePwd)
        }
        val encoded = parseSharedLink("https://www.123pan.com/s/abc123?%70asscode=%61%62%63%64")
        assertEquals("abcd", encoded?.sharePwd)
    }

    @Test
    fun passwordParsingStopsAtUrlDelimitersAndKeepsHyphenatedKey() {
        val ref = parseSharedLink("https://www.123pan.com/123pan/xxxx-yyyy?code=QP0S&#section")
        assertEquals("xxxx-yyyy", ref?.shareKey)
        assertEquals("QP0S", ref?.sharePwd)
    }

    @Test
    fun parsesShareSubdomainAndBareCode() {
        val ref = parseSharedLink("https://1843368299.share.123pan.cn/123pan/7aOITd-wB5xA?pwd=7777#")
        assertEquals("7aOITd-wB5xA", ref?.shareKey)
        assertEquals("7777", ref?.sharePwd)
        assertEquals("RWJUVv-CaWdv", parseSharedLink("RWJUVv-CaWdv")?.shareKey)
        val bare = parseSharedLink("RWJUVv-CaWdv 提取码: QP0S")
        assertEquals("RWJUVv-CaWdv", bare?.shareKey)
        assertEquals("QP0S", bare?.sharePwd)
        assertNull(parseSharedLink("随便搜一下 abc-def 这个词"))
    }

    @Test
    fun parsesTextPwd() {
        val ref = parseSharedLink("分享链接：https://www.123865.com/s/abc123-DEF456 提取码：9x8y")
        assertEquals("abc123-DEF456", ref?.shareKey)
        assertEquals("9x8y", ref?.sharePwd)
    }

    @Test
    fun parsesPercentEncodedExtractionCodeParameterAndValue() {
        val ref = parseSharedLink(
            "https://www.123pan.com/s/abc123?%E6%8F%90%E5%8F%96%E7%A0%81=%61%62%63%64&other=ignored",
        )
        assertEquals("abcd", ref?.sharePwd)
    }

    @Test
    fun onlyCachesDefinitiveShareRejections() {
        assertTrue(isDefinitiveShareLinkFailure(ApiException("分享已过期", 404)))
        assertTrue(isDefinitiveShareLinkFailure(ApiException("资源冲突", 409)))
        assertTrue(isDefinitiveShareLinkFailure(ApiException("分享不存在或已失效")))
        assertFalse(isDefinitiveShareLinkFailure(IOException("DNS failure")))
        assertFalse(isDefinitiveShareLinkFailure(ApiException("请求超时", 408)))
        assertFalse(isDefinitiveShareLinkFailure(ApiException("分享不存在或已失效", 408)))
        assertFalse(isDefinitiveShareLinkFailure(ApiException("请求过于频繁", 429)))
        assertFalse(isDefinitiveShareLinkFailure(ApiException("服务器暂时不可用", 503)))
    }

    @Test
    fun rejectsNonShareUrl() {
        assertNull(parseSharedLink("https://evil123pan.com/s/abc"))
    }
}
