package com.cloud123.app.ui.resource

/** 只跟踪主文档。进度 100% 和 onPageFinished 均不代表已经画出了表单。 */
internal data class VerifyNavigation(
    val url: String,
    val id: Long = 0,
    val ready: Boolean = false,
    val error: String = "",
    val empty: Boolean = false,
    private val httpStatus: Int? = null,
) {
    val loading get() = !ready && error.isEmpty()

    fun started(target: String) = if (error.isEmpty()) VerifyNavigation(target, id + 1) else this

    // 某些 WebView 在收到响应后才触发 onPageStarted，保留已经开始的同一次请求和错误码。
    fun pageStarted(target: String) = if (loading && url == target) this else started(target)

    // 部分站点用 403/503 返回可交互的验证页面，先让网页有机会显示。
    fun httpError(target: String, status: Int, mainFrame: Boolean): VerifyNavigation =
        if (loading && mainFrame && target == url) copy(httpStatus = status) else this

    fun inspected(navigation: Long, hasContent: Boolean): VerifyNavigation =
        if (loading && id == navigation) copy(ready = hasContent, empty = !hasContent) else this

    fun failed(message: String) = if (error.isNotEmpty()) this else copy(ready = false, error = message)

    fun timedOut() = if (!loading) this else failed(when {
        httpStatus != null -> "站点暂时无法显示网页（HTTP $httpStatus）"
        empty -> "站点返回了空白页"
        else -> "网页加载超时，请检查网络后重试"
    })
}
