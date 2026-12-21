package com.cloud123.app.data.community

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.Http
import com.cloud123.app.data.parseSharedLinkForProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.Locale
import kotlin.random.Random

/** Community host selection is deliberately allow-listed; callers never supply an arbitrary URL. */
object CommunitySite {
    const val DEFAULT_DOMAIN = "pan1.me"
    val domains = listOf("pan1.me", "123panfx.com")
    fun requireDomain(domain: String): String = domain.also {
        require(it in domains) { "社区域名无效" }
    }
    fun baseUrl(domain: String) = "https://${requireDomain(domain)}"
}

internal fun communitySearchUrl(domain: String, keyword: String): String {
    require(keyword.isNotBlank()) { "请输入搜索关键词" }
    val encoded = URLEncoder.encode(keyword, Charsets.UTF_8.name()).replace("+", "%20")
    return "${CommunitySite.baseUrl(domain)}/?search-$encoded-1.htm"
}

data class CommunityCredentials(val sid: String, val token: String) {
    val cookieHeader: String get() = "bbs_sid=$sid; bbs_token=$token"
    val isValid: Boolean get() = sid.isNotBlank() && token.isNotBlank()

    override fun toString(): String = "CommunityCredentials(sid=<redacted>, token=<redacted>)"
}

internal fun communitySiteDomainForHost(host: String): String? {
    val normalized = host.lowercase(Locale.ROOT)
    return CommunitySite.domains.firstOrNull { normalized == it || normalized == "www.$it" }
}

/**
 * Session cookies belong to the selected domain (and its www subdomain) only:
 * they are kept across same-site redirects and dropped when crossing to the mirror host.
 */
internal fun shouldAttachCommunityCredentials(domain: String, host: String): Boolean {
    val targetDomain = communitySiteDomainForHost(host) ?: return false
    return targetDomain.equals(domain, ignoreCase = true)
}

internal fun isAllowedCommunityWebViewUrl(url: String?): Boolean {
    val parsed = url?.toHttpUrlOrNull() ?: return false
    val host = parsed.host.lowercase(Locale.ROOT)
    return parsed.scheme == "https" && parsed.port == 443 &&
        (host in CommunitySite.domains || CommunitySite.domains.any { host == "www.$it" }) &&
        parsed.username.isEmpty() && parsed.password.isEmpty()
}

internal fun communityWebViewAllowedOriginRules(): Set<String> = CommunitySite.domains
    .flatMap { listOf("https://$it", "https://www.$it") }
    .toSet()

internal fun shouldBlockCommunityWebViewNavigation(isMainFrame: Boolean, url: String?): Boolean =
    isMainFrame && !isAllowedCommunityWebViewUrl(url)

/**
 * Only a login page/redirect on the selected domain itself proves the stored
 * session expired. A mirror host asking for login must not clear it.
 */
internal fun isCommunitySessionExpiredTarget(domain: String, host: String, url: String): Boolean =
    shouldAttachCommunityCredentials(domain, host) &&
        url.contains("user-login.htm", ignoreCase = true)

internal fun isCommunityLoginPage(html: String): Boolean {
    val document = Jsoup.parse(html)
    return document.select("form#form, form[name=user-login]").isNotEmpty() ||
        document.select("a[href], form[action]").any { element ->
            element.attr("href").contains("user-login.htm", ignoreCase = true) ||
                element.attr("action").contains("user-login.htm", ignoreCase = true)
        }
}

data class CommunityPost(
    val id: String,
    val title: String,
    val tags: List<String>,
    val author: String,
    val publishedAt: String,
    val comments: String?,
    val likes: String?,
)

data class CommunityThread(
    val id: String,
    val title: String,
    val body: String,
    val locked: Boolean,
    val shareLink: String?,
)

open class CommunityLoginRequiredException(message: String = "社区登录已失效，请重新登录") : Exception(message)
class CommunityAuthException(message: String = "社区登录已失效，请重新登录") : CommunityLoginRequiredException(message)
class CommunityThreadCreateException(
    message: String,
    val outcome: CommunityThreadCreateOutcome = CommunityThreadCreateOutcome.UNCONFIRMED,
) : Exception(message)
/** A mirror redirect is blocked without treating the original domain's saved session as expired. */
class CommunityMirrorRedirectException(message: String = "社区跳转到了另一个镜像，已停止请求；原域名登录状态已保留") : Exception(message)
internal enum class CommunityRedirectPolicy { SAME_HOST, CROSS_MIRROR, DISALLOWED }

/** Cookies may follow redirects only while the HTTPS host remains exactly the requested host. */
internal fun communityRedirectPolicy(currentUrl: HttpUrl, target: HttpUrl?): CommunityRedirectPolicy {
    if (target == null || currentUrl.scheme != "https" || target.scheme != "https") {
        return CommunityRedirectPolicy.DISALLOWED
    }
    val currentDomain = communitySiteDomainForHost(currentUrl.host)
    val targetDomain = communitySiteDomainForHost(target.host)
    if (currentDomain == null || targetDomain == null ||
        target.username.isNotEmpty() || target.password.isNotEmpty()
    ) {
        return CommunityRedirectPolicy.DISALLOWED
    }
    if (currentDomain != targetDomain) return CommunityRedirectPolicy.CROSS_MIRROR
    return if (currentUrl.port == target.port) CommunityRedirectPolicy.SAME_HOST else CommunityRedirectPolicy.DISALLOWED
}

internal fun requireCommunitySameHostRedirect(currentUrl: HttpUrl, target: HttpUrl?): HttpUrl = when (
    communityRedirectPolicy(currentUrl, target)
) {
    CommunityRedirectPolicy.SAME_HOST -> checkNotNull(target)
    CommunityRedirectPolicy.CROSS_MIRROR -> throw CommunityMirrorRedirectException()
    CommunityRedirectPolicy.DISALLOWED -> throw ApiException("社区请求重定向到非白名单地址，已拦截")
}
enum class ReplyOutcome { SUCCESS, LOGIN_REQUIRED, REJECTED, UNCONFIRMED }
class CommunityReplyException(
    message: String,
    val outcome: ReplyOutcome = ReplyOutcome.UNCONFIRMED,
) : Exception(message)

/** HTML parsing stays pure and is tested against fixed markup, not a logged-in account. */
internal fun parseCommunitySearchHtml(html: String): List<CommunityPost> {
    val document = Jsoup.parse(html)
    return document.select("li.media.thread[data-tid]").mapNotNull { row ->
        val id = row.attr("data-tid").trim()
        if (id.isEmpty()) return@mapNotNull null
        val title = row.selectFirst("a[href=\"?thread-$id.htm\"]")
            ?: row.selectFirst("a[href*=\"thread-$id.htm\"]")
        val tags = row.select("a[href*=\"tagids=\"]").map { it.text().trim() }.filter { it.isNotEmpty() }.distinct()
        val author = (row.selectFirst(".username, .user-name, [data-username]") ?: row.selectFirst("a[href*=user-]"))
            ?.let { it.attr("data-username").ifBlank { it.text() }.trim() }.orEmpty()
        val published = row.selectFirst("time[datetime], time, .date, .time, [data-time]")?.let {
            it.attr("datetime").ifBlank { it.attr("data-time") }.ifBlank { it.attr("title") }.ifBlank { it.text() }.trim()
        }.orEmpty()
        CommunityPost(
            id = id,
            title = title?.text()?.trim().orEmpty(),
            tags = tags,
            author = author,
            publishedAt = published,
            comments = findMetric(row, listOf("评论", "回复"), listOf("a[href*=\"#comments\"]", ".comments", ".replies", ".thread-reply", "[data-comments]")),
            likes = findMetric(row, listOf("点赞", "喜欢", "赞"), listOf(".likes", ".like-count", ".thread-like", "[data-likes]", "[class*=\"thumbs-up\"]")),
        )
    }.distinctBy { it.id }
}

private fun findMetric(row: org.jsoup.nodes.Element, labels: List<String>, selectors: List<String>): String? {
    selectors.forEach { selector ->
        row.selectFirst(selector)?.let { element ->
            val value = element.attr("data-comments").ifBlank { element.attr("data-likes") }
                .ifBlank { Regex("\\d+").find(element.text().ifBlank { element.parent()?.text().orEmpty() })?.value.orEmpty() }
            if (value.isNotBlank()) return value
        }
    }
    val candidates = row.select("small, .small, .text-muted, .badge, span, a")
    for (element in candidates) {
        val text = element.text().trim()
        if (labels.any { text.contains(it) }) {
            Regex("\\d+").find(text)?.value?.let { return it }
            val next = element.nextElementSibling()?.text().orEmpty()
            Regex("\\d+").find(next)?.value?.let { return it }
        }
    }
    return null
}

internal fun parseCommunityThreadHtml(html: String, tid: String, baseUri: String = ""): CommunityThread {
    val document = Jsoup.parse(html, baseUri)
    val title = document.selectFirst("h1")?.text()?.trim().orEmpty()
    val message = document.selectFirst("div.message[isfirst=1]")
        ?: throw ApiException("帖子正文未找到")
    val body = message.text().trim()
    val shareAnchors = message.select("a[href]").filter { anchor ->
        parseSharedLinkForProvider(anchor.attr("abs:href"), CloudProvider.CLOUD123) != null ||
            parseSharedLinkForProvider(anchor.attr("href"), CloudProvider.CLOUD123) != null
    }
    val visible = if (shareAnchors.isNotEmpty()) {
        val anchorPositions = mutableListOf<Pair<Int, Int>>()
        var searchFrom = 0
        shareAnchors.forEach { anchor ->
            val label = anchor.text().ifBlank { anchor.parent()?.text().orEmpty() }
            val position = body.indexOf(label, searchFrom).takeIf { label.isNotBlank() && it >= 0 }
            if (position != null) {
                anchorPositions += position to label.length
                searchFrom = position + label.length
            } else {
                anchorPositions += -1 to 0
            }
        }
        shareAnchors.withIndex().firstNotNullOfOrNull { (index, anchor) ->
            val (position, labelLength) = anchorPositions[index]
            val previousEnd = anchorPositions.take(index).lastOrNull { it.first >= 0 }
                ?.let { it.first + it.second }
            val nextStart = anchorPositions.drop(index + 1).firstOrNull { it.first >= 0 }?.first
            val nearby = if (position >= 0) {
                body.substring(
                    maxOf((position - 100).coerceAtLeast(0), previousEnd ?: 0),
                    minOf(nextStart ?: (position + labelLength + 100), body.length),
                )
            } else ""
            extractCommunityShare("${anchor.attr("abs:href")}\n${anchor.attr("href")}\n$nearby")
        }
    } else {
        extractCommunityShare(body)
    }
    val locked = visible == null && body.contains("您好，本帖含有特定内容，请回复后再查看")
    return CommunityThread(tid, title, body, locked, visible)
}

private fun extractCommunityShare(text: String): String? {
    val url = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)
        .findAll(text)
        .firstOrNull { parseSharedLinkForProvider(it.value, CloudProvider.CLOUD123) != null }
    val context = url?.let {
        text.substring(
            (it.range.first - 100).coerceAtLeast(0),
            (it.range.last + 1 + 100).coerceAtMost(text.length),
        )
    } ?: text
    val parsed = parseSharedLinkForProvider(context, CloudProvider.CLOUD123) ?: return null
    val canonicalUrl = "https://www.123pan.com/s/${parsed.shareKey}"
    return if (parsed.sharePwd.isEmpty()) canonicalUrl else "$canonicalUrl?pwd=${parsed.sharePwd}"
}

/** Exact forum reply fields; kept separate so the form contract has a unit test. */
internal fun communityReplyForm(message: String = "感谢分享"): Map<String, String> = linkedMapOf(
    "doctype" to "1",
    "return_html" to "1",
    "quotepid" to "0",
    "message" to message,
    "quick_reply_message" to "0",
)

/** Forum HTML API. POSTs use a client with automatic connection retries disabled. */
object CommunityApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val communityClient by lazy {
        Http.client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }
    private val writeClient by lazy { communityClient }
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36"

    suspend fun search(domain: String, keyword: String, credentials: CommunityCredentials? = null): List<CommunityPost> {
        require(keyword.isNotBlank()) { "请输入搜索关键词" }
        val url = communitySearchUrl(domain, keyword)
        val html = requestHtml(url, domain, credentials)
        return parseCommunitySearchHtml(html).take(50)
    }

    suspend fun thread(domain: String, tid: String, credentials: CommunityCredentials? = null): CommunityThread {
        require(tid.matches(Regex("[0-9]{1,20}"))) { "帖子 ID 无效" }
        val html = requestHtml("${CommunitySite.baseUrl(domain)}/?thread-$tid.htm", domain, credentials)
        return parseCommunityThreadHtml(html, tid, CommunitySite.baseUrl(domain))
    }

    suspend fun isLoggedIn(domain: String, credentials: CommunityCredentials): Boolean {
        if (!credentials.isValid) return false
        val url = "${CommunitySite.baseUrl(domain)}/?my.htm"
        val result = requestHtmlWithFinalUrl(url, domain, credentials)
        val finalHost = runCatching { result.second.toHttpUrl().host }.getOrDefault("")
        if (!shouldAttachCommunityCredentials(domain, finalHost)) {
            // Redirected to the mirror host without our cookies: login state is
            // unconfirmed, not expired; callers must keep the stored session.
            throw ApiException("社区请求跳转到镜像站，无法确认登录状态，原登录状态已保留")
        }
        return result.first.contains("?user-logout.htm") && !result.second.contains("?user-login.htm")
    }

    suspend fun createThread(
        domain: String,
        credentials: CommunityCredentials,
        fid: Int,
        subject: String,
        messageHtml: String,
        tagIds: List<Int>,
    ): String {
        CommunitySite.requireDomain(domain)
        if (!credentials.isValid) throw CommunityAuthException()
        require(fid in setOf(48, 2, 37)) { "版块 ID 无效" }
        require(subject.isNotBlank()) { "请输入帖子标题" }
        require(messageHtml.isNotBlank()) { "请输入帖子正文" }
        require(tagIds.all { it > 0 }) { "标签 ID 无效" }
        val form = FormBody.Builder(Charsets.UTF_8).apply {
            communityThreadCreateForm(fid, subject, messageHtml, tagIds).forEach { (key, value) -> add(key, value) }
        }.build()
        val builder = Request.Builder()
            .url("${CommunitySite.baseUrl(domain)}/thread-create.htm")
            .header("User-Agent", USER_AGENT)
            .header("Referer", "${CommunitySite.baseUrl(domain)}/thread-create-$fid.htm")
            .header("Cookie", credentials.cookieHeader)
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form)
        try {
            return withContext(Dispatchers.IO) {
                val reservation = CommunitySessionStore.reserveThreadCreateWithRollback()
                    ?: throw CommunityThreadCreateException("发帖节流记录保存失败，已取消请求")
                if (reservation.waitMillis > 0L) {
                    throw CommunityThreadCreateException(
                        "发帖间隔限制，请在 ${(reservation.waitMillis + 999L) / 1000L} 秒后重试",
                        CommunityThreadCreateOutcome.REJECTED,
                    )
                }
                try {
                    delay(Random.nextLong(1_500L, 3_501L))
                } catch (cancel: CancellationException) {
                    CommunitySessionStore.rollbackThreadCreate(reservation.reservedAt, reservation.previousAt)
                    throw cancel
                }
                CancellableHttp.use(writeClient.newCall(builder.build())) { res, job ->
                    val location = res.header("Location")
                    val body = res.body?.byteStream()?.use { input ->
                        com.cloud123.app.data.BoundedInput.read(input, 1024 * 1024) { job.ensureActive() }
                            .toString(Charsets.UTF_8)
                    }.orEmpty()
                    val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                    val code = (obj?.get("code") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                    val message = (obj?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    when (classifyCommunityThreadCreateResponse(res.code, location, code, message, body, domain)) {
                        CommunityThreadCreateOutcome.SUCCESS -> message.ifBlank { "发帖成功" }
                        CommunityThreadCreateOutcome.AUTH_REQUIRED -> {
                            CommunitySessionStore.rollbackThreadCreate(reservation.reservedAt, reservation.previousAt)
                            throw CommunityAuthException(
                                message.ifBlank { "社区登录已失效，请重新登录" },
                            )
                        }
                        CommunityThreadCreateOutcome.REJECTED -> {
                            CommunitySessionStore.rollbackThreadCreate(reservation.reservedAt, reservation.previousAt)
                            throw CommunityThreadCreateException(
                                message.ifBlank { "社区发帖失败（HTTP ${res.code}${code?.let { ", $it" }.orEmpty()}）" },
                                CommunityThreadCreateOutcome.REJECTED,
                            )
                        }
                        CommunityThreadCreateOutcome.UNCONFIRMED -> throw CommunityThreadCreateException(
                            "发帖结果无法确认，请检查社区是否已发布；为避免重复发帖，未自动重试",
                        )
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (problem: CommunityLoginRequiredException) {
            throw problem
        } catch (problem: CommunityThreadCreateException) {
            throw problem
        } catch (problem: Exception) {
            throw CommunityThreadCreateException(
                "发帖结果无法确认，请检查社区是否已发布；为避免重复发帖，未自动重试：${problem.message.orEmpty()}",
            )
        }
    }

    internal suspend fun createThreadFromMetadata(
        domain: String,
        credentials: CommunityCredentials,
        metadata: CommunityPostMetadata,
        videoInfo: CommunityVideoInfo,
        mediaType: CommunityMediaType,
        fixedTagIds: List<Int> = emptyList(),
    ): String {
        val draft = communityBuildThreadDraft(metadata, videoInfo, mediaType, fixedTagIds)
        return createThread(
            domain = domain,
            credentials = credentials,
            fid = mediaType.fid,
            subject = draft.subject,
            messageHtml = draft.messageHtml,
            tagIds = draft.tagIds,
        )
    }

    suspend fun reply(domain: String, tid: String, credentials: CommunityCredentials, message: String = "感谢分享") {
        require(tid.matches(Regex("[0-9]{1,20}"))) { "帖子 ID 无效" }
        if (!credentials.isValid) throw CommunityLoginRequiredException()
        val encodedBody = FormBody.Builder(Charsets.UTF_8).apply {
            communityReplyForm(message).forEach { (key, value) -> add(key, value) }
        }.build()
        val builder = Request.Builder()
            .url("${CommunitySite.baseUrl(domain)}/?post-create-$tid-1.htm")
            .header("User-Agent", USER_AGENT)
            .header("Referer", "${CommunitySite.baseUrl(domain)}/?thread-$tid.htm")
            .header("Cookie", credentials.cookieHeader)
            .header("X-Requested-With", "XMLHttpRequest")
            .post(encodedBody)
        withContext(Dispatchers.IO) {
            CancellableHttp.use(writeClient.newCall(builder.build())) { res, job ->
                val redirectLocation = res.header("Location")
                if (res.isRedirect) {
                    val location = res.header("Location")?.let { res.request.url.resolve(it) }
                    // Redirected to the login page: the reply was not posted, so
                    // this is a definite login failure and the reservation is released.
                    if (location != null && isCommunitySessionExpiredTarget(domain, location.host, location.toString())) {
                        throw CommunityLoginRequiredException()
                    }
                    throw CommunityReplyException("回复结果无法确认")
                }
                if (!res.isSuccessful) {
                    val outcome = classifyCommunityReplyResponse(res.code, redirectLocation, "", null, "")
                    if (outcome == ReplyOutcome.LOGIN_REQUIRED) throw CommunityLoginRequiredException()
                    throw CommunityReplyException("回复请求失败：HTTP ${res.code}", outcome)
                }
                val text = res.body?.byteStream()?.use { input ->
                    com.cloud123.app.data.BoundedInput.read(input, 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8)
                }.orEmpty()
                val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                val code = (obj?.get("code") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                val messageText = (obj?.get("message") as? JsonPrimitive)?.contentOrNull.orEmpty()
                when (classifyCommunityReplyResponse(res.code, redirectLocation, text, code, messageText)) {
                    ReplyOutcome.SUCCESS -> Unit
                    ReplyOutcome.LOGIN_REQUIRED -> throw CommunityLoginRequiredException(messageText.ifBlank { "社区登录已失效，请重新登录" })
                    ReplyOutcome.REJECTED -> throw CommunityReplyException(messageText.ifBlank { "社区回复失败（$code）" }, ReplyOutcome.REJECTED)
                    ReplyOutcome.UNCONFIRMED -> throw CommunityReplyException("回复结果无法确认")
                }
            }
        }
    }

    /** One POST maximum per post, persisted before sending; uncertain results are resolved by GET. */
    suspend fun transferLink(
        domain: String,
        tid: String,
        credentials: CommunityCredentials?,
        onProgress: (String) -> Unit = {},
    ): String {
        onProgress("获取链接中")
        var post = thread(domain, tid, credentials)
        post.shareLink?.let { return it }
        if (!post.locked) throw ApiException("帖子正文中没有找到 123 云盘分享链接")
        val session = credentials?.takeIf { it.isValid } ?: throw CommunityLoginRequiredException("隐藏链接需要先登录社区")
        if (!isLoggedIn(domain, session)) throw CommunityLoginRequiredException()
        val reservation = CommunitySessionStore.reserveReplyAttempt(domain, tid)
        if (reservation == null) throw CommunityReplyException("回复节流记录保存失败，已取消自动回复")
        if (reservation == -1L) {
            throw CommunityReplyException("该帖子已尝试自动回复；为避免重复发帖，本次不会再次回复")
        }
        if (reservation == -2L) {
            throw CommunityReplyException("已达到滚动 24 小时内自动回复上限（20 次）；请稍后再试")
        }
        if (reservation == -3L) {
            throw CommunityReplyException("自动回复历史记录已达上限（10000 帖），已取消自动回复")
        }
        if (reservation > 0L) throw CommunityReplyException("社区回复间隔限制，请在 ${((reservation + 999) / 1000)} 秒后重试")
        onProgress("回复解锁中")
        try {
            reply(domain, tid, session)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (failure is CommunityLoginRequiredException ||
                (failure is CommunityReplyException && failure.outcome == ReplyOutcome.REJECTED)
            ) {
                if (!CommunitySessionStore.releaseReplyAttempt(domain, tid)) {
                    throw CommunityReplyException("回复已确定失败，但本地回复标记回滚失败。为避免重复发帖，仍保留已尝试状态", ReplyOutcome.UNCONFIRMED)
                }
                throw failure
            }
            // Transport/parse/HTTP uncertainty: a safe GET may show that the first POST succeeded.
            onProgress("提取链接中")
            post = try { thread(domain, tid, session) } catch (checkFailure: Exception) {
                if (checkFailure is CancellationException) throw checkFailure
                throw CommunityReplyException("回复结果无法确认；为避免重复发帖已停止：${failure.message.orEmpty()}")
            }
            post.shareLink?.let { return it }
            throw CommunityReplyException("回复结果无法确认，帖子仍未显示链接；未重试回复")
        }
        onProgress("提取链接中")
        post = thread(domain, tid, session)
        return post.shareLink ?: throw CommunityReplyException("回复后仍未找到分享链接，已停止且不会重复回复")
    }

    private suspend fun requestHtml(url: String, domain: String, credentials: CommunityCredentials?): String =
        requestHtmlWithFinalUrl(url, domain, credentials).first

    private data class CommunityHtmlResponse(val body: String, val finalUrl: String)
    private data class CommunityRedirectResponse(val url: HttpUrl)

    private suspend fun requestHtmlWithFinalUrl(
        url: String,
        domain: String,
        credentials: CommunityCredentials?,
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        var currentUrl = url
        val currentCredentials = credentials
        for (redirectCount in 0..MAX_COMMUNITY_REDIRECTS) {
            val result: Any = CancellableHttp.use(
                communityClient.newCall(
                    Request.Builder().url(currentUrl.toHttpUrl()).header("User-Agent", USER_AGENT)
                        .header("Referer", "${CommunitySite.baseUrl(domain)}/")
                        // Cookies are attached only to the original request. A redirect may cross to the
                        // mirror host, so never carry a manually supplied session cookie across hops.
                        .apply {
                            currentCredentials?.takeIf { it.isValid }?.let { header("Cookie", it.cookieHeader) }
                        }
                        .build(),
                ),
            ) { response, job ->
                if (response.isRedirect) {
                    val location = response.header("Location")?.let { response.request.url.resolve(it) }
                    val sameHostLocation = try {
                        requireCommunitySameHostRedirect(response.request.url, location)
                    } catch (error: CommunityMirrorRedirectException) {
                        throw error
                    } catch (error: ApiException) {
                        throw ApiException(error.message.orEmpty(), response.code)
                    }
                    if (sameHostLocation.toString().contains("user-login.htm", ignoreCase = true)) {
                        throw CommunityLoginRequiredException()
                    }
                    CommunityRedirectResponse(sameHostLocation)
                } else {
                    if (!response.isSuccessful) throw ApiException("社区请求失败：HTTP ${response.code}", response.code)
                    val html = response.body?.byteStream()?.use { input ->
                        com.cloud123.app.data.BoundedInput.read(input, 8L * 1024 * 1024) { job.ensureActive() }
                            .toString(Charsets.UTF_8)
                    }.orEmpty()
                    val finalUrl = response.request.url
                    if (finalUrl.scheme != "https" ||
                        communitySiteDomainForHost(finalUrl.host) == null
                    ) {
                        throw ApiException("社区请求最终域名不在白名单内，已拦截")
                    }
                    if (!shouldAttachCommunityCredentials(domain, finalUrl.host)) {
                        throw CommunityMirrorRedirectException()
                    }
                    if (finalUrl.toString().contains("user-login.htm", ignoreCase = true) ||
                        html.contains("name=\"user-login\"", ignoreCase = true)
                    ) throw CommunityLoginRequiredException()
                    CommunityHtmlResponse(html, finalUrl.toString().lowercase(Locale.ROOT))
                }
            }
            when (result) {
                is CommunityHtmlResponse -> return@withContext result.body to result.finalUrl
                is CommunityRedirectResponse -> {
                    if (redirectCount == MAX_COMMUNITY_REDIRECTS) {
                        throw ApiException("社区请求重定向次数过多")
                    }
                    currentUrl = result.url.toString()
                    // The redirect policy only permits same-host hops, so credentials stay scoped
                    // to their original host and remain available for the next request on it.
                }
            }
        }
        throw ApiException("社区请求重定向次数过多")
    }

    private const val MAX_COMMUNITY_REDIRECTS = 5
}
