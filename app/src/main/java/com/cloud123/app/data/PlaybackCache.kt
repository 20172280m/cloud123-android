package com.cloud123.app.data

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.cloud123.app.AppGraph
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.PlayerCacheLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 单例磁盘缓存，堆内存缓冲保持小上限；LRU 容量随设置更新，不重复打开同一缓存目录。 */
@UnstableApi
object PlaybackCache {
    private var cache: SimpleCache? = null
    private var evictor: AdjustableLruEvictor? = null
    private class AdjustableLruEvictor(var maxBytes: Long) : CacheEvictor {
        private val spans = java.util.TreeSet<CacheSpan>(compareBy<CacheSpan> { it.lastTouchTimestamp }.thenBy { it.key }.thenBy { it.position })
        private var bytes = 0L
        override fun requiresCacheSpanTouches() = true
        override fun onCacheInitialized() = Unit
        override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) { trim(cache, length.coerceAtLeast(0)) }
        override fun onSpanAdded(cache: Cache, span: CacheSpan) { if (spans.add(span)) bytes += span.length; trim(cache, 0) }
        override fun onSpanRemoved(cache: Cache, span: CacheSpan) { if (spans.remove(span)) bytes -= span.length }
        override fun onSpanTouched(cache: Cache, old: CacheSpan, new: CacheSpan) { onSpanRemoved(cache, old); onSpanAdded(cache, new) }
        fun trim(cache: Cache, incoming: Long) {
            while (bytes > maxBytes - incoming && spans.isNotEmpty()) cache.removeSpan(spans.first())
        }
    }
    @Synchronized
    private fun disk(context: Context, level: PlayerCacheLevel): SimpleCache {
        // 给系统留至少 128MB，不承诺超过当前可用空间的容量。
        val usable = context.cacheDir.usableSpace
        val cap = minOf(level.maxBytes, (usable + (cache?.cacheSpace ?: 0L) - 128L * 1024 * 1024).coerceAtLeast(32L * 1024 * 1024))
        if (cache == null) {
            val policy = AdjustableLruEvictor(cap)
            evictor = policy
            cache = SimpleCache(File(context.cacheDir, "playback-media"), policy, StandaloneDatabaseProvider(context.applicationContext))
        }
        val current = cache!!
        synchronized(current) {
            evictor!!.maxBytes = cap
            evictor!!.trim(current, 0)
        }
        return current
    }
    fun upstream(
        baiduHls: Boolean = false,
        baiduUserAgentOverride: String? = null,
        provider: com.cloud123.app.core.CloudProvider = AppGraph.provider.current,
    ): OkHttpDataSource.Factory {
        if (provider == com.cloud123.app.core.CloudProvider.BAIDU) {
            // 百度 /api/streaming（HLS M3U8 与其 .ts 分片）需统一使用浏览器 UA；普通 PCS/dlink 直链按候选策略选择 UA。
            val dynamicClient = AppGraph.http.newBuilder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val urlStr = req.url.toString()
                    val isBaiduHost = AppGraph.baiduHttp.isBaiduUrl(urlStr)
                    val forStreaming = baiduHls ||
                        req.url.encodedPath.contains("/api/streaming", ignoreCase = true) ||
                        req.url.encodedPath.endsWith(".m3u8", ignoreCase = true)
                    val dynamicHeaders = AppGraph.baiduHttp.downloadHeaders(
                        forStreaming = forStreaming,
                        userAgentOverride = if (forStreaming) null else baiduUserAgentOverride,
                    )
                    val builder = req.newBuilder()
                    dynamicHeaders.forEach { (k, v) ->
                        if (k.equals("Cookie", ignoreCase = true) && !isBaiduHost) return@forEach
                        builder.header(k, v)
                    }
                    builder.header("Accept", "*/*")
                    chain.proceed(builder.build())
                }
                .build()
            return OkHttpDataSource.Factory(dynamicClient)
        }
        if (provider == com.cloud123.app.core.CloudProvider.QUARK) {
            // 夸克直链及 HLS .m3u8/.ts 分片均校验 Cookie + Referer + Origin，仅向夸克域名发送 Cookie。
            val dynamicClient = AppGraph.http.newBuilder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val urlStr = req.url.toString()
                    val isQuarkHost = AppGraph.quarkHttp.isQuarkUrl(urlStr)
                    val forStreaming = baiduHls || req.url.encodedPath.endsWith(".m3u8", ignoreCase = true)
                    val dynamicHeaders = AppGraph.quarkHttp.downloadHeaders(forStreaming = forStreaming)
                    val builder = req.newBuilder()
                    dynamicHeaders.forEach { (k, v) ->
                        if (k.equals("Cookie", ignoreCase = true) && !isQuarkHost) return@forEach
                        builder.header(k, v)
                    }
                    builder.header("Accept", "*/*")
                    chain.proceed(builder.build())
                }
                .build()
            return OkHttpDataSource.Factory(dynamicClient)
        }
        val headers = when (provider) {
            com.cloud123.app.core.CloudProvider.PAN115 ->
                AppGraph.pan115Http.downloadHeaders().toMutableMap().apply { put("Accept", "*/*") }
            com.cloud123.app.core.CloudProvider.BAIDU,
            com.cloud123.app.core.CloudProvider.QUARK -> emptyMap()
            com.cloud123.app.core.CloudProvider.GUANGYA ->
                DeviceIdentity.headers().toMutableMap().apply {
                    put("Referer", com.cloud123.app.core.GuangyaConfig.SHARE_REFERER)
                    put("Accept", "*/*")
                }
            com.cloud123.app.core.CloudProvider.PIKPAK ->
                DeviceIdentity.headers().toMutableMap().apply {
                    put("Accept", "*/*")
                }
            com.cloud123.app.core.CloudProvider.CLOUD123 ->
                DeviceIdentity.headers().toMutableMap().apply {
                    put("Referer", "https://www.123pan.com/")
                    put("Accept", "*/*")
                }
        }
        return OkHttpDataSource.Factory(AppGraph.http).setDefaultRequestProperties(headers)
    }

    private fun cacheFactory(
        context: Context,
        level: PlayerCacheLevel,
        upstreamFactory: DataSource.Factory = upstream(),
    ): CacheDataSource.Factory =
        CacheDataSource.Factory().setCache(disk(context.applicationContext, level))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    fun factory(
        context: Context,
        level: PlayerCacheLevel,
        transferListener: TransferListener? = null,
        forceBypassCache: Boolean = false,
        baiduHls: Boolean = false,
        baiduUserAgentOverride: String? = null,
        provider: com.cloud123.app.core.CloudProvider = AppGraph.provider.current,
    ): DataSource.Factory {
        val upstreamFactory = upstream(
            baiduHls = baiduHls,
            baiduUserAgentOverride = baiduUserAgentOverride,
            provider = provider,
        )
        if (transferListener != null) {
            upstreamFactory.setTransferListener(transferListener)
        }
        val base: DataSource.Factory = if (level == PlayerCacheLevel.DISABLED || forceBypassCache) {
            upstreamFactory
        } else {
            cacheFactory(context, level, upstreamFactory)
        }
        return DefaultDataSource.Factory(context.applicationContext, base)
    }

    /** 只预取下一集开头 8MB，取消时立刻停止；按稳定 etag/fileId 复用缓存，不依赖临时签名 URL。 */
    suspend fun preload(
        context: Context, url: String, key: String, level: PlayerCacheLevel,
        provider: com.cloud123.app.core.CloudProvider = AppGraph.provider.current,
    ) {
        if (level == PlayerCacheLevel.DISABLED) return
        val dataSource = cacheFactory(context, level, upstream(provider = provider)).createDataSource()
        val spec = DataSpec.Builder().setUri(url).setKey(key).setLength(8L * 1024 * 1024).build()
        val writer = CacheWriter(dataSource, spec, ByteArray(64 * 1024), null)
        suspendCancellableCoroutine<Unit> { continuation ->
            val work = CoroutineScope(Dispatchers.IO).launch {
                try { writer.cache(); if (continuation.isActive) continuation.resume(Unit) }
                catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
            }
            continuation.invokeOnCancellation { writer.cancel(); work.cancel() }
        }
    }
}
