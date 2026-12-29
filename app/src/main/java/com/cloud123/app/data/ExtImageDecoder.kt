package com.cloud123.app.data

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cloud123.app.core.Http
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * 扩展片库通用图片处理工具（零硬编码域名或私有常量）：
 * - [rewriteWithMirrorPrefix]：用户自填可选图片图床前缀时，替换原 URL 的 scheme://host 并保留路径与查询参数；
 * - [decodeSingleByteXor]：仅在用户主动开启「自动解码单字节混淆图片」且响应不是标准图片魔数时，
 *   按首字节 XOR 解码并校验解码后确实匹配 JPEG / PNG / GIF / WEBP 魔数；
 * - [singleByteXorInterceptor]：仅对携带内部标记头 [HEADER_XOR_DECODE] 的请求触发，发往远端前会剥离该头。
 */
object ExtImageDecoder {
    const val HEADER_XOR_DECODE = "X-Ext-Xor-Decode"
    const val HEADER_FALLBACK_URL = "X-Ext-Fallback-Url"
    private const val MAX_DECODE_BYTES = 12L * 1024 * 1024

    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val GIF_MAGIC = byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte())
    private val RIFF_MAGIC = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte())
    private val WEBP_MAGIC = byteArrayOf('W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte())

    fun isStandardImage(data: ByteArray): Boolean {
        if (data.size < 4) return false
        if (startsWith(data, JPEG_MAGIC)) return true
        if (data.size >= 8 && startsWith(data, PNG_MAGIC)) return true
        if (startsWith(data, GIF_MAGIC)) return true
        return data.size >= 12 && startsWith(data, RIFF_MAGIC) && matchesAt(data, 8, WEBP_MAGIC)
    }

    fun detectMimeType(data: ByteArray): String = when {
        data.size >= 3 && startsWith(data, JPEG_MAGIC) -> "image/jpeg"
        data.size >= 8 && startsWith(data, PNG_MAGIC) -> "image/png"
        data.size >= 4 && startsWith(data, GIF_MAGIC) -> "image/gif"
        data.size >= 12 && startsWith(data, RIFF_MAGIC) && matchesAt(data, 8, WEBP_MAGIC) -> "image/webp"
        else -> "image/jpeg"
    }

    /**
     * 若 [data] 已经是标准图片，原样返回；
     * 若不是标准图片且长度 > 1，尝试以首字节为单字节密钥做异或解码，
     * 仅当结果通过 [isStandardImage] 魔数校验时返回解码字节，否则返回 null 避免损坏非图片响应。
     */
    fun decodeSingleByteXor(data: ByteArray): ByteArray? {
        if (data.size <= 1) return null
        if (isStandardImage(data)) return data
        val key = data[0].toInt()
        val out = ByteArray(data.size - 1)
        for (i in out.indices) {
            out[i] = (data[i + 1].toInt() xor key).toByte()
        }
        return out.takeIf { isStandardImage(it) }
    }

    /**
     * 将 [rawUrl] 的 origin（scheme://host[:port]）替换为用户自填的 [mirrorPrefix]，
     * 并可按插件声明的 [pathReplacements] 调整路径片段（例如某些图床不提供 /thumbs/，映射为 /small_covers/）。
     * 保留路径其余部分、查询参数与锚点。
     */
    fun rewriteWithMirrorPrefix(
        rawUrl: String,
        mirrorPrefix: String,
        pathReplacements: Map<String, String> = ExtSourcePluginEngine.activeOrNull()?.image?.pathReplacements.orEmpty(),
    ): String {
        val cleanRaw = rawUrl.trim()
        val cleanPrefix = mirrorPrefix.trim().trimEnd('/')
        if (cleanRaw.isEmpty() || cleanPrefix.isEmpty()) return cleanRaw
        val prefixScheme = runCatching { URI(cleanPrefix).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        val prefixHost = runCatching { URI(cleanPrefix).host.orEmpty() }.getOrNull().orEmpty()
        if ((prefixScheme != "http" && prefixScheme != "https") || prefixHost.isBlank()) return cleanRaw
        val rawUri = runCatching { URI(cleanRaw) }.getOrNull() ?: return cleanRaw
        val rawScheme = rawUri.scheme?.lowercase(Locale.ROOT)
        if ((rawScheme != "http" && rawScheme != "https") || rawUri.host.isNullOrBlank()) return cleanRaw
        if (cleanRaw.startsWith(cleanPrefix, ignoreCase = true)) return cleanRaw

        var path = rawUri.rawPath.orEmpty().let { if (it.startsWith("/")) it else "/$it" }
        if (pathReplacements.isNotEmpty()) {
            // 先替换较长 key，避免短前缀抢先匹配
            pathReplacements.entries.sortedByDescending { it.key.length }.forEach { (from, to) ->
                if (from.isNotBlank() && path.startsWith(from)) {
                    path = to + path.removePrefix(from)
                    return@forEach
                }
            }
        }
        val query = rawUri.rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
        val fragment = rawUri.rawFragment?.takeIf { it.isNotEmpty() }?.let { "#$it" }.orEmpty()
        return "$cleanPrefix$path$query$fragment"
    }

    val singleByteXorInterceptor = Interceptor { chain ->
        val incoming = chain.request()
        val shouldDecode = incoming.header(HEADER_XOR_DECODE) == "1"
        val fallbackUrl = incoming.header(HEADER_FALLBACK_URL)?.trim().orEmpty()
        val hasCustomUa = incoming.headers.names().any { it.equals("User-Agent", ignoreCase = true) }
        val outgoingBuilder = incoming.newBuilder()
            .removeHeader(HEADER_XOR_DECODE)
            .removeHeader(HEADER_FALLBACK_URL)
            .removeHeader("If-None-Match")
            .removeHeader("If-Modified-Since")
            .header("Cache-Control", "no-cache")
        if (!hasCustomUa) {
            outgoingBuilder.header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
        }
        val outgoing = outgoingBuilder.build()
        var lastError: Exception? = null
        try {
            val res = chain.proceed(outgoing)
            val prepared = tryBuildImageResponse(res, shouldDecode)
            if (prepared != null) return@Interceptor prepared
            res.close()
            lastError = java.io.IOException("非有效图片响应（HTTP ${res.code}）")
        } catch (cancel: InterruptedException) {
            throw cancel
        } catch (err: Exception) {
            lastError = err
        }
        // 回退源站请求收紧超时，失败快速抛出，避免未解码密文或非 200 响应写入图片磁盘缓存
        if (fallbackUrl.isNotEmpty() && fallbackUrl != outgoing.url.toString()) {
            try {
                val fbClient = OkHttpClient.Builder()
                    .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                val fbReq = Request.Builder().url(fallbackUrl)
                    .apply { outgoing.headers.forEach { (k, v) -> addHeader(k, v) } }
                    .build()
                fbClient.newCall(fbReq).execute().use { fbRes ->
                    val preparedFb = tryBuildImageResponse(fbRes, shouldDecode)
                    if (preparedFb != null) return@Interceptor preparedFb
                }
            } catch (err: Exception) {
                lastError = err
            }
        }
        throw lastError ?: java.io.IOException("图片加载失败")
    }

    private fun tryBuildImageResponse(res: okhttp3.Response, shouldDecode: Boolean): okhttp3.Response? {
        if (!res.isSuccessful) return null
        val body = res.body ?: return null
        val declaredLen = body.contentLength()
        if (declaredLen > MAX_DECODE_BYTES || declaredLen < 0 && shouldDecode.not()) return null
        val rawBytes = try {
            body.bytes()
        } catch (_: Exception) {
            return null
        }
        if (rawBytes.isEmpty() || rawBytes.size > MAX_DECODE_BYTES) return null
        if (isStandardImage(rawBytes)) {
            val ct = detectMimeType(rawBytes).toMediaType()
            return res.newBuilder()
                .header("Content-Type", ct.toString())
                .header("Cache-Control", "public, max-age=86400")
                .removeHeader("Content-Length")
                .removeHeader("expires")
                .removeHeader("Expires")
                .removeHeader("Pragma")
                .body(rawBytes.toResponseBody(ct))
                .build()
        }
        if (shouldDecode) {
            val decoded = decodeSingleByteXor(rawBytes) ?: return null
            val mime = detectMimeType(decoded).toMediaType()
            return res.newBuilder()
                .header("Content-Type", mime.toString())
                .header("Cache-Control", "public, max-age=86400")
                .removeHeader("Content-Length")
                .removeHeader("expires")
                .removeHeader("Expires")
                .removeHeader("Pragma")
                .body(decoded.toResponseBody(mime))
                .build()
        }
        return null
    }

    private fun startsWith(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    private fun matchesAt(data: ByteArray, offset: Int, target: ByteArray): Boolean {
        if (data.size < offset + target.size) return false
        for (i in target.indices) {
            if (data[offset + i] != target[i]) return false
        }
        return true
    }
}

/**
 * 第三方预览图专用图片加载器（例如磁力预览截图）：
 * - 不复用站点业务的连接池与 Cookie，避免被站点域名/封面图床连接拥塞拖慢；
 * - 优先尝试 IPv6 地址（部分网络下目标图床 IPv4 被阻断而 IPv6 直连可用），同时并发尝试其余地址；
 * - 独立的精简拦截器只做标准图片头校正与超时控制，不做 XOR 解码也不重写地址。
 */
object ExtDirectImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val appCtx = context.applicationContext
            val okHttp = OkHttpClient.Builder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .dispatcher(okhttp3.Dispatcher().apply {
                    maxRequests = 24
                    maxRequestsPerHost = 8
                })
                .connectionPool(okhttp3.ConnectionPool(16, 5, java.util.concurrent.TimeUnit.MINUTES))
                .dns(ipv6FirstDns)
                .addInterceptor(directImageHeaderInterceptor)
                .build()
            return ImageLoader.Builder(appCtx)
                .okHttpClient(okHttp)
                .memoryCache {
                    MemoryCache.Builder(appCtx)
                        .maxSizePercent(0.15)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(appCtx.cacheDir, "ext_direct_img_cache"))
                        .maxSizeBytes(96L * 1024 * 1024)
                        .build()
                }
                .build()
                .also { instance = it }
        }
    }

    /** 优先 IPv6，其余 IPv4 紧随其后，降低 IPv4 被墙时的首包阻塞等待。 */
    private val ipv6FirstDns = object : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            return runCatching {
                java.net.InetAddress.getAllByName(hostname).toList().sortedByDescending { it is java.net.Inet6Address }
            }.getOrDefault(emptyList())
        }
    }

    private val directImageHeaderInterceptor = Interceptor { chain ->
        val req = chain.request().newBuilder()
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            .removeHeader("Cookie")
            .build()
        val res = chain.proceed(req)
        if (!res.isSuccessful) return@Interceptor res
        val body = res.body ?: return@Interceptor res
        val bytes = runCatching { body.bytes() }.getOrElse { return@Interceptor res }
        if (bytes.isEmpty() || !ExtImageDecoder.isStandardImage(bytes)) {
            throw java.io.IOException("预览图响应非有效图片（HTTP ${res.code}）")
        }
        val mime = ExtImageDecoder.detectMimeType(bytes).toMediaType()
        res.newBuilder()
            .header("Content-Type", mime.toString())
            .header("Cache-Control", "public, max-age=86400")
            .removeHeader("Content-Length")
            .removeHeader("expires")
            .removeHeader("Expires")
            .body(bytes.toResponseBody(mime))
            .build()
    }
}

/** WhatsLink 等第三方预览接口专用 OkHttp 客户端：独立连接池 + 优先 IPv6，避免业务接口拥塞。 */
object ExtDirectHttpClient {
    val instance: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(16, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 24
                maxRequestsPerHost = 8
            })
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    return runCatching {
                        java.net.InetAddress.getAllByName(hostname).toList()
                            .sortedByDescending { it is java.net.Inet6Address }
                    }.getOrDefault(emptyList())
                }
            })
            .build()
    }
}

/** 扩展片库专用 Coil ImageLoader（共享底层连接池、独立磁盘缓存、不干扰其它网盘图片）。 */
object ExtImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val appCtx = context.applicationContext
            val okHttp = Http.client.newBuilder()
                .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .addInterceptor(ExtImageDecoder.singleByteXorInterceptor)
                .build()
            return ImageLoader.Builder(appCtx)
                .okHttpClient(okHttp)
                .memoryCache {
                    MemoryCache.Builder(appCtx)
                        .maxSizePercent(0.20)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(appCtx.cacheDir, "ext_img_cache"))
                        .maxSizeBytes(128L * 1024 * 1024)
                        .build()
                }
                .build()
                .also { instance = it }
        }
    }
}
