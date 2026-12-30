package com.cloud123.app.data

import android.content.Context
import coil.ImageLoader
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import com.cloud123.app.AppGraph
import com.cloud123.app.core.Http
import java.io.Closeable
import java.io.File
import java.io.IOException
import okhttp3.Cache
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.ForwardingSource
import okio.buffer

internal const val DEFAULT_POSTER_MB = 512
internal const val MAX_POSTER_MB = 8192
internal const val POSTER_MB = 1024L * 1024

internal fun posterLimitMb(input: String): Int? = input.toIntOrNull()?.takeIf { it in 1..MAX_POSTER_MB }

/** 已排队的 Call 仍会访问原来的 Cache，调整上限时必须保留同一个实例。 */
internal class PosterDisk(directory: File, http: OkHttpClient, initialMb: Int) : Closeable {
    private val cache = Cache(directory, MAX_POSTER_MB * POSTER_MB)
    private var limit = initialMb.also { require(it in 1..MAX_POSTER_MB) } * POSTER_MB

    val calls: Call.Factory = http.newBuilder().cache(cache)
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val image = response.code == 200 && response.body?.contentType()?.type == "image"
            response.newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", if (image) "public, max-age=31536000" else "no-store")
                .build()
        }
        .addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val body = response.body
            if (body == null || response.networkResponse == null || response.cacheControl.noStore) {
                return@addInterceptor response
            }
            // OkHttp 在响应体读完后才提交缓存。正在下载的图片也要服从最新上限。
            val source = object : ForwardingSource(body.source()) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        try { trim() } catch (_: IOException) { /* 下次写入再试，不影响显示。 */ }
                    }
                }
            }.buffer()
            response.newBuilder().body(source.asResponseBody(body.contentType(), body.contentLength())).build()
        }.build()

    @Synchronized private fun trim() {
        if (cache.isClosed || cache.size() <= limit) return
        // OkHttp 4.12 的 urls() 按 LRU 顺序遍历。只在超额时创建快照。
        val urls = cache.urls()
        while (cache.size() > limit && urls.hasNext()) {
            urls.next()
            urls.remove()
        }
    }

    @Synchronized fun resize(mb: Int) {
        require(mb in 1..MAX_POSTER_MB)
        limit = mb * POSTER_MB
        trim()
    }

    @Synchronized override fun close() = cache.close()
    @Synchronized fun size(): Long {
        trim()
        return cache.size()
    }
    @Synchronized fun clear() = cache.evictAll()
    @Synchronized fun remove(url: String) {
        val urls = cache.urls()
        while (urls.hasNext()) {
            if (urls.next() == url) {
                urls.remove()
                break
            }
        }
    }
}

internal object PosterCache {
    private val context get() = AppGraph.appContext
    private val prefs by lazy { context.getSharedPreferences("poster_cache", Context.MODE_PRIVATE) }
    val limitMb: Int get() = prefs.getInt("limit_mb", DEFAULT_POSTER_MB).coerceIn(1, MAX_POSTER_MB)
    private val disk by lazy { PosterDisk(File(context.cacheDir, "posters"), Http.client, limitMb) }

    // 由独立的 HTTP 缓存负责磁盘读写，避免 Coil 再向通用图片目录写第二份。
    val loader by lazy {
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder(context).maxSizePercent(0.10).build() }
            .diskCache(null)
            .callFactory(disk.calls)
            .build()
    }

    /** 只从共享磁盘缓存解码，不为尚未打开的光影阁发起下载。 */
    suspend fun warmFromDisk(urls: List<String>) {
        for (url in urls.distinct()) {
            if (url.isBlank()) continue
            val request = ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey(url)
                .size(342, 513)
                .scale(Scale.FILL)
                .diskCachePolicy(CachePolicy.READ_ONLY)
                .networkCachePolicy(CachePolicy.DISABLED)
                .build()
            loader.execute(request)
        }
    }

    fun size(): Long = disk.size()
    fun remove(url: String) = disk.remove(url)
    fun clear() {
        loader.memoryCache?.clear()
        disk.clear()
    }

    fun resize(mb: Int) {
        disk.resize(mb)
        prefs.edit().putInt("limit_mb", mb).apply()
    }
}
