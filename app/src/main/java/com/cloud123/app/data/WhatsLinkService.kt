package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSourcePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class WhatsLinkScreenshot(
    val timeSec: Double = 0.0,
    val url: String,
)

data class WhatsLinkPreview(
    val name: String,
    val type: String,
    val fileType: String,
    val sizeBytes: Long,
    val fileCount: Int,
    val screenshots: List<WhatsLinkScreenshot>,
)

/**
 * WhatsLink 磁力内容预览客户端：
 * - 通用接口：`GET {baseUrl}/api/v1/link?url={magnet}`（默认 `https://whatslink.info`，可在站源设置中自定义）；
 * - 返回资源名称、总大小、文件数与截图列表，内存缓存最近 60 条结果以避免重复请求。
 */
object WhatsLinkService {
    private const val MAX_RESPONSE_BYTES = 1L * 1024 * 1024
    private const val MAX_CACHE_ENTRIES = 60
    private val cacheLock = Any()
    private val memoryCache = object : LinkedHashMap<String, WhatsLinkPreview>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WhatsLinkPreview>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    suspend fun fetchPreview(
        magnet: String,
        baseUrl: String = ResourceSourcePrefs.loadWhatsLinkBaseUrl(),
        client: OkHttpClient = ExtDirectHttpClient.instance,
        forceRefresh: Boolean = false,
    ): WhatsLinkPreview = withContext(Dispatchers.IO) {
        val cleanMagnet = magnet.trim()
        require(cleanMagnet.startsWith("magnet:", ignoreCase = true)) { "仅支持预览磁力链接" }
        val cleanBase = baseUrl.trim().trimEnd('/')
        val scheme = runCatching { URI(cleanBase).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        require(scheme == "http" || scheme == "https") { "WhatsLink 接口地址仅支持 http:// 或 https://" }

        val cacheKey = buildCacheKey(cleanBase, cleanMagnet)
        if (!forceRefresh) {
            synchronized(cacheLock) { memoryCache[cacheKey] }?.let { return@withContext it }
        }

        val encoded = URLEncoder.encode(cleanMagnet, Charsets.UTF_8.name())
        val requestUrl = "$cleanBase/api/v1/link?url=$encoded"
        val req = Request.Builder()
            .url(requestUrl)
            .header("Accept", "application/json")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            )
            .build()

        val preview = CancellableHttp.use(client.newCall(req)) { res, job ->
            val body = res.body?.byteStream()?.use { input ->
                try {
                    BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }
                        .toString(Charsets.UTF_8)
                } catch (_: IllegalArgumentException) {
                    error("预览响应过大")
                }
            }.orEmpty()
            if (ResourceSearchService.isAntiBotResponse(res.code, body)) {
                error("预览服务需要验证，请稍后重试或更换接口地址")
            }
            if (res.code == 429) {
                error("预览请求过于频繁，请稍后重试")
            }
            if (!res.isSuccessful) {
                error("预览失败（HTTP ${res.code}）")
            }
            parsePreviewJson(body)
        }
        synchronized(cacheLock) {
            memoryCache[cacheKey] = preview
        }
        preview
    }

    internal fun parsePreviewJson(json: String): WhatsLinkPreview {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            error("预览服务返回了非 JSON 内容")
        }
        val err = root.optString("error").trim()
        if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
            error(err)
        }
        val name = root.optString("name").trim().takeUnless { it.equals("null", true) }.orEmpty()
        val type = root.optString("type").trim().takeUnless { it.equals("null", true) }.orEmpty()
        val fileType = root.optString("file_type").trim().takeUnless { it.equals("null", true) }.orEmpty()
        val sizeBytes = root.optLong("size", 0L).coerceAtLeast(0L)
        val fileCount = root.optInt("count", 0).coerceAtLeast(0)
        val arr = root.optJSONArray("screenshots")
        val shots = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val shotUrl = item.optString("screenshot").trim()
                    if (!shotUrl.startsWith("http://", true) && !shotUrl.startsWith("https://", true)) continue
                    val timeSec = item.optDouble("time", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                    add(WhatsLinkScreenshot(timeSec = timeSec, url = shotUrl))
                }
            }
        }
        if (name.isEmpty() && sizeBytes == 0L && fileCount == 0 && shots.isEmpty()) {
            error("暂未收录该磁力的内容预览")
        }
        return WhatsLinkPreview(
            name = name,
            type = type,
            fileType = fileType,
            sizeBytes = sizeBytes,
            fileCount = fileCount,
            screenshots = shots,
        )
    }

    private fun buildCacheKey(baseUrl: String, magnet: String): String {
        val hash = ResourceSearchService.extractInfoHash(magnet)
        return "${baseUrl.lowercase(Locale.ROOT)}|${hash ?: magnet.lowercase(Locale.ROOT)}"
    }

    internal fun clearCacheForTest() {
        synchronized(cacheLock) { memoryCache.clear() }
    }
}
