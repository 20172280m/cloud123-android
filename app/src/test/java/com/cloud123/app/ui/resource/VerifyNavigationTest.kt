package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtSourcePluginEngine
import org.junit.Assert.*
import org.junit.Test

class VerifyNavigationTest {
    private val login = "https://example.test/login"
    private val waiting = VerifyNavigation(login)

    @Test fun onlyTheCurrentOriginCanHaveItsLoginLayoutAdjusted() {
        val origin = pluginOrigin(login)
        assertTrue(canAdjustLoginLayout(origin, login, "form"))
        assertTrue(canAdjustLoginLayout(origin, "https://example.test/list", "form"))
        assertFalse(canAdjustLoginLayout(origin, "https://other.test/login", "form"))
        assertFalse(canAdjustLoginLayout(origin, login, "signed"))
        assertFalse(canAdjustLoginLayout("", "about:blank", "form"))
    }

    @Test fun headerKeepsThePurposeWithoutRepeatingTheSourceType() {
        assertEquals("JavDB · 网页登录", verifyHeading("JavDB 网页源", true))
        assertEquals("AVDB · 网页登录", verifyHeading("AVDB", true))
        assertEquals("网页登录", verifyHeading("网页源", true))
        assertEquals("示例 · 网页验证", verifyHeading("示例", false))
    }

    @Test fun scriptOnlyLoginUsesTheActualLoginPath() {
        val protected = "https://example.test/list?page=2"
        assertEquals(login, ExtSourcePluginEngine.loginDestination(protected, "<script>window.location.href='/login'</script>"))
        assertEquals("https://example.test/auth/signin", ExtSourcePluginEngine.loginDestination(protected, "window.location.href='/auth/signin'"))
        assertEquals(protected, ExtSourcePluginEngine.loginDestination(protected, "<form action='/login'>"))
        assertEquals(login + "?next=1", ExtSourcePluginEngine.loginDestination(login + "?next=1", "window.location='/login'"))
    }

    @Test fun emptyDocumentCannotEnableFinishAndCanRenderLater() {
        val empty = waiting.inspected(waiting.id, hasContent = false)
        assertFalse(empty.ready)
        assertTrue(empty.loading)
        assertTrue(empty.inspected(empty.id, hasContent = true).ready)
        assertTrue(empty.timedOut().error.contains("空白"))
        assertTrue(waiting.timedOut().error.contains("超时"))
    }

    @Test fun transientHttpStatusDoesNotHideVisibleVerification() {
        val challenge = waiting.httpError(login, 403, mainFrame = true)
        assertTrue(challenge.inspected(challenge.id, hasContent = true).ready)
        assertEquals(waiting, waiting.httpError(login, 404, mainFrame = false))
        assertEquals(waiting, waiting.httpError("https://example.test/old", 500, mainFrame = true))
        assertTrue(waiting.httpError(login, 503, true).timedOut().error.contains("503"))
    }

    @Test fun stalledOrFailedViewCannotBeRevivedByLateCallbacks() {
        val failed = waiting.failed("网页连接失败")
        assertFalse(failed.loading)
        assertFalse(failed.ready)
        assertEquals(failed, failed.inspected(waiting.id, hasContent = true))
        assertEquals(failed, failed.timedOut())
        assertEquals(failed, failed.started(login))
        val ready = waiting.inspected(waiting.id, hasContent = true)
        assertEquals(ready, ready.timedOut())
        assertFalse(ready.failed("网页显示中断").ready)
    }

    @Test fun responseCanArriveBeforeWebViewReportsPageStart() {
        val next = "https://example.test/step"
        val opened = waiting.inspected(waiting.id, true).started(next)
        assertTrue(opened.loading)
        val error = opened.httpError(next, 503, mainFrame = true)
        assertEquals(error, error.pageStarted(next))
        assertTrue(error.pageStarted(next).timedOut().error.contains("503"))
        val redirected = error.pageStarted(login)
        assertEquals(login, redirected.url)
        assertNotEquals(opened.id, redirected.id)
        assertFalse(redirected.timedOut().error.contains("503"))
    }

    @Test fun navigationToSameUrlInvalidatesEarlierDomCheck() {
        val page = waiting.httpError(login, 403, true).started(login)
        assertNotEquals(waiting.id, page.id)
        assertEquals(page, page.inspected(waiting.id, true))
        assertTrue(page.loading)
        assertFalse(page.timedOut().error.contains("403"))
        assertTrue(page.inspected(page.id, true).ready)
    }
}
