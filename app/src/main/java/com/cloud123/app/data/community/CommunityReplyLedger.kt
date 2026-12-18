package com.cloud123.app.data.community

internal const val COMMUNITY_REPLY_DAILY_CAP = 20
internal const val COMMUNITY_REPLY_DAY_MILLIS = 24L * 60L * 60L * 1000L

/** State used to reserve a post once while retaining every attempted-reply timestamp. */
internal data class CommunityReplyLedger(
    val attempted: Set<String>,
    val timestamps: Set<Long>,
)

/** A confirmed rejection releases only the per-post reservation, never the daily count. */
internal fun releaseCommunityReplyAttempt(ledger: CommunityReplyLedger, tid: String): CommunityReplyLedger =
    ledger.copy(attempted = ledger.attempted - tid)

internal fun pruneCommunityReplyTimestamps(timestamps: Set<Long>, nowMillis: Long): Set<Long> {
    val cutoff = nowMillis - COMMUNITY_REPLY_DAY_MILLIS
    return timestamps.filterTo(mutableSetOf()) { it >= cutoff && it > 0L }
}

internal fun classifyReplyOutcome(httpStatus: Int?, businessCode: Int?, message: String): ReplyOutcome {
    val normalized = message.lowercase()
    if (httpStatus == 401 || httpStatus == 403 ||
        listOf("请先登录", "未登录", "登录后", "登陆后", "login required", "sign in").any(normalized::contains)
    ) return ReplyOutcome.LOGIN_REQUIRED
    if (httpStatus == 429) return ReplyOutcome.REJECTED
    if (httpStatus != null && httpStatus !in 200..299) {
        return if (httpStatus in 400..499) ReplyOutcome.REJECTED else ReplyOutcome.UNCONFIRMED
    }
    return when (businessCode) {
        0 -> ReplyOutcome.SUCCESS
        null -> ReplyOutcome.UNCONFIRMED
        else -> ReplyOutcome.REJECTED
    }
}
