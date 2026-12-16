package com.cloud123.app.data

import com.cloud123.app.core.DeviceIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import com.cloud123.app.core.CancellableHttp
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.InflaterInputStream

/** 按 Range 读取 ZIP/ZIP64 中央目录；限制响应与解压大小，不会整包下载大型压缩文件。 */
object RemoteZip {
    data class Entry(val name: String, val method: Int, val compressedSize: Long, val uncompressedSize: Long, val localHeaderOffset: Long, val encrypted: Boolean = false, val crc32: Long? = null)
    /** `complete=false` means the directory could not be fully fetched; `truncated=true` means maxEntries was reached. */
    data class EntryListing(val entries: List<Entry>, val complete: Boolean, val truncated: Boolean = false)
    private const val MAX_DIRECTORY = 32L * 1024 * 1024
    private val client by lazy { OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }
    private fun request(url: String) = Request.Builder().url(url)
        .header("Referer", "https://www.123pan.com/")
        .header("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
        .header("Accept-Encoding", "identity")

    suspend fun entries(url: String, maxEntries: Int = 3000): EntryListing = withContext(Dispatchers.IO) {
        require(maxEntries in 1..100_000) { "ZIP 条目上限无效" }
        val length = contentLength(url) ?: return@withContext EntryListing(emptyList(), complete = false)
        if (length < 22) return@withContext EntryListing(emptyList(), complete = false)
        val tailStart = (length - 65557L).coerceAtLeast(0)
        val tail = range(url, tailStart, length - 1) ?: return@withContext EntryListing(emptyList(), complete = false)
        val end = ZipDirectory.endRecord(tail)
        var location = ZipDirectory.location(tail, end)
        if (location.zip64) {
            val locatorOffset = tailStart + end - 20
            require(locatorOffset >= 0) { "ZIP64 locator 缺失" }
            val locator = range(url, locatorOffset, locatorOffset + 19) ?: error("无法读取 ZIP64 locator")
            require(ZipDirectory.u32(locator, 0) == 0x07064b50L && ZipDirectory.u32(locator, 4) == 0L && ZipDirectory.u32(locator, 16) == 1L) { "不支持分卷 ZIP64" }
            val recordOffset = ZipDirectory.u64(locator, 8)
            require(recordOffset <= length - 56) { "ZIP64 目录偏移无效" }
            val record = range(url, recordOffset, recordOffset + 55) ?: error("无法读取 ZIP64 目录")
            location = ZipDirectory.zip64Location(record)
        }
        if (location.count == 0L) return@withContext EntryListing(emptyList(), complete = true)
        require(location.size in 1..MAX_DIRECTORY && location.offset <= length - location.size) { "压缩包目录过大或偏移无效（上限 32MB）" }
        val cd = range(url, location.offset, location.offset + location.size - 1)
            ?: return@withContext EntryListing(emptyList(), complete = false)
        ZipDirectory.entries(cd, maxEntries)
    }

    suspend fun readText(url: String, entry: Entry, maxBytes: Int = 2_000_000): String? = readBytes(url, entry, maxBytes)?.toString(Charsets.UTF_8)

    suspend fun readBytes(url: String, entry: Entry, maxBytes: Int = 8 * 1024 * 1024): ByteArray? = withContext(Dispatchers.IO) {
        require(maxBytes in 1..32 * 1024 * 1024)
        if (entry.encrypted || entry.uncompressedSize > maxBytes || entry.compressedSize > maxBytes * 4L) return@withContext null
        val header = range(url, entry.localHeaderOffset, entry.localHeaderOffset + 29) ?: return@withContext null
        if (header.size < 30 || ZipDirectory.u32(header, 0) != 0x04034b50L) return@withContext null
        val start = entry.localHeaderOffset + 30 + ZipDirectory.u16(header, 26) + ZipDirectory.u16(header, 28)
        val data = if (entry.compressedSize == 0L) byteArrayOf() else range(url, start, start + entry.compressedSize - 1) ?: return@withContext null
        val inflateJob = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
        val raw = when (entry.method) {
            0 -> data.takeIf { it.size <= maxBytes }
            8 -> runCatching {
                val inflater = java.util.zip.Inflater(true)
                try {
                    InflaterInputStream(ByteArrayInputStream(data), inflater).use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            inflateJob.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            require(output.size() + read <= maxBytes) { "解压文本超过上限" }
                            output.write(buffer, 0, read)
                        }
                        output.toByteArray()
                    }
                } finally { inflater.end() }
            }.getOrElse { error -> if (error is kotlinx.coroutines.CancellationException) throw error; null }
            else -> null
        } ?: return@withContext null
        raw.takeIf { bytes -> bytes.size.toLong() == entry.uncompressedSize &&
            (entry.crc32 == null || java.util.zip.CRC32().apply { update(bytes) }.value == entry.crc32) }
    }
    internal suspend fun resourceRange(url: String, start: Long, end: Long): ByteArray = withContext(Dispatchers.IO) {
        range(url, start, end) ?: error("服务器不支持精确 Range 读取")
    }

    private suspend fun contentLength(url: String): Long? {
        val head = try {
            CancellableHttp.use(client.newCall(request(url).head().build())) { response, _ ->
                if (response.isSuccessful) response.header("Content-Length")?.toLongOrNull()?.takeIf { it >= 0 } else null
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { null }
        if (head != null) return head
        return CancellableHttp.use(client.newCall(request(url).header("Range", "bytes=0-0").build())) { response, _ ->
            if (response.code != 206) null else Regex("bytes 0-0/([0-9]+)")
                .matchEntire(response.header("Content-Range").orEmpty())?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0 }
        }
    }
    private suspend fun range(url: String, start: Long, end: Long): ByteArray? {
        require(start >= 0 && end >= start && end - start < MAX_DIRECTORY) { "Range 超过安全上限" }
        val expected = end - start + 1
        return CancellableHttp.use(client.newCall(request(url).header("Range", "bytes=$start-$end").build())) { response, job ->
            if (response.code != 206) return@use null
            require(response.header("Content-Encoding").let { it == null || it.equals("identity", true) }) { "资源范围响应使用了不支持的压缩编码" }
            val range = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(response.header("Content-Range").orEmpty()) ?: return@use null
            if (range.groupValues[1].toLongOrNull() != start || range.groupValues[2].toLongOrNull() != end || (range.groupValues[3].toLongOrNull() ?: 0) <= end) return@use null
            val body = response.body ?: return@use null
            if (body.contentLength() >= 0 && body.contentLength() != expected) return@use null
            body.byteStream().use { input -> BoundedInput.read(input, expected) { job.ensureActive() } }
                .takeIf { it.size.toLong() == expected }
        }
    }
}
