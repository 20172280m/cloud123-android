package com.cloud123.app.data.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityReplyOutcomeTest {
    @Test fun successResponseConsumesReservation() {
        assertEquals(ReplyOutcome.SUCCESS, classifyReplyOutcome(200, 0, ""))
    }

    @Test fun successCodeWinsOverLoginWording() {
        assertEquals(ReplyOutcome.SUCCESS, classifyReplyOutcome(200, 0, "登录后可见"))
    }

    @Test fun unknownNonzeroCodeWithoutMessageStaysUnconfirmed() {
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(200, 999, ""))
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(200, -99, ""))
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(408, null, ""))
    }

    @Test fun negativeBusinessCodeIsRejectedAndReleasable() {
        assertEquals(ReplyOutcome.REJECTED, classifyReplyOutcome(200, -2, "回复过于频繁"))
    }

    @Test fun positiveBusinessCodeIsRejectedAsValidationFailure() {
        assertEquals(ReplyOutcome.REJECTED, classifyReplyOutcome(200, 3, "message 不能为空"))
    }

    @Test fun loginMessagesAndAuthStatusesRequireLogin() {
        assertEquals(ReplyOutcome.LOGIN_REQUIRED, classifyReplyOutcome(200, -1, "请先登录后再回复"))
        assertEquals(ReplyOutcome.LOGIN_REQUIRED, classifyReplyOutcome(401, null, ""))
        assertEquals(ReplyOutcome.LOGIN_REQUIRED, classifyReplyOutcome(403, null, ""))
    }

    @Test fun tooManyRequestsIsDefiniteRejection() {
        assertEquals(ReplyOutcome.REJECTED, classifyReplyOutcome(429, null, ""))
    }

    @Test fun successCodeWinsOverMisleadingMessage() {
        assertEquals(ReplyOutcome.SUCCESS, classifyReplyOutcome(200, 0, "请先登录后再回复"))
    }

    @Test fun unfamiliarBusinessCodeRemainsUnconfirmed() {
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(200, 721, "服务暂时不可用"))
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(200, -721, "未知错误"))
    }

    @Test fun loginRedirectsAndHtmlLoginPagesAreRecognized() {
        assertTrue(isCommunityLoginRedirect(302, "?user-login.htm"))
        assertTrue(isCommunityLoginRedirect(303, "/login"))
        assertFalse(isCommunityLoginRedirect(302, "?thread-22.htm"))
        assertTrue(isCommunityLoginHtml("""<html><form action="?user-login.htm"><input type=password></form></html>"""))
        assertFalse(isCommunityLoginHtml("""<html><a href="?user-logout.htm">退出</a></html>"""))
    }

    @Test fun loginRedirectAndLoginHtmlAreClassifiedForReservationRelease() {
        assertEquals(
            ReplyOutcome.LOGIN_REQUIRED,
            classifyCommunityReplyResponse(302, "?user-login.htm", "", null, ""),
        )
        assertEquals(
            ReplyOutcome.LOGIN_REQUIRED,
            classifyCommunityReplyResponse(200, null, """<form action="?user-login.htm"><input type=password></form>""", null, ""),
        )
    }

    @Test fun serverFailureAndMissingResponseRemainUnconfirmed() {
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(503, null, ""))
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(200, null, ""))
    }

    @Test fun successBusinessCodeWinsOverLoginHtmlInReplyResponse() {
        assertEquals(
            ReplyOutcome.SUCCESS,
            classifyCommunityReplyResponse(
                200,
                null,
                """<form action="?user-login.htm"></form>""",
                0,
                "回复成功，登录后查看",
            ),
        )
    }
}
