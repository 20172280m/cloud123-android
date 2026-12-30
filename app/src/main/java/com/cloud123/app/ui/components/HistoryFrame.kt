package com.cloud123.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import com.cloud123.app.AppGraph
import com.cloud123.app.core.*
import com.cloud123.app.data.MediaSourceRepository
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun previewPositions(durationMs: Long): List<Long> {
    val duration = durationMs.takeIf { it > 0 } ?: 90000L
    return listOf(minOf(duration / 5, 2400L), minOf(duration / 2, 5500L), 0L).distinct()
}

internal fun hasColorRange(samples: IntArray): Boolean = listOf(0, 8, 16).any { shift ->
    val values = samples.map { (it ushr shift) and 255 }
    values.isNotEmpty() && values.max() - values.min() > 14
}

internal fun Bitmap.hasPreviewDetail(): Boolean = hasColorRange(IntArray(12 * 8) { i ->
    getPixel((i % 12 * 2 + 1) * width / 24, (i / 12 * 2 + 1) * height / 16)
})

private val frameSlot = Semaphore(1)
private const val CHUNK = 512 * 1024
private const val MAX_CHUNKS = 16
private val previewClient by lazy {
    Http.client.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(5, TimeUnit.SECONDS).build()
}

/** 仅在可见且没有现成封面时按需读取，单个视频最多取 8 MiB。 */
internal suspend fun loadSmallPreview(
    file: PanFile,
    owner: String,
    provider: CloudProvider,
    output: File,
    image: Boolean,
    allowBackground: Boolean = false,
): File? = frameSlot.withPermit {
    val isAuthorized = { isHistoryOwnerAuthorized(owner, provider, allowBackground) }
    if (file.size <= 0 || !isAuthorized() || file.trashed) return@withPermit null
    if (output.isFile) return@withPermit output
    if (image && file.size > MAX_CHUNKS * CHUNK) return@withPermit null
    val urls = if (provider == CloudProvider.PIKPAK) AppGraph.pikpakFiles.directOriginalDownloadUrls(file)
        else MediaSourceRepository.downloadCandidates(file, provider)
    val url = urls.firstNotNullOfOrNull { it.toHttpUrlOrNull()?.takeIf { value -> value.isHttps } } ?: return@withPermit null
    if (!isAuthorized()) return@withPermit null
    val data = FrameSource(url, file.size, owner, provider, currentCoroutineContext().job, allowBackground)
    val bitmap = data.use {
        if (image) {
            val bytes = ByteArray(file.size.toInt())
            var read = 0
            while (read < bytes.size) {
                val count = data.readAt(read.toLong(), bytes, read, bytes.size - read)
                if (count <= 0) return@withPermit null
                read += count
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return@withPermit null
            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 768) {
                opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            }
            opts.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(data)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                var cover: Bitmap? = null
                for (atMs in previewPositions(duration)) {
                    currentCoroutineContext().ensureActive()
                    val frame = if (android.os.Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 480, 270)
                    } else retriever.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    if (frame == null) continue
                    if (frame.hasPreviewDetail()) { cover = frame; break }
                    frame.recycle()
                }
                cover
            } finally { retriever.release() }
        }
    } ?: return@withPermit null
    try {
        currentCoroutineContext().ensureActive()
        if (!isAuthorized()) return@withPermit null
        val dir = output.parentFile ?: return@withPermit null
        dir.mkdirs()
        val temp = File.createTempFile("cover", ".tmp", dir)
        try {
            if (!temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) } || !temp.renameTo(output)) return@withPermit null
        } finally { temp.delete() }
        dir.listFiles()?.filter { it.extension == "jpg" }?.sortedByDescending { it.lastModified() }?.drop(150)?.forEach { it.delete() }
        output
    } finally { bitmap.recycle() }
}

private class FrameSource(
    private val url: HttpUrl,
    private val length: Long,
    private val owner: String,
    private val provider: CloudProvider,
    private val job: Job,
    private val allowBackground: Boolean = false,
) : MediaDataSource() {
    private val stopAt = SystemClock.elapsedRealtime() + 16_000
    private val chunks = mutableMapOf<Long,ByteArray>()
    private var requests = 0
    private val headers = when (provider) {
        CloudProvider.PAN115 -> AppGraph.pan115Http.downloadHeaders().filterKeys { key ->
            !key.equals("Cookie", true) || listOf("115.com", "115vod.com", "115cdn.com", "anxia.com").any { url.host == it || url.host.endsWith(".$it") }
        }
        CloudProvider.BAIDU -> AppGraph.baiduHttp.downloadHeaders().filterKeys { !it.equals("Cookie",true) || AppGraph.baiduHttp.isBaiduUrl(url.toString()) }
        CloudProvider.QUARK -> AppGraph.quarkHttp.downloadHeaders().filterKeys { !it.equals("Cookie",true) || AppGraph.quarkHttp.isQuarkUrl(url.toString()) }
        else -> emptyMap()
    }
    override fun getSize() = length
    override fun close() { chunks.clear() }
    @Synchronized override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (!job.isActive || !isHistoryOwnerAuthorized(owner, provider, allowBackground) || position !in 0 until length || SystemClock.elapsedRealtime() > stopAt) return -1
        if (size == 0) return 0
        val start = position / CHUNK * CHUNK
        val bytes = chunks[start] ?: run {
            if (requests++ >= MAX_CHUNKS) return -1
            val end = minOf(start + CHUNK, length) - 1
            val request = Request.Builder().url(url).header("Range", "bytes=$start-$end").header("Accept-Encoding", "identity")
                .apply { headers.forEach { (k,v) -> header(k,v) } }.build()
            previewClient.newCall(request).execute().use { res ->
                if (res.code != 206 || res.header("Content-Range")?.startsWith("bytes $start-") != true) return -1
                val stream = res.body?.byteStream() ?: return -1
                val data = ByteArray((end - start + 1).toInt())
                var n = 0
                while (n < data.size) {
                    if (!job.isActive) return -1
                    val k = stream.read(data,n,data.size-n)
                    if (k <= 0) throw IOException("封面分段不完整")
                    n += k
                }
                chunks[start] = data
                data
            }
        }
        val relative = (position - start).toInt()
        val amount = minOf(size, bytes.size - relative)
        bytes.copyInto(buffer,offset,relative,relative+amount)
        return amount
    }
}
