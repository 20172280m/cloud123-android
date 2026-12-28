package com.cloud123.app.data

import com.cloud123.app.core.AccountStorage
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
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * 只读头尾窗口取标签/封面/内嵌歌词，不为取封面下载整首音频。
 * 结果按账号分区落盘缓存（封面含在内），重启/重进音乐库不再重复提取；
 * 空结果和失败不长期缓存，下次播放会重试。
 */
object AudioTagRepository {
    private const val TAIL_BYTES = 512 * 1024
    private const val MAX_DISK_FILES = 512
    private const val MAX_DISK_BYTES = 64L * 1024 * 1024
    private val limiter = Semaphore(2)
    private val epoch = java.util.concurrent.atomic.AtomicLong()
    private const val MAX_MEMORY_BYTES = 8 * 1024 * 1024
    private val cache = object : android.util.LruCache<String, AudioTags>(MAX_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: AudioTags): Int = with(value) {
            val characters = key.length + title.length + artist.length + album.length + albumArtist.length +
                track.length + disc.length + year.length + genre.length + lyrics.length
            // 小条目也计费，避免没有封面的歌曲占用无限多的缓存项。
            1024 + characters * 2 + (cover?.size ?: 0)
        }
    }

    fun clearSession() {
        epoch.incrementAndGet()
        synchronized(cache) { cache.evictAll() }
        synchronized(failures) { failures.clear() }
    }
    private val failures = linkedMapOf<String, Long>()
    private val client = OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS).build()

    private fun AudioTags.meaningful() =
        cover != null || title.isNotBlank() || artist.isNotBlank() || album.isNotBlank() || lyrics.isNotBlank()

    suspend fun read(file: PanFile, resolvedUrl: String? = null): AudioTags {
        val generation = epoch.get()
        val session = com.cloud123.app.AppGraph.auth.loginUuid()
        fun stale() = generation != epoch.get() || session != com.cloud123.app.AppGraph.auth.loginUuid()
        val key = "${file.id}|${file.size}|${file.etag}|${file.modifiedAt}"
        cache[key]?.let { return it }
        return limiter.withPermit {
            withContext(Dispatchers.IO) {
                if (stale()) throw CancellationException("音频所属会话已变化")
                cache[key]?.let { return@withContext it }
                loadDisk(key)?.let { tags ->
                    synchronized(cache) { if (!stale()) cache.put(key, tags) }
                    return@withContext tags
                }
                synchronized(failures) { failures[key]?.takeIf { System.currentTimeMillis()-it in 0..60_000 } }
                    ?.let { return@withContext AudioTags() }
                try {
                    val firstUrl = resolvedUrl ?: MediaSourceRepository.freshDownloadUrl(file)
                    val tags = try {
                        readWindows(file, firstUrl)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        // 播放直链可能已失效或不支持 Range：刷新元数据换一条再试。
                        val retryUrl = MediaSourceRepository.freshDownloadUrl(file, forceRefresh = true)
                        if (retryUrl == firstUrl) throw error
                        readWindows(file, retryUrl)
                    }
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (stale()) throw CancellationException("音频所属会话已变化")
                    if (tags.meaningful()) {
                        synchronized(cache) { if (!stale()) cache.put(key, tags) }
                        runCatching { saveDisk(key, tags) }
                    }
                    tags
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) {
                    synchronized(failures) {
                        if (!stale()) {
                            if (failures.size >= 64) failures.remove(failures.keys.first())
                            failures[key] = System.currentTimeMillis()
                        }
                    }
                    AudioTags()
                }
            }
        }
    }

    private suspend fun readWindows(file: PanFile, url: String): AudioTags {
        // 先读 512KiB，多数字段都在这里；封面帧超出时再补读到 2MiB，避免列表批量提取浪费流量。
        val firstLength = if (file.size > 0) minOf(file.size, TAIL_BYTES.toLong()).toInt() else TAIL_BYTES
        var head = window(url, 0, firstLength)
        // 文件大小未知时以实际读到的头窗口判断是否还有尾部。
        val total = if (file.size > 0) file.size else head.size.toLong()
        val tailStart = (total - TAIL_BYTES).coerceAtLeast(0)
        val tail = if (tailStart > 0 && total > head.size) try {
            window(url, tailStart, minOf(TAIL_BYTES.toLong(), total - tailStart).toInt())
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { byteArrayOf() }
        else byteArrayOf()
        var tags = AudioTagParser.parse(head, tail)
        val totalBytes = if (file.size > 0) file.size else head.size.toLong()
        if (tags.cover == null && totalBytes > head.size && head.size < AudioTagParser.WINDOW_BYTES) {
            val moreLength = minOf(AudioTagParser.WINDOW_BYTES - head.size, (totalBytes - head.size).toInt())
            if (moreLength > 0) {
                val more = try { window(url, head.size.toLong(), moreLength) }
                    catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { byteArrayOf() }
                if (more.isNotEmpty()) {
                    head += more
                    tags = AudioTagParser.parse(head, tail)
                }
            }
        }
        return tags
    }

    private fun diskFile(key: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(AccountStorage.audioTagCacheDir(com.cloud123.app.AppGraph.appContext), "$name.json")
    }

    private fun loadDisk(key: String): AudioTags? = try {
        val file = diskFile(key)
        if (!file.exists() || file.length() > 4L * 1024 * 1024) null else {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            if (json.optString("key") != key) null else {
                val cover = json.optString("cover").takeIf { it.isNotEmpty() }
                    ?.let { Base64.getDecoder().decode(it) }
                    ?.takeIf { it.size in 1..AudioTagParser.MAX_COVER_BYTES }
                AudioTags(
                    title = json.optString("title"), artist = json.optString("artist"),
                    album = json.optString("album"), albumArtist = json.optString("albumArtist"),
                    track = json.optString("track"), disc = json.optString("disc"),
                    year = json.optString("year"), genre = json.optString("genre"),
                    cover = cover, lyrics = json.optString("lyrics"),
                ).takeIf { it.meaningful() }?.also { file.setLastModified(System.currentTimeMillis()) }
            }
        }
    } catch (_: Exception) { null }

    private fun saveDisk(key: String, tags: AudioTags) {
        val json = JSONObject()
            .put("key", key).put("title", tags.title).put("artist", tags.artist)
            .put("album", tags.album).put("albumArtist", tags.albumArtist)
            .put("track", tags.track).put("disc", tags.disc)
            .put("year", tags.year).put("genre", tags.genre).put("lyrics", tags.lyrics)
            .put("cover", tags.cover?.let { Base64.getEncoder().encodeToString(it) }.orEmpty())
        val target = diskFile(key)
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(json.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(target)) { target.writeText(json.toString(), Charsets.UTF_8); tmp.delete() }
        pruneDisk(target.parentFile)
    }

    private fun pruneDisk(dir: File?) {
        val files = dir?.listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        var count = files.size
        for (file in files) {
            if (count <= MAX_DISK_FILES && total <= MAX_DISK_BYTES) break
            total -= file.length(); count--; file.delete()
        }
    }

    private suspend fun window(url: String, start: Long, length: Int): ByteArray {
        require(length in 1..AudioTagParser.WINDOW_BYTES)
        val request = Request.Builder().url(url).header("Range","bytes=$start-${start+length-1}")
            .header("Referer","https://www.123pan.com/").header("User-Agent",DeviceIdentity.headers()["user-agent"].orEmpty()).header("Accept-Encoding","identity").build()
        return com.cloud123.app.core.CancellableHttp.use(client.newCall(request)) { response, job ->
            require(response.code==206 || response.code==200 && start==0L) { "服务器不支持音频范围读取" }
            if (response.code==206) {
                // 部分 CDN 的 Content-Range 总长为 * 或不带该头；只校验起点偏移。
                val range = Regex("bytes ([0-9]+)-([0-9]+)/(?:[0-9]+|\\*)")
                    .matchEntire(response.header("Content-Range").orEmpty())
                if (range != null) {
                    val a = range.groupValues[1].toLongOrNull()
                    val z = range.groupValues[2].toLongOrNull()
                    require(a == start && z != null && z >= start) { "音频范围响应偏移错误" }
                }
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
