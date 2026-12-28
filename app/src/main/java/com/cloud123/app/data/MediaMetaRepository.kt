package com.cloud123.app.data

import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.exifinterface.media.ExifInterface
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class MediaMeta(
    val kind: Kind,
    val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val frameRate: Float = 0f,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val audioTracks: Int = 0,
    val subtitleTracks: Int = 0,
    val container: String = "",
    val orientation: Int = 0,
    val capturedAt: String = "",
    val camera: String = "",
    val lens: String = "",
    val aperture: String = "",
    val exposure: String = "",
    val iso: Int = 0,
    val focalLength: String = "",
    val hdr: String = "",
    val colorInfo: String = "",
    val tracks: List<MediaTrack> = emptyList(),
) {
    enum class Kind { IMAGE, VIDEO, AUDIO }
}

/**
 * 文件详情媒体元数据：Android 侧用 MediaExtractor / BitmapFactory 读取远端直链的容器事实。
 * 字段口径对齐鸿蒙 `MediaMeta.ets` 的可见行，读不到的项不展示，不猜值。
 */
object MediaMetaRepository {
    private val cache = ConcurrentHashMap<String, MediaMeta>()
    private val cacheLock = Any()
    private val epoch = java.util.concurrent.atomic.AtomicLong()
    fun clearSession() = synchronized(cacheLock) { epoch.incrementAndGet(); cache.clear() }

    private fun cacheKey(file: PanFile): String =
        "${com.cloud123.app.AppGraph.auth.loginUuid()}|${file.id}|${file.etag}|${file.size}|${file.modifiedAt}"

    /** 仅读取内存缓存，不发起任何网络请求。 */
    fun peekCached(file: PanFile): MediaMeta? = cache[cacheKey(file)]

    suspend fun probe(file: PanFile): MediaMeta? = withContext(Dispatchers.IO) {
        val generation = epoch.get()
        val key = cacheKey(file)
        cache[key]?.let { return@withContext it }
        val kind = when (fileCategoryOf(file.name)) {
            FileCategory.IMAGE -> MediaMeta.Kind.IMAGE
            FileCategory.VIDEO -> MediaMeta.Kind.VIDEO
            FileCategory.AUDIO -> MediaMeta.Kind.AUDIO
            else -> return@withContext null
        }
        val initialUrl = file.downloadUrl.takeIf(MediaSourceRepository::isDirectMediaUrl)
        val meta = try {
            val url = initialUrl ?: MediaSourceRepository.downloadInfo(file)
            probeWithUrl(url, kind, file.name)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (firstErr: Exception) {
            if (initialUrl == null) throw firstErr
            // 列表中携带的临时直链可能已过期，仅在直链失效时刷新一次直链重试。
            val freshUrl = MediaSourceRepository.freshDownloadUrl(file, forceRefresh = true)
            probeWithUrl(freshUrl, kind, file.name)
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        synchronized(cacheLock) { if (generation == epoch.get()) { if (cache.size >= 256) cache.clear(); cache[key] = meta } }
        meta
    }

    private suspend fun probeWithUrl(url: String, kind: MediaMeta.Kind, fileName: String): MediaMeta {
        if (kind == MediaMeta.Kind.IMAGE) return probeImage(url)
        // MKV / WebM 优先使用轻量 Range 头部解析（仅拉取约 256KB 头部/Tracks），
        // 完整识别 TrueHD / DTS-HD / AC-3 / ASS / SRT / PGS / VobSub 等系统 MediaExtractor 容易丢失的内封轨道。
        if (MkvHeaderProbe.isMatroskaName(fileName)) {
            val mkv = runCatching {
                MkvHeaderProbe.probe(fileName, kind) { start, length ->
                    fetchByteRange(url, start, length)
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            if (mkv != null && (mkv.tracks.isNotEmpty() || mkv.width > 0 || mkv.durationMs > 0L)) {
                return mkv
            }
        }
        return probeTracks(url, kind, fileName)
    }

    private fun probeHeadersFor(url: String): Map<String, String> {
        if (com.cloud123.app.AppGraph.provider.current == com.cloud123.app.core.CloudProvider.PAN115 ||
            com.cloud123.app.AppGraph.pan115Http.isPan115Url(url)
        ) {
            return com.cloud123.app.AppGraph.pan115Http.downloadHeaders()
        }
        if (com.cloud123.app.AppGraph.provider.current == com.cloud123.app.core.CloudProvider.BAIDU ||
            com.cloud123.app.AppGraph.baiduHttp.isBaiduUrl(url)
        ) {
            return com.cloud123.app.AppGraph.baiduHttp.downloadHeaders(
                forStreaming = url.contains("/api/streaming", ignoreCase = true),
            )
        }
        if (com.cloud123.app.AppGraph.provider.current == com.cloud123.app.core.CloudProvider.QUARK ||
            com.cloud123.app.AppGraph.quarkHttp.isQuarkUrl(url)
        ) {
            val isQuarkHost = com.cloud123.app.AppGraph.quarkHttp.isQuarkUrl(url)
            val headers = com.cloud123.app.AppGraph.quarkHttp.downloadHeaders(
                forStreaming = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
            )
            return if (isQuarkHost) headers else headers.filterKeys { !it.equals("Cookie", ignoreCase = true) }
        }
        if (com.cloud123.app.AppGraph.provider.current == com.cloud123.app.core.CloudProvider.PIKPAK ||
            com.cloud123.app.core.PikPakConfig.isPikPakUrl(url)
        ) {
            return com.cloud123.app.core.DeviceIdentity.headers().toMutableMap().apply { put("Accept", "*/*") }
        }
        val headers = com.cloud123.app.core.DeviceIdentity.headers().toMutableMap()
        if (com.cloud123.app.AppGraph.provider.current != com.cloud123.app.core.CloudProvider.GUANGYA &&
            !url.contains("guangya", ignoreCase = true)
        ) {
            headers["Referer"] = "https://www.123pan.com/"
        }
        return headers
    }

    internal suspend fun fetchByteRange(url: String, start: Long, length: Int): ByteArray {
        val safeStart = start.coerceAtLeast(0L)
        val safeLen = length.coerceIn(1024, 512 * 1024)
        val end = safeStart + safeLen - 1L
        val builder = okhttp3.Request.Builder()
            .url(url)
            .header("Range", "bytes=$safeStart-$end")
            .header("Accept-Encoding", "identity")
        probeHeadersFor(url).forEach { (k, v) -> if (v.isNotEmpty()) builder.header(k, v) }
        return com.cloud123.app.core.CancellableHttp.use(imageClient.newCall(builder.build())) { response, job ->
            require(response.code == 200 || response.code == 206) { "媒体探测请求失败（HTTP ${response.code}）" }
            val input = response.body?.byteStream() ?: error("媒体探测响应为空")
            input.use {
                val out = java.io.ByteArrayOutputStream(minOf(safeLen, 64 * 1024))
                val buffer = ByteArray(16 * 1024)
                while (out.size() < safeLen) {
                    job.ensureActive()
                    val count = it.read(buffer, 0, minOf(buffer.size, safeLen - out.size()))
                    if (count < 0) break
                    if (count > 0) out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        }
    }

    private suspend fun probeImage(url: String): MediaMeta {
        val bytes = imagePrefix(url)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val exif = runCatching { bytes.inputStream().use { ExifInterface(it) } }.getOrNull()
        val width = options.outWidth.coerceAtLeast(0)
        val height = options.outHeight.coerceAtLeast(0)
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) ?: 0
        val aperture = exif?.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0) ?: 0.0
        val exposure = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0) ?: 0.0
        val focal = exif?.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0) ?: 0.0
        return MediaMeta(
            kind = MediaMeta.Kind.IMAGE,
            width = width,
            height = height,
            container = imageFormat(options.outMimeType, url),
            orientation = orientation,
            capturedAt = exifTime(exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)),
            camera = cameraText(
                exif?.getAttribute(ExifInterface.TAG_MAKE).orEmpty(),
                exif?.getAttribute(ExifInterface.TAG_MODEL).orEmpty(),
            ),
            lens = exif?.getAttribute(ExifInterface.TAG_LENS_MODEL).orEmpty().trim(),
            aperture = apertureText(aperture),
            exposure = exposureText(exposure),
            iso = exif?.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0) ?: 0,
            focalLength = focalText(focal),
        )
    }

    private suspend fun probeTracks(url: String, kind: MediaMeta.Kind, fileName: String): MediaMeta {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(url, probeHeadersFor(url))
            var duration = 0L
            var width = 0
            var height = 0
            var videoCodec = ""
            var audioCodec = ""
            var frameRate = 0f
            var sampleRate = 0
            var channels = 0
            val tracks = mutableListOf<MediaTrack>()
            var audioTracks = 0
            var subtitleTracks = 0
            var hdr = ""
            var colorInfo = ""
            val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
            for (index in 0 until extractor.trackCount) {
                job.ensureActive()
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
                val trackDuration = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                duration = MediaProbeFacts.durationMs(duration, trackDuration)
                when {
                    mime.startsWith("video/") -> {
                        if (width == 0) {
                            width = runCatching { format.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
                            height = runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
                            frameRate = runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }
                                .getOrElse { runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }.getOrDefault(0f) }
                            videoCodec = videoCodecLabel(mime)
                            if (hdr.isEmpty()) hdr = hdrTypeText(mime, format)
                            if (colorInfo.isEmpty()) colorInfo = colorInfoText(format)
                        }
                    }

                    mime.startsWith("audio/") -> {
                        audioTracks += 1
                        tracks += MediaTrack.read(format, mime, index, false, audioCodecLabel(mime))
                        if (audioCodec.isEmpty()) {
                            audioCodec = audioCodecLabel(mime)
                            sampleRate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(0)
                            channels = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(0)
                        }
                    }

                    MediaTrack.isSubtitle(mime) -> {
                        subtitleTracks += 1
                        tracks += MediaTrack.read(format, mime, index, true, "")
                    }
                }
            }
            val nameResolution = resolutionFromName(fileName)
            if (width <= 0 && nameResolution != null) {
                width = nameResolution.first
                height = nameResolution.second
            }
            if (audioCodec.isEmpty()) audioCodec = audioCodecFromName(fileName)
            if (channels <= 0) channels = channelsFromName(fileName)
            val channelLabel = channelsLabel(channels)
            if (audioCodec.isNotEmpty() && channelLabel.isNotEmpty()) audioCodec = "$audioCodec $channelLabel"
            if (audioTracks <= 0) audioTracks = countFromName(fileName, "Audio")
            if (subtitleTracks <= 0) subtitleTracks = countFromName(fileName, "Subtitle")
            return MediaMeta(
                kind = kind,
                durationMs = duration,
                width = width,
                height = height,
                videoCodec = videoCodec,
                audioCodec = audioCodec,
                frameRate = frameRate,
                sampleRate = sampleRate,
                channels = channels,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                tracks = tracks,
                container = extensionOf(fileName).ifEmpty { containerOf(url) },
                hdr = hdr,
                colorInfo = colorInfo,
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    private val imageClient by lazy { com.cloud123.app.core.Http.client.newBuilder().callTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build() }
    internal suspend fun imagePrefix(url: String): ByteArray {
        val limit = 8 * 1024 * 1024
        val requestBuilder = okhttp3.Request.Builder().url(url)
            .header("Range", "bytes=0-${limit - 1}").header("Accept-Encoding", "identity")
        probeHeadersFor(url).forEach { (k, v) -> if (v.isNotEmpty()) requestBuilder.header(k, v) }
        val request = requestBuilder.build()
        return com.cloud123.app.core.CancellableHttp.use(imageClient.newCall(request)) { response, job ->
            require(response.code == 200 || response.code == 206) { "媒体探测请求失败" }
            require(response.header("Content-Encoding").let { it == null || it.equals("identity", true) }) { "媒体探测响应编码无效" }
            if (response.code == 206) MediaProbeFacts.validatePrefixRange(response.header("Content-Range"), limit)
            val input = response.body?.byteStream() ?: error("媒体探测响应为空")
            input.use {
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (out.size() < limit) {
                    job.ensureActive()
                    val count = it.read(buffer, 0, minOf(buffer.size, limit - out.size()))
                    if (count < 0) break
                    if (count > 0) out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        }
    }

    private fun videoCodecLabel(mime: String): String = when {
        mime.contains("avc") || mime.contains("h264") -> "AVC"
        mime.contains("hevc") || mime.contains("h265") -> "HEVC"
        mime.contains("av01") -> "AV1"
        mime.contains("vp9") -> "VP9"
        mime.contains("vp8") -> "VP8"
        mime.contains("mpeg4") -> "MPEG4"
        mime.contains("mpeg2") -> "MPEG-2"
        mime.contains("vvc") -> "VVC"
        else -> ""
    }

    private fun audioCodecLabel(mime: String): String = when {
        mime.contains("true-hd") || mime.contains("truehd") -> "TrueHD"
        mime.contains("dts-hd") || mime.contains("dtshd") -> "DTS-HD"
        mime.contains("dts") -> "DTS"
        mime.contains("mp4a") || mime.contains("aac") -> "AAC"
        mime.contains("mpeg") -> "MP3"
        mime.contains("flac") -> "FLAC"
        mime.contains("opus") -> "Opus"
        mime.contains("vorbis") -> "Vorbis"
        mime.contains("eac3") -> "E-AC-3"
        mime.contains("ac3") -> "AC-3"
        mime.contains("raw") -> "PCM"
        else -> ""
    }

    private fun intKey(format: MediaFormat, key: String): Int =
        runCatching { format.getInteger(key) }.getOrDefault(0)

    private fun hdrTypeText(mime: String, format: MediaFormat): String {
        if (mime.contains("dolby") || mime.contains("dovi") || mime.contains("dvhe") || mime.contains("dvh1")) {
            return "杜比视界"
        }
        return when (intKey(format, MediaFormat.KEY_COLOR_TRANSFER)) {
            MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10"
            MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
            MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
            else -> ""
        }
    }

    private fun colorInfoText(format: MediaFormat): String {
        val standard = when (intKey(format, MediaFormat.KEY_COLOR_STANDARD)) {
            MediaFormat.COLOR_STANDARD_BT709 -> "BT.709"
            MediaFormat.COLOR_STANDARD_BT601_PAL -> "BT.601 PAL"
            MediaFormat.COLOR_STANDARD_BT601_NTSC -> "BT.601 NTSC"
            MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020"
            else -> ""
        }
        val transfer = when (intKey(format, MediaFormat.KEY_COLOR_TRANSFER)) {
            MediaFormat.COLOR_TRANSFER_ST2084 -> "PQ"
            MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
            MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
            else -> ""
        }
        return listOf(standard, transfer).filter { it.isNotEmpty() }.distinct().joinToString(" · ")
    }

    private fun exifTime(raw: String?): String {
        val match = Regex("^(\\d{4}):(\\d{2}):(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})").find(raw.orEmpty().trim())
            ?: return ""
        if (match.groupValues[1] == "0000") return ""
        return "${match.groupValues[1]}-${match.groupValues[2]}-${match.groupValues[3]} " +
            "${match.groupValues[4]}:${match.groupValues[5]}:${match.groupValues[6]}"
    }

    private fun cameraText(make: String, model: String): String {
        val brand = make.trim()
        val body = model.trim()
        return when {
            brand.isEmpty() -> body
            body.isEmpty() -> brand
            body.lowercase(Locale.US).startsWith(brand.lowercase(Locale.US)) -> body
            else -> "$brand $body"
        }
    }

    private fun trimDecimal(value: Double, digits: Int): String {
        if (!value.isFinite()) return ""
        return String.format(Locale.US, "%.${digits}f", value).replace(Regex("\\.?0+$"), "")
    }

    private fun apertureText(value: Double): String {
        if (value <= 0 || value > 128) return ""
        val text = trimDecimal(value, if (value >= 10) 0 else 1)
        return if (text.isEmpty()) "" else "f/$text"
    }

    private fun exposureText(value: Double): String {
        if (value <= 0) return ""
        if (value >= 1) {
            val seconds = trimDecimal(value, 1)
            return if (seconds.isEmpty()) "" else "${seconds}s"
        }
        val denominator = Math.round(1 / value)
        return if (denominator > 0) "1/${denominator}s" else ""
    }

    private fun focalText(value: Double): String {
        if (value <= 0 || value > 2000) return ""
        val text = trimDecimal(value, 1)
        return if (text.isEmpty()) "" else "${text}mm"
    }

    private fun containerOf(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('.', "")
        return if (ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) ext.uppercase(Locale.US) else ""
    }

    private fun extensionOf(name: String): String {
        val ext = name.substringAfterLast('.', "")
        return if (ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) ext.uppercase(Locale.US) else ""
    }

    private fun imageFormat(mime: String?, url: String): String = when {
        mime?.contains("jpeg") == true -> "JPEG"
        mime?.contains("png") == true -> "PNG"
        mime?.contains("webp") == true -> "WEBP"
        mime?.contains("gif") == true -> "GIF"
        mime?.contains("bmp") == true -> "BMP"
        mime?.contains("heic") == true -> "HEIC"
        else -> containerOf(url)
    }
}


private fun audioCodecFromName(name: String): String {
    val upper = name.uppercase(Locale.US)
    return when {
        upper.contains("TRUEHD") -> "TrueHD"
        upper.contains("DTS-HD") || upper.contains("DTSHD") -> "DTS-HD"
        upper.contains("DTS") -> "DTS"
        upper.contains("EAC3") || upper.contains("E-AC-3") -> "E-AC-3"
        upper.contains("AC3") || upper.contains("AC-3") -> "AC-3"
        upper.contains("FLAC") -> "FLAC"
        upper.contains("OPUS") -> "Opus"
        upper.contains("AAC") -> "AAC"
        upper.contains("MP3") -> "MP3"
        else -> ""
    }
}

private fun countFromName(name: String, unit: String): Int {
    val match = Regex("(\\d+)\\s*${unit}s?", RegexOption.IGNORE_CASE).find(name) ?: return 0
    return match.groupValues[1].toIntOrNull() ?: 0
}

private fun resolutionFromName(name: String): Pair<Int, Int>? {
    val height = when {
        Regex("2160p", RegexOption.IGNORE_CASE).containsMatchIn(name) -> 2160
        Regex("1440p", RegexOption.IGNORE_CASE).containsMatchIn(name) -> 1440
        Regex("1080p", RegexOption.IGNORE_CASE).containsMatchIn(name) -> 1080
        Regex("720p", RegexOption.IGNORE_CASE).containsMatchIn(name) -> 720
        else -> return null
    }
    val width = when (height) {
        2160 -> 3840
        1440 -> 2560
        1080 -> 1920
        else -> 1280
    }
    return width to height
}


private fun channelsLabel(channels: Int): String = when (channels) {
    1 -> "1.0"
    2 -> "2.0"
    4 -> "4.0"
    6 -> "5.1"
    8 -> "7.1"
    else -> ""
}

private fun channelsFromName(name: String): Int {
    val match = Regex("(?<!\\d)([1-8])\\.([0-8])(?!\\d)").find(name) ?: return 0
    val main = match.groupValues[1].toIntOrNull() ?: return 0
    val sub = match.groupValues[2].toIntOrNull() ?: return 0
    return main + sub
}
