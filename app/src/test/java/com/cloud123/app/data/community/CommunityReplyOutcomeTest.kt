package com.cloud123.app.data.community

import org.junit.Assert.assertEquals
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

    @Test fun serverFailureAndMissingResponseRemainUnconfirmed() {
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(503, null, ""))
        assertEquals(ReplyOutcome.UNCONFIRMED, classifyReplyOutcome(200, null, ""))
    }
}
