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
    fun parsesShareRoutesWithHtmlSuffixAndGenericHost() {
        val ps = parseSharedLink("https://www.123pan.com/ps/RWJUVv-CaWdv.html?password=QP0S")
        assertEquals("RWJUVv-CaWdv", ps?.shareKey)
        assertEquals("QP0S", ps?.sharePwd)

        val genericHost = parseSharedLink("https://example.com/s/RWJUVv-CaWdv?pwd=QP0S")
        assertEquals("RWJUVv-CaWdv", genericHost?.shareKey)
        assertEquals("QP0S", genericHost?.sharePwd)

        for (host in listOf("123pan.cn", "123912.com", "123635.com", "123865.com", "123684.com")) {
            assertEquals("RWJUVv-CaWdv", parseSharedLink("https://$host/s/RWJUVv-CaWdv")?.shareKey)
        }
    }

    @Test
    fun acceptsOnlyShareCodesBetweenFourAndThirtyTwoCharacters() {
        assertEquals("abcd", parseSharedLink("https://www.123pan.com/s/abcd")?.shareKey)
        assertEquals("a".repeat(32), parseSharedLink("https://www.123pan.com/s/${"a".repeat(32)}")?.shareKey)
        assertNull(parseSharedLink("https://www.123pan.com/s/a"))
        assertNull(parseSharedLink("https://www.123pan.com/s/abc"))
        // 与 share-parser 一致：路径码按 {4,32} 截取。
        assertEquals("a".repeat(32), parseSharedLink("https://www.123pan.com/s/${"a".repeat(33)}")?.shareKey)
    }

    @Test
    fun rejectsNonSharePathsAndOtherProtocols() {
        assertNull(parseSharedLink("https://www.123pan.com/login"))
        assertNull(parseSharedLink("https://example.com/about"))
        // 不限域名与协议写法，只认分享路径。
        assertEquals("RWJUVv-CaWdv", parseSharedLink("ftp://www.123pan.com/s/RWJUVv-CaWdv")?.shareKey)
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
    }

    @Test
    fun passwordParsingStopsAtUrlDelimitersAndKeepsHyphenatedKey() {
        val ref = parseSharedLink("https://www.123pan.com/123pan/xxxx-yyyy?code=QP0S&#section")
        assertEquals("xxxx-yyyy", ref?.shareKey)
        assertEquals("QP0S", ref?.sharePwd)
    }

    @Test
    fun passwordParsingStopsBeforeTrailingUrlPunctuation() {
        for (punctuation in listOf(")", "]", ",", "，", "。", ";", "!", ".")) {
            val ref = parseSharedLink("https://www.123pan.com/s/abcd?pwd=QP0S$punctuation 后续文字")
            assertEquals("QP0S", ref?.sharePwd)
        }
        val valuePunctuation = parseSharedLink("https://www.123pan.com/s/abcd?code=QP0S,extra")
        assertEquals("", valuePunctuation?.sharePwd)
    }

    @Test
    fun passwordParametersFromAdjacentUnrelatedUrlsAreIgnored() {
        val ref = parseSharedLink("https://www.123pan.com/s/abcd)https://other.example/?code=BAD1")
        assertEquals("abcd", ref?.shareKey)
        assertEquals("", ref?.sharePwd)

        val adjacentShares = parseSharedLink(
            "https://www.123pan.com/s/AAAA https://www.123pan.com/s/BBBB 提取码: BAD1",
        )
        assertEquals("AAAA", adjacentShares?.shareKey)
        assertEquals("", adjacentShares?.sharePwd)
    }

    @Test
    fun fragmentParametersAreNotTreatedAsSharePasswords() {
        val ref = parseSharedLink("https://www.123pan.com/s/abcd#code=BAD1")
        assertEquals("abcd", ref?.shareKey)
        assertEquals("", ref?.sharePwd)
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
        // 与 share-parser 一致：裸码在整串里找。
        assertEquals("abcd-efg", parseSharedLink("分享给你 abcd-efg 提取码: QP0S")?.shareKey)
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

        val encodedPwd = parseSharedLink("https://www.123pan.com/s/abc123?pwd=%61%62%63%64")
        assertEquals("abcd", encodedPwd?.sharePwd)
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
        // 不限域名：任意域名的 /s/<code> 都解析；无分享路径/裸码才返回 null。
        assertEquals("abcd", parseSharedLink("https://evil123pan.com/s/abcd")?.shareKey)
        assertNull(parseSharedLink("https://www.123pan.com/login"))
        assertNull(parseSharedLink("https://video-download.com"))
        assertNull(parseSharedLink("video-download.com"))
        assertNull(parseSharedLink("prefixabcd-efgSuffix"))
        assertNull(parseSharedLink("Star-Wars"))
        assertNull(parseSharedLink("macBook-pro"))
        assertNull(parseSharedLink("NASA-Official"))
        assertNull(parseSharedLink("分享了 Node-RED 教程"))
        assertEquals("abcd-EFGH", parseSharedLink("abcd-EFGH")?.shareKey)
        assertEquals("ABCDEF-abcd", parseSharedLink("ABCDEF-abcd")?.shareKey)
        assertEquals(
            "RWJUVv-CaWdv",
            parseSharedLink("Star-Wars 分享链接：RWJUVv-CaWdv 提取码：QP0S")?.shareKey,
        )
        assertNull(parseSharedLink("Office-365 部署教程"))
        assertNull(parseSharedLink("Office-365"))
        assertNull(parseSharedLink("2024-Update"))
        assertNull(parseSharedLink("2024-2025"))
        assertNull(parseSharedLink("ab"))
        assertNull(parseSharedLink(""))
    }

    @Test
    fun bareCodePasswordContextStopsAtTheNextBareShareCode() {
        val ref = parseSharedLink("分享链接：AAAA-bbb；分享链接：CCCC-ddd 提取码：BAD1")
        assertEquals("AAAA-bbb", ref?.shareKey)
        assertEquals("", ref?.sharePwd)
    }

    @Test
    fun passwordTextAfterLongShareUrlStillParses() {
        val longUrl = "https://files.example/s/abcd?unused=${"x".repeat(120)}"
        val ref = parseSharedLink("$longUrl 提取码：QP0S")
        assertEquals("abcd", ref?.shareKey)
        assertEquals("QP0S", ref?.sharePwd)
    }

    @Test
    fun picksWhicheverProviderLinkAppearsFirstInText() {
        val c123First = "https://www.123pan.com/s/abcd?pwd=2222 https://guangyapan.com/s/gy1234?code=1111"
        assertEquals(
            com.cloud123.app.core.CloudProvider.CLOUD123,
            com.cloud123.app.data.detectSharedLinkProvider(c123First),
        )
        assertEquals("abcd", parseSharedLink(c123First)?.shareKey)

        val gyFirst = "https://guangyapan.com/s/gy1234?code=1111 https://www.123pan.com/s/abcd?pwd=2222"
        assertEquals(
            com.cloud123.app.core.CloudProvider.GUANGYA,
            com.cloud123.app.data.detectSharedLinkProvider(gyFirst),
        )
        assertEquals("gy1234", parseSharedLink(gyFirst)?.shareKey)
    }

    @Test
    fun balancedParensInsideGuangyaUrlPreventMisreadingInnerSharePathAs123() {
        val text = "https://guangyapan.com/s/gy1234?meta=(x)&next=https://other.example/s/fake1234"
        assertNull(
            com.cloud123.app.data.parseSharedLinkForProvider(text, com.cloud123.app.core.CloudProvider.CLOUD123),
        )
        assertEquals(
            com.cloud123.app.core.CloudProvider.GUANGYA,
            com.cloud123.app.data.detectSharedLinkProvider(text),
        )
    }

    @Test
    fun bareCodeAfterGuangyaUrlDoesNotStealPrecedingPassword() {
        val text = "https://guangyapan.com/s/gy1234 提取码:1111 分享码: abcd-efg"
        val ref = com.cloud123.app.data.parseSharedLinkForProvider(
            text,
            com.cloud123.app.core.CloudProvider.CLOUD123,
        )
        assertEquals("abcd-efg", ref?.shareKey)
        assertEquals("", ref?.sharePwd)
    }
}
