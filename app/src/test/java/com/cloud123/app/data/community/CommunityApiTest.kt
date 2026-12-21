package com.cloud123.app.data.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityApiTest {
    @Test fun searchResultsRemoveHighlightedMarkupAndExtractFields() {
        val html = """
            <ul><li class="media thread tap" data-href="?thread-123.htm" data-tid="123">
              <a href="?user-9.htm" tabindex="-1"><img class="avatar-3"></a>
              <div class="media-body">
                <div class="style3_subject">
                  <a href="?thread-123.htm"><span class="text-danger">星</span>际穿越</a>
                  <a href="?forum-1-1.htm&amp;tagids=2" class="badge">1080p</a>
                  <a href="?forum-1-1.htm&amp;tagids=3" class="badge">欧美</a>
                </div>
                <a href="?user-9.htm" class="username">小明</a>
                <span class="date">2024-01-02 12:34</span>
                <a href="?thread-123.htm#comments"><span title="评论"><span>8</span></span></a>
                <span class="ml-2"><span class="far fa-thumbs-up"></span><span>12</span></span>
              </div>
            </li></ul>
        """.trimIndent()
        val post = parseCommunitySearchHtml(html).single()
        assertEquals("123", post.id)
        assertEquals("星际穿越", post.title)
        assertEquals(listOf("1080p", "欧美"), post.tags)
        assertEquals("小明", post.author)
        assertEquals("2024-01-02 12:34", post.publishedAt)
        assertEquals("8", post.comments)
        assertEquals("12", post.likes)
    }

    @Test fun directShareIsOnlyReadFromFirstPostBodyAndIncludesAccessCode() {
        val html = """
            <h1>资源帖</h1>
            <div class="message" isfirst="1">下载：<a href="https://www.123pan.com/s/AbCdEf">点此</a> 访问码：a1b2</div>
            <div class="message">回复链接：https://www.123pan.com/s/ReplyWrong</div>
        """.trimIndent()
        val thread = parseCommunityThreadHtml(html, "12")
        assertEquals("资源帖", thread.title)
        assertTrue(thread.shareLink.orEmpty().contains("AbCdEf"))
        assertTrue(thread.shareLink.orEmpty().contains("a1b2"))
        assertFalse(thread.shareLink.orEmpty().contains("ReplyWrong"))
        assertFalse(thread.locked)
    }

    @Test fun replyLockedPostIsRecognizedAndNeverMistakesReplyLinksForMainLink() {
        val html = """
            <div class="message" isfirst="1">您好，本帖含有特定内容，请回复后再查看。</div>
            <div class="message">https://www.123pan.com/s/ReplyOnly</div>
        """.trimIndent()
        val thread = parseCommunityThreadHtml(html, "44")
        assertTrue(thread.locked)
        assertNull(thread.shareLink)
    }

    @Test fun replyFormMatchesForumContract() {
        assertEquals(
            linkedMapOf("doctype" to "1", "return_html" to "1", "quotepid" to "0", "message" to "感谢分享", "quick_reply_message" to "0"),
            communityReplyForm(),
        )
    }

    @Test fun missingMetricsAreNullInsteadOfSyntheticZero() {
        val post = parseCommunitySearchHtml("""
            <ul><li class="media thread" data-tid="9">
              <a href="?thread-9.htm">无统计</a>
            </li></ul>
        """.trimIndent()).single()
        assertNull(post.comments)
        assertNull(post.likes)
    }

    @Test fun extractionCodeDoesNotTruncateSixCharacters() {
        val thread = parseCommunityThreadHtml("""
            <div class="message" isfirst="1">https://www.123pan.com/s/AbCdEf 提取码：123456</div>
        """.trimIndent(), "10")
        assertTrue(thread.shareLink.orEmpty().contains("123456"))
    }

    @Test fun bareShareCodeAndExtractionCodeAreNormalized() {
        val thread = parseCommunityThreadHtml("""
            <div class="message" isfirst="1">RWJUVv-CaWdv 提取码：QP0S</div>
        """.trimIndent(), "14")
        assertEquals("https://www.123pan.com/s/RWJUVv-CaWdv?pwd=QP0S", thread.shareLink)
    }

    @Test fun ordinaryHyphenatedThreadTitleIsNotTreatedAsBareShareCode() {
        val thread = parseCommunityThreadHtml("""
            <div class="message" isfirst="1">Office-365 部署教程</div>
        """.trimIndent(), "15")
        assertNull(thread.shareLink)
    }

    @Test fun extractionCodeAfterAnotherShareLinkIsNotAttachedToTheFirstLink() {
        val thread = parseCommunityThreadHtml("""
            <div class="message" isfirst="1">
                <a href="https://www.123pan.com/s/AAAA">第一个</a>
                <a href="https://www.123pan.com/s/BBBB">第二个</a> 提取码：BAD1
            </div>
        """.trimIndent(), "16")
        assertEquals("https://www.123pan.com/s/AAAA", thread.shareLink)
    }

    @Test fun extractionCodeNextToTheFirstShareLinkIsKeptBeforeTheNextLink() {
        val thread = parseCommunityThreadHtml("""
            <div class="message" isfirst="1">
                <a href="https://www.123pan.com/s/AAAA">第一个</a> 提取码：A1B2
                <a href="https://www.123pan.com/s/BBBB">第二个</a> 提取码：C3D4
            </div>
        """.trimIndent(), "17")
        assertEquals("https://www.123pan.com/s/AAAA?pwd=A1B2", thread.shareLink)
    }

    @Test fun mshareLinksAreNormalizedAndRecognizePasswordParameters() {
        for (parameter in listOf("pwd", "password", "passcode", "code", "secret")) {
            val thread = parseCommunityThreadHtml("""
                <div class="message" isfirst="1"><a href="https://1849243207.mshare.123pan.cn/123pan/Ir4Evd-akyQA?notoken=1&amp;$parameter=abcd">分享</a></div>
            """.trimIndent(), "11")
            assertEquals("https://www.123pan.com/s/Ir4Evd-akyQA?pwd=abcd", thread.shareLink)
        }
    }

    @Test fun mshareLinksUsePasswordOrCodeFromNearbyThreadText() {
        for (label in listOf("密码", "password", "提取码", "访问码")) {
            val thread = parseCommunityThreadHtml("""
                <div class="message" isfirst="1"><a href="https://1849243207.mshare.123pan.cn/123pan/Ir4Evd-akyQA">分享</a> $label: abcd</div>
            """.trimIndent(), "12")
            assertEquals("https://www.123pan.com/s/Ir4Evd-akyQA?pwd=abcd", thread.shareLink)
        }
    }

    @Test fun mshareWithoutNearbyPasswordReturnsOnlyCanonicalKey() {
        val thread = parseCommunityThreadHtml("""
            <div class="message" isfirst="1"><a href="https://1849243207.mshare.123pan.cn/123pan/Ir4Evd-akyQA">分享</a></div>
        """.trimIndent(), "13")
        assertEquals("https://www.123pan.com/s/Ir4Evd-akyQA", thread.shareLink)
    }

    @Test fun duplicateThreadIdsAreRemovedFromSearchResults() {
        val html = """
            <ul>
              <li class="media thread" data-tid="123"><a href="?thread-123.htm">第一行</a></li>
              <li class="media thread" data-tid="123"><a href="?thread-123.htm">重复行</a></li>
              <li class="media thread" data-tid="456"><a href="?thread-456.htm">另一帖</a></li>
            </ul>
        """.trimIndent()
        val posts = parseCommunitySearchHtml(html)
        assertEquals(listOf("123", "456"), posts.map { it.id })
        assertEquals("第一行", posts.first().title)
    }

    @Test fun searchResultsAreDeduplicatedByThreadId() {
        val row = """<li class="media thread" data-tid="7"><a href="?thread-7.htm">标题</a></li>"""
        val posts = parseCommunitySearchHtml("<ul>$row$row</ul>")
        assertEquals(1, posts.size)
        assertEquals("7", posts.single().id)
    }

    @Test fun credentialsStayOnSelectedDomainAcrossRedirects() {
        assertTrue(shouldAttachCommunityCredentials("pan1.me", "pan1.me"))
        assertTrue(shouldAttachCommunityCredentials("pan1.me", "PAN1.ME"))
        assertFalse(shouldAttachCommunityCredentials("pan1.me", "123panfx.com"))
    }

    @Test fun onlySelectedDomainLoginTargetProvesSessionExpired() {
        assertTrue(isCommunitySessionExpiredTarget("pan1.me", "pan1.me", "https://pan1.me/?user-login.htm"))
        // Mirror host asking for login must not clear the stored session.
        assertFalse(isCommunitySessionExpiredTarget("pan1.me", "123panfx.com", "https://123panfx.com/?user-login.htm"))
        assertFalse(isCommunitySessionExpiredTarget("pan1.me", "pan1.me", "https://pan1.me/?thread-1.htm"))
    }

    @Test fun loginPageBodyIsRecognizedForReplyResponses() {
        assertTrue(isCommunityLoginPage("<form name=\"user-login\"></form>"))
        assertTrue(isCommunityLoginPage("<form id='form' action='?user-login.htm'></form>"))
        assertTrue(isCommunityLoginPage("<a href=\"?user-login.htm\">登录</a>"))
        assertFalse(isCommunityLoginPage("{\"code\":0}"))
    }

    @Test fun searchUrlUsesForumRouteAndEncodesSpacesAsPercent20() {
        assertEquals("https://pan1.me/?search-%E6%98%9F%E9%99%85%E7%A9%BF%E8%B6%8A-1.htm", communitySearchUrl("pan1.me", "星际穿越"))
        assertEquals("https://123panfx.com/?search-hello%20world-1.htm", communitySearchUrl("123panfx.com", "hello world"))
        assertFalse(communitySearchUrl("pan1.me", "hello world").contains("+"))
    }

    @Test fun guangyaLinksInForumPostAreIgnoredInsteadOfRewrittenTo123() {
        val html = """
            <h1>光鸭资源</h1>
            <div class="message" isfirst="1">下载：<a href="https://guangyapan.com/s/GyOnly123?code=1111">点此</a></div>
        """.trimIndent()
        val thread = parseCommunityThreadHtml(html, "99", "https://pan1.me")
        assertNull(thread.shareLink)
    }

    @Test fun wwwSubdomainBelongsToSelectedCommunityDomainOnly() {
        assertTrue(shouldAttachCommunityCredentials("pan1.me", "www.pan1.me"))
        assertFalse(shouldAttachCommunityCredentials("pan1.me", "www.123panfx.com"))
        assertFalse(shouldAttachCommunityCredentials("pan1.me", "evil.pan1.me"))
    }
}
