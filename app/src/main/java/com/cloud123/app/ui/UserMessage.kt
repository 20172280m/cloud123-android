package com.cloud123.app.ui

import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.FileSystemException
import kotlinx.coroutines.CancellationException

/** 不把底层异常、服务器地址或 HTML 带到用户界面。保留可操作的业务提示。 */
internal fun Throwable.userMessage(fallback: String): String = when (this) {
    is CancellationException -> throw this
    is SocketTimeoutException -> "连接超时，请稍后重试"
    is FileNotFoundException, is FileSystemException, is SecurityException -> fallback
    is IOException -> message.orEmpty().displayMessage("网络连接失败，请检查网络后重试")
    else -> message.orEmpty().displayMessage(fallback)
}

internal fun String.displayMessage(fallback: String): String {
    val text = trim()
    return when {
        text.length > 120 || text.contains('\n') || text.contains("://") || text.contains('<') -> fallback
        text.contains("timeout", ignoreCase = true) -> "连接超时，请稍后重试"
        text.contains("Unable to resolve host", ignoreCase = true) ||
            text.contains("Failed to connect", ignoreCase = true) -> "网络连接失败，请检查网络后重试"
        text.any { it in '\u4e00'..'\u9fff' } -> text
        else -> fallback
    }
}
