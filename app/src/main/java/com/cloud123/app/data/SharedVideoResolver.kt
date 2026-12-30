package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.Http
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** 临时地址只用于本次选集，不写缓存或日志。 */
class SharedVideo(
    val url: String,
    val mimeType: String?,
    val headers: Map<String, String>,
)

/** 只携带本地生成的提示，播放器可安全显示。 */
internal class SharedVideoError(message: String, val status: Int = 0) : Exception(message)

internal fun sharedFailureReason(error: Throwable): String = when (error) {
    is SharedVideoError -> error.message.orEmpty()
    is ApiException -> when (error.code) {
        0 -> "接口返回异常"
        5112, 11022 -> "分享方提取流量不足（${error.code}）"
        else -> "接口错误码 ${error.code}"
    }
    is AuthExpiredException -> "云盘登录已失效"
    is SocketTimeoutException -> "连接超时"
    is UnknownHostException -> "域名解析失败"
    is SSLException -> "HTTPS 连接失败"
    is java.io.IOException -> "网络读取失败"
    else -> "请求失败"
}

private fun sharedVideoHeaders(): Map<String, String> = mapOf(
    "User-Agent" to DeviceIdentity.headers().getValue("user-agent"),
    "Referer" to "https://www.123pan.com/",
    "Accept" to "*/*",
    "Accept-Encoding" to "identity",
)

/** Media3 已生成定位请求的 Range。只为要求分段的节点补起播头，不能覆盖拖动进度后的偏移。 */
internal fun sharedPlaybackHttp(http: OkHttpClient, headers: Map<String, String>): OkHttpClient =
    http.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            val builder = request.newBuilder()
            for ((name, value) in headers) {
                if (name == "Range" && request.header("Range") != null) continue
                builder.header(name, value)
            }
            chain.proceed(builder.build())
        }
        .build()

private const val OPEN_RANGE = "bytes=0-"
private const val MAX_HOPS = 6
private const val MAX_REQUESTS = 12

/** 手动跟随调度，所有节点共用时间、请求次数和去重预算。 */
internal class SharedVideoResolver(
    http: OkHttpClient = Http.client,
    private val headers: Map<String, String> = sharedVideoHeaders(),
) {
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private class Step(val address: SharedAddress, val hop: Int, val range: Boolean)
    private class Probe(val next: List<SharedAddress> = emptyList(), val mimeType: String? = null)

    suspend fun resolve(initial: List<SharedAddress>, expectedSize: Long): SharedVideo = withTimeoutOrNull(20_000) {
        val pending = ArrayDeque(initial.map { Step(it, 0, false) })
        val visited = hashSetOf<Pair<HttpUrl, Boolean>>()
        var failure = "分享未返回可用的视频节点"
        var attempts = 0
        while (pending.isNotEmpty() && attempts < MAX_REQUESTS) {
            val step = pending.removeFirst()
            val address = step.address
            val url = address.url
            if (step.hop >= MAX_HOPS) {
                failure = "分享播放地址跳转过多"
                continue
            }
            // 包装页有时直接负责调度。内层地址不可用时仍可请求服务端给出的原地址。
            val inner = if (step.hop + 1 < MAX_HOPS) address.unwrapped() else null
            if (inner != null && inner.url != url && (inner.url to step.range) !in visited) {
                pending.addFirst(step)
                pending.addFirst(Step(inner, step.hop + 1, step.range))
                continue
            }
            if (!visited.add(url to step.range)) continue
            val requestHeaders = if (step.range) headers + ("Range" to OPEN_RANGE) else headers
            val request = Request.Builder().url(url).apply {
                requestHeaders.forEach { (key, value) -> header(key, value) }
            }.build()
            attempts++
            val result = try {
                CancellableHttp.use(client.newCall(request)) { response, _ ->
                    inspectResponse(response, expectedSize)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                val stage = if (step.hop == 0) "直链" else "调度第${step.hop}跳"
                val scheme = if (address.upgraded) "HTTP 转 HTTPS" else "HTTPS"
                val mode = if (step.range) "Range 0-" else "普通 GET"
                failure = "$stage · $scheme · $mode · ${sharedFailureReason(error)}"
                if (!step.range && error is SharedVideoError && (error.status == 403 || error.status == 416)) {
                    pending.addFirst(Step(address, step.hop, true))
                }
                continue
            }
            if (result.next.isEmpty()) {
                return@withTimeoutOrNull SharedVideo(url.toString(), result.mimeType, requestHeaders)
            }
            failure = "分享播放地址循环跳转"
            for (next in result.next.asReversed()) pending.addFirst(Step(next, step.hop + 1, step.range))
        }
        throw SharedVideoError("$failure（已请求 $attempts 次）")
    } ?: throw SharedVideoError("视频节点响应超时，请重试")

    private fun inspectResponse(response: Response, expectedSize: Long): Probe {
        val base = response.request.url
        if (response.isRedirect) {
            val next = sharedDownloadAddress(response.header("Location").orEmpty(), base)
                ?: throw SharedVideoError("HTTP ${response.code} 未返回有效地址")
            return Probe(next = listOf(next))
        }
        if (response.code != 200 && response.code != 206) {
            throw SharedVideoError(httpError(response), response.code)
        }
        // 媒体只窥读 8 KiB，只有 JSON 调度响应可能需要继续读取完整节点列表。
        val bytes = response.peekBody(8192).bytes()
        if (bytes.isEmpty()) throw SharedVideoError("响应为空")
        val type = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
        val head = bytes.toString(Charsets.ISO_8859_1)
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        if (text.startsWith("#EXTM3U") && "#EXT-X-" in text) return Probe(mimeType = "application/x-mpegURL")
        val mime = when {
            head.startsWith("\u001aE\u00df\u00a3") -> if ("webm" in head.take(128)) "video/webm" else "video/x-matroska"
            head.startsWith("ftyp", 4) || head.startsWith("moov", 4) || head.startsWith("mdat", 4) -> "video/mp4"
            head.startsWith("RIFF") && head.startsWith("AVI ", 8) -> "video/x-msvideo"
            head.startsWith("FLV") -> "video/x-flv"
            head.startsWith("G") && head.getOrNull(188) == 'G' && head.getOrNull(376) == 'G' -> "video/mp2t"
            text.startsWith("{") -> {
                val json = if (bytes.size < 8192) text else {
                    response.peekBody(128 * 1024L).string().removePrefix("\uFEFF")
                }
                val root = runCatching {
                    BackupValidation.depth(json, 16)
                    Json.parseToJsonElement(json) as? JsonObject
                }.getOrNull() ?: throw SharedVideoError("调度 JSON 无效")
                val next = root.sharedAddresses(base)
                if (next.isEmpty()) {
                    val code = root.stringAny("code", "Code").toIntOrNull()
                    throw SharedVideoError(if (code != null) "调度错误码 $code" else "调度 JSON 缺少地址")
                }
                return Probe(next = next)
            }
            type.startsWith("image/") || head.startsWith("\u0089PNG") || head.startsWith("\u00ff\u00d8\u00ff") ||
                head.startsWith("WEBP", 8) || head.startsWith("GIF8") ->
                throw SharedVideoError("节点返回图片")
            type == "text/html" || text.startsWith("<!doctype html", true) || text.startsWith("<html", true) ->
                throw SharedVideoError("节点返回 HTML 网页")
            text.startsWith("<") || text.startsWith("[") || type.startsWith("text/") ||
                type.contains("xml") || type.contains("json") ||
                head.take(512).all { it in ' '..'~' || it.isWhitespace() } ->
                throw SharedVideoError("节点返回文本")
            else -> null // 其他二进制容器继续由 Media3 探测。
        }
        val size = if (response.code == 206) {
            val range = response.header("Content-Range").orEmpty().trim()
            if (!range.startsWith("bytes 0-", ignoreCase = true)) throw SharedVideoError("节点未返回文件开头")
            range.substringAfter('/').trim().toLongOrNull()
        } else response.body?.contentLength()
        if (size != null && size > 0 && expectedSize > 0 && size != expectedSize) {
            throw SharedVideoError("节点文件大小与所选视频不符")
        }
        return Probe(mimeType = mime)
    }
}

/** 错误正文可能包含临时签名，只匹配已知类型，不显示原文。 */
private fun httpError(response: Response): String {
    val text = runCatching { response.peekBody(2048).string() }.getOrDefault("")
    val reason = when {
        "SignatureDoesNotMatch" in text -> "签名不匹配"
        "RequestExpired" in text || "ExpiredToken" in text -> "签名过期"
        "AccessDenied" in text -> "拒绝访问"
        text.trimStart().startsWith("<") -> "网页或 XML"
        text.trimStart().startsWith("{") -> "JSON"
        else -> ""
    }
    return "HTTP ${response.code}" + if (reason.isBlank()) "" else "（$reason）"
}

/** 先尝试列表和 v2 原文件。调度无法得到视频时，再向分享播放器查询该集的完整播放流。 */
internal suspend fun verifiedSharedVideo(
    ref: SharedLinkRef,
    file: SharedLinkFile,
    refresh: Boolean,
    verify: suspend (List<SharedAddress>, Long) -> SharedVideo,
    playInfo: suspend (Map<String, String>) -> JsonObject?,
    request: suspend (JsonObject) -> JsonObject?,
): SharedVideo = sharedQuery {
    val failures = mutableListOf<String>()
    suspend fun original(forceRefresh: Boolean): SharedVideo? {
        val stage = if (forceRefresh) "原文件" else "列表"
        return try {
            verify(resolveSharedDownloads(ref, file, forceRefresh, request), file.size)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: SharedVideoError) {
            failures += "$stage · ${sharedFailureReason(error)}"
            null
        } catch (error: Exception) {
            // 登录、提取码、流量等业务错误直接返回，不追加请求。
            failures += "分享取链 · ${sharedFailureReason(error)}"
            throw SharedVideoError(failures.joinToString("\n"))
        }
    }
    if (!refresh && sharedDownloadAddress(file.downloadUrl) != null) {
        original(false)?.let { return@sharedQuery it }
    }
    original(true)?.let { return@sharedQuery it }

    // from=1 对应分享播放。提取码只在分享业务 POST 中提交，不能进入播放 URL。
    try {
        val data = playInfo(mapOf(
            "fileId" to file.id,
            "etag" to file.etag,
            "size" to file.size.toString(),
            "from" to "1",
            "shareKey" to ref.shareKey,
        ))
        val streams = data?.sharedPlaybackAddresses().orEmpty()
        if (streams.isEmpty()) throw SharedVideoError("没有可用的播放线路")
        verify(streams, file.size)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        failures += "在线播放 · ${sharedFailureReason(error)}"
        throw SharedVideoError(failures.joinToString("\n"))
    }
}
