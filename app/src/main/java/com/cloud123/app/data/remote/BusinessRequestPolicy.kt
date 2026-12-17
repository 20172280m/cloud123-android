package com.cloud123.app.data.remote

/** 只有只读GET在明确限流后重试一次；写请求交由业务层核对结果后决定。 */
internal object BusinessRequestPolicy {
    const val MAX_GET_NETWORK_RETRIES = 3

    fun retryReadNetwork(method: String, retryIndex: Int): Boolean =
        method == "GET" && retryIndex in 0 until MAX_GET_NETWORK_RETRIES

    fun readNetworkRetryDelayMillis(retryIndex: Int): Long = when (retryIndex) {
        0 -> 800L
        1 -> 1_600L
        2 -> 3_000L
        else -> throw IllegalArgumentException("网络重试序号无效")
    }

    fun retry(method: String, alreadyRetried: Boolean, rateLimited: Boolean): Boolean =
        method == "GET" && !alreadyRetried && rateLimited

    fun isAuthExpired(httpCode: Int, businessCode: Int): Boolean =
        httpCode == 401 || businessCode == 20101

    /** A share-password rejection is a business error, not evidence that the account token expired. */
    fun isSharePasswordRejection(path: String, code: Int, message: String): Boolean =
        code == 401 && path in setOf("/share/get", "/search/link") &&
            (message.contains("提取码") || message.contains("密码") || message.contains("password", ignoreCase = true))
}
