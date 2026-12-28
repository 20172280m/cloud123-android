package com.cloud123.app.data

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cloud123.app.core.Http
import okhttp3.Interceptor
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

    /** 将 [rawUrl] 的 origin（scheme://host[:port]）替换为用户自填的 [mirrorPrefix]，保留路径与查询参数。 */
    fun rewriteWithMirrorPrefix(rawUrl: String, mirrorPrefix: String): String {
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

        val path = rawUri.rawPath.orEmpty().let { if (it.startsWith("/")) it else "/$it" }
        val query = rawUri.rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
        val fragment = rawUri.rawFragment?.takeIf { it.isNotEmpty() }?.let { "#$it" }.orEmpty()
        return "$cleanPrefix$path$query$fragment"
    }

    val singleByteXorInterceptor = Interceptor { chain ->
        val incoming = chain.request()
        val shouldDecode = incoming.header(HEADER_XOR_DECODE) == "1"
        val fallbackUrl = incoming.header(HEADER_FALLBACK_URL)?.trim().orEmpty()
        val outgoing = incoming.newBuilder()
            .removeHeader(HEADER_XOR_DECODE)
            .removeHeader(HEADER_FALLBACK_URL)
            .build()
        var response = try {
            chain.proceed(outgoing)
        } catch (err: Exception) {
            if (fallbackUrl.isNotEmpty() && fallbackUrl != outgoing.url.toString()) {
                return@Interceptor proceedFallback(chain, outgoing, fallbackUrl, shouldDecode)
            }
            throw err
        }
        if (!response.isSuccessful) {
            if (fallbackUrl.isNotEmpty() && fallbackUrl != outgoing.url.toString()) {
                response.close()
                return@Interceptor proceedFallback(chain, outgoing, fallbackUrl, shouldDecode)
            }
            return@Interceptor response
        }
        val body = response.body ?: return@Interceptor response
        val declaredLen = body.contentLength()
        if (declaredLen > MAX_DECODE_BYTES) return@Interceptor response

        val rawBytes = body.bytes()
        if (isStandardImage(rawBytes)) {
            val contentType = body.contentType() ?: detectMimeType(rawBytes).toMediaType()
            return@Interceptor response.newBuilder()
                .body(rawBytes.toResponseBody(contentType))
                .build()
        }
        if (shouldDecode) {
            val decoded = decodeSingleByteXor(rawBytes)
            if (decoded != null) {
                val mime = detectMimeType(decoded)
                return@Interceptor response.newBuilder()
                    .removeHeader("Content-Length")
                    .header("Content-Type", mime)
                    .body(decoded.toResponseBody(mime.toMediaType()))
                    .build()
            }
        }
        if (fallbackUrl.isNotEmpty() && fallbackUrl != outgoing.url.toString()) {
            response.close()
            return@Interceptor proceedFallback(chain, outgoing, fallbackUrl, shouldDecode)
        }
        val origType = body.contentType()
        response.newBuilder()
            .body(rawBytes.toResponseBody(origType))
            .build()
    }

    private fun proceedFallback(
        chain: Interceptor.Chain,
        originalRequest: okhttp3.Request,
        fallbackUrl: String,
        shouldDecode: Boolean,
    ): okhttp3.Response {
        val fbReq = originalRequest.newBuilder().url(fallbackUrl).build()
        val fbRes = chain.proceed(fbReq)
        if (!shouldDecode || !fbRes.isSuccessful) return fbRes
        val body = fbRes.body ?: return fbRes
        if (body.contentLength() > MAX_DECODE_BYTES) return fbRes
        val raw = body.bytes()
        if (isStandardImage(raw)) {
            return fbRes.newBuilder()
                .body(raw.toResponseBody(body.contentType() ?: detectMimeType(raw).toMediaType()))
                .build()
        }
        val decoded = decodeSingleByteXor(raw) ?: return fbRes.newBuilder()
            .body(raw.toResponseBody(body.contentType()))
            .build()
        val mime = detectMimeType(decoded)
        return fbRes.newBuilder()
            .removeHeader("Content-Length")
            .header("Content-Type", mime)
            .body(decoded.toResponseBody(mime.toMediaType()))
            .build()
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
