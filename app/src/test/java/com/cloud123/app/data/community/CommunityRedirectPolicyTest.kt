package com.cloud123.app.data.community

import com.cloud123.app.core.ApiException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CommunityRedirectPolicyTest {
    @Test fun sameHostRedirectRemainsAllowedForTheOriginalSessionCookie() {
        val source = "https://pan1.me/?my.htm".toHttpUrl()
        val target = "https://pan1.me/?user-profile.htm".toHttpUrl()

        assertEquals(CommunityRedirectPolicy.SAME_HOST, communityRedirectPolicy(source, target))
        assertSame(target, requireCommunitySameHostRedirect(source, target))
    }

    @Test fun crossMirrorLoginRedirectIsStoppedWithoutBeingClassifiedAsExpiredLogin() {
        val source = "https://pan1.me/?my.htm".toHttpUrl()
        val target = "https://123panfx.com/?user-login.htm".toHttpUrl()

        assertEquals(CommunityRedirectPolicy.CROSS_MIRROR, communityRedirectPolicy(source, target))
        try {
            requireCommunitySameHostRedirect(source, target)
            fail("cross-mirror redirects must be stopped")
        } catch (_: CommunityMirrorRedirectException) {
            // This exception does not trigger the UI path that clears saved cookies.
        }
    }

    @Test fun nonHttpsAndNonAllowListedRedirectsAreRejected() {
        val source = "https://pan1.me/?my.htm".toHttpUrl()
        val http = "http://pan1.me/?user-login.htm".toHttpUrl()
        val external = "https://example.org/?user-login.htm".toHttpUrl()
        val alternatePort = "https://pan1.me:444/?user-login.htm".toHttpUrl()
        val userInfo = "https://user@pan1.me/?user-login.htm".toHttpUrl()

        assertEquals(CommunityRedirectPolicy.DISALLOWED, communityRedirectPolicy(source, http))
        assertEquals(CommunityRedirectPolicy.DISALLOWED, communityRedirectPolicy(source, external))
        assertEquals(CommunityRedirectPolicy.DISALLOWED, communityRedirectPolicy(source, alternatePort))
        assertEquals(CommunityRedirectPolicy.DISALLOWED, communityRedirectPolicy(source, userInfo))
        try {
            requireCommunitySameHostRedirect(source, external)
            fail("external redirects must be stopped")
        } catch (_: ApiException) {
            // Invalid redirects must not be mistaken for session expiry.
        }
    }

    @Test fun webViewUrlAllowListRejectsUserInfoAndNonDefaultPorts() {
        assertTrue(isAllowedCommunityWebViewUrl("https://pan1.me/?user-login.htm"))
        assertTrue(isAllowedCommunityWebViewUrl("https://www.123panfx.com:443/?user-login.htm"))
        assertFalse(isAllowedCommunityWebViewUrl("http://pan1.me/?user-login.htm"))
        assertFalse(isAllowedCommunityWebViewUrl("https://user@pan1.me/?user-login.htm"))
        assertFalse(isAllowedCommunityWebViewUrl("https://pan1.me:444/?user-login.htm"))
        assertFalse(isAllowedCommunityWebViewUrl("https://pan1.me.evil.org/?user-login.htm"))
        assertTrue(shouldBlockCommunityWebViewNavigation(true, "https://outside.example/"))
        assertFalse(shouldBlockCommunityWebViewNavigation(false, "https://outside.example/"))
    }

    @Test fun documentStartScriptUsesOriginRulesWithoutPathComponents() {
        assertEquals(
            setOf(
                "https://pan1.me",
                "https://www.pan1.me",
                "https://123panfx.com",
                "https://www.123panfx.com",
            ),
            communityWebViewAllowedOriginRules(),
        )
    }

    @Test fun requestInterceptionOnlyBlocksDisallowedMainFrameRequests() {
        assertTrue(shouldInterceptCommunityMainFrameRequest(true, "https://outside.example/"))
        assertTrue(shouldInterceptCommunityMainFrameRequest(true, null))
        assertFalse(shouldInterceptCommunityMainFrameRequest(true, "https://pan1.me/?user-login.htm"))
        assertFalse(shouldInterceptCommunityMainFrameRequest(false, "https://outside.example/image.png"))
    }
}
