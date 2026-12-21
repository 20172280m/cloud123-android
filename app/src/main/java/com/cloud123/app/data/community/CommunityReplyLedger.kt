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

/** Explicit recovery has the same narrow effect as a confirmed rejection and keeps the daily count. */
internal fun resetCommunityReplyAttempt(ledger: CommunityReplyLedger, tid: String): CommunityReplyLedger =
    ledger.copy(attempted = ledger.attempted - tid)

internal fun pruneCommunityReplyTimestamps(timestamps: Set<Long>, nowMillis: Long): Set<Long> {
    val cutoff = nowMillis - COMMUNITY_REPLY_DAY_MILLIS
    return timestamps.filterTo(mutableSetOf()) { it >= cutoff && it > 0L }
}

internal fun classifyReplyOutcome(httpStatus: Int?, businessCode: Int?, message: String): ReplyOutcome {
    val normalized = message.lowercase(java.util.Locale.ROOT)
    if (httpStatus == 401 || httpStatus == 403) return ReplyOutcome.LOGIN_REQUIRED
    if (httpStatus == 429) return ReplyOutcome.REJECTED
    if (httpStatus != null && httpStatus !in 200..299) {
        // 408 may mean the POST was already processed; stay unconfirmed.
        return if (httpStatus in 400..499 && httpStatus != 408) ReplyOutcome.REJECTED else ReplyOutcome.UNCONFIRMED
    }
    // A successful business code takes precedence over free-form message text.
    if (businessCode == 0) return ReplyOutcome.SUCCESS
    if (listOf("请先登录", "未登录", "登录后", "登陆后", "login required", "sign in").any(normalized::contains)) {
        return ReplyOutcome.LOGIN_REQUIRED
    }
    if (businessCode == null || message.isBlank()) return ReplyOutcome.UNCONFIRMED
    // Only release for a recognizable business rejection or field-validation response.
    // Unfamiliar non-zero codes stay reserved until a GET can establish the post state.
    val definiteRejection = if (businessCode < 0) {
        listOf("频繁", "稍后再试", "拒绝", "失败", "不允许", "限制").any(normalized::contains)
    } else {
        listOf("不能为空", "必填", "格式错误", "字段", "缺少", "invalid", "required").any(normalized::contains)
    }
    return if (definiteRejection) ReplyOutcome.REJECTED else ReplyOutcome.UNCONFIRMED
}

internal fun isCommunityLoginRedirect(httpStatus: Int, location: String?): Boolean {
    if (httpStatus !in 300..399 || location.isNullOrBlank()) return false
    val path = location.lowercase(java.util.Locale.ROOT)
    return path.contains("user-login") || path.contains("login.htm") || path.contains("/login")
}

internal fun isCommunityLoginHtml(body: String): Boolean {
    if (body.isBlank()) return false
    val document = org.jsoup.Jsoup.parse(body)
    val hasLoginForm = document.select("form[action]").any { form ->
        val action = form.attr("action").lowercase(java.util.Locale.ROOT)
        action.contains("user-login") || action.contains("login.htm") || action.contains("/login")
    }
    val hasLoginLink = document.select("a[href]").any { anchor ->
        val href = anchor.attr("href").lowercase(java.util.Locale.ROOT)
        href.contains("user-login") || href.contains("login.htm") || href.contains("/login")
    }
    val loggedOutMarker = body.contains("?user-logout.htm", ignoreCase = true)
    return (hasLoginForm || hasLoginLink || body.contains("?user-login.htm", ignoreCase = true)) && !loggedOutMarker
}

internal fun classifyCommunityReplyResponse(
    httpStatus: Int,
    location: String?,
    body: String,
    businessCode: Int?,
    message: String,
): ReplyOutcome = when {
    isCommunityLoginRedirect(httpStatus, location) -> ReplyOutcome.LOGIN_REQUIRED
    httpStatus in 200..299 && businessCode == 0 -> ReplyOutcome.SUCCESS
    httpStatus in 200..299 && isCommunityLoginHtml(body) -> ReplyOutcome.LOGIN_REQUIRED
    else -> classifyReplyOutcome(httpStatus, businessCode, message)
}
