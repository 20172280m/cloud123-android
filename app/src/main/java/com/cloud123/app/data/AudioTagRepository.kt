package com.cloud123.app.data

import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** 与鸿蒙同样只读头尾各512KiB；不为取封面下载整首音频。 */
object AudioTagRepository {
    private val limiter = Semaphore(2)
    private val epoch = java.util.concurrent.atomic.AtomicLong()
    fun clearSession() { epoch.incrementAndGet(); synchronized(cache) { cache.clear() }; synchronized(failures) { failures.clear() } }
    private val cache = object : LinkedHashMap<String, AudioTags>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AudioTags>?) = size > 32
    }
    private val failures = linkedMapOf<String, Long>()
    private val client = OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS).build()
    suspend fun read(file: PanFile, resolvedUrl: String? = null): AudioTags {
        val generation = epoch.get()
        val session = com.cloud123.app.AppGraph.auth.loginUuid()
        return limiter.withPermit {
            withContext(Dispatchers.IO) {
                if (generation != epoch.get() || session != com.cloud123.app.AppGraph.auth.loginUuid()) throw CancellationException("音频所属会话已变化")
                val key = "$session|${file.id}|${file.size}|${file.etag}|${file.modifiedAt}"
                synchronized(cache) { cache[key] }?.let { return@withContext it }
                synchronized(failures) { failures[key]?.takeIf { System.currentTimeMillis()-it in 0..600_000 } }?.let { return@withContext AudioTags() }
                try {
                    val url = resolvedUrl ?: file.downloadUrl.takeIf(MediaSourceRepository::isDirectMediaUrl) ?: MediaSourceRepository.downloadInfo(file)
                    val head = window(url,0,if(file.size>0) minOf(file.size,AudioTagParser.WINDOW_BYTES.toLong()).toInt() else AudioTagParser.WINDOW_BYTES)
                    val tailStart = (file.size-AudioTagParser.WINDOW_BYTES).coerceAtLeast(0)
                    val tail = if(tailStart>0) try { window(url,tailStart,(file.size-tailStart).toInt()) }
                        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { byteArrayOf() } else byteArrayOf()
                    val tags = AudioTagParser.parse(head,tail)
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (generation != epoch.get() || session != com.cloud123.app.AppGraph.auth.loginUuid()) throw CancellationException("音频所属会话已变化")
                    synchronized(cache) { if (epoch.get() == generation) cache[key] = tags }
                    tags
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) {
                    synchronized(failures) { if (epoch.get() != generation) return@synchronized; if(failures.size>=64) failures.remove(failures.keys.first()); failures[key]=System.currentTimeMillis() }
                    AudioTags()
                }
            }
        }
    }
    private suspend fun window(url: String, start: Long, length: Int): ByteArray {
        require(length in 1..AudioTagParser.WINDOW_BYTES)
        val request = Request.Builder().url(url).header("Range","bytes=$start-${start+length-1}")
            .header("Referer","https://www.123pan.com/").header("User-Agent",DeviceIdentity.headers()["user-agent"].orEmpty()).header("Accept-Encoding","identity").build()
        return com.cloud123.app.core.CancellableHttp.use(client.newCall(request)) { response, job ->
            require(response.header("Content-Encoding").let { it == null || it.equals("identity", true) }) { "音频响应使用了不支持的压缩编码" }
            require(response.code==206 || response.code==200 && start==0L) { "服务器不支持音频范围读取" }
            if(response.code==206) {
                val range = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(response.header("Content-Range").orEmpty()) ?: error("音频范围响应无效")
                val a = range.groupValues[1].toLongOrNull(); val z = range.groupValues[2].toLongOrNull(); val total = range.groupValues[3].toLongOrNull()
                require(a == start && z != null && total != null && z >= start && z < total && z - start < length) { "音频范围响应偏移错误" }
            }
            val input=response.body?.byteStream() ?: error("音频响应为空")
            val output=ByteArrayOutputStream(); val buffer=ByteArray(8192)
            while(output.size()<length) {
                job.ensureActive()
                val n=input.read(buffer,0,minOf(buffer.size,length-output.size()))
                if(n<0) break
                output.write(buffer,0,n)
            }
            output.toByteArray()
        }
    }
}
