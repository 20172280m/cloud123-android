package com.cloud123.app.ui.files

import com.cloud123.app.ui.userMessage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.core.FileCategory
import com.cloud123.app.data.MediaSourceRepository
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import java.text.SimpleDateFormat
import java.util.Locale

internal data class Fact(val label: String, val value: String)

/**
 * 详情页「媒体信息」：视频/音频走 MediaMetadataRetriever 读容器头，图片读文件头取尺寸与格式。
 * 读取失败只显示失败原因，不把未知写成确定值。
 */
@Composable
fun MediaFactsSection(file: PanFile) {
    val category = fileCategoryOf(file.name)
    val supported = !file.isFolder && category in listOf(
        FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.IMAGE,
    )
    if (!supported) return
    var facts by remember(file.id) { mutableStateOf<List<Fact>>(emptyList()) }
    var loading by remember(file.id) { mutableStateOf(true) }
    var error by remember(file.id) { mutableStateOf("") }

    LaunchedEffect(file.id) {
        loading = true
        error = ""
        try {
            val token = AppGraph.auth.requireToken()
            val loaded = withContext(Dispatchers.IO) {
                when (category) {
                    FileCategory.VIDEO, FileCategory.AUDIO -> readMedia(file, category == FileCategory.AUDIO)
                    FileCategory.IMAGE -> readImage(file)
                    else -> emptyList()
                }
            }
            AppGraph.auth.ensureCurrent(token)
            facts = loaded
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (failure: Exception) { error = failure.userMessage("读取失败") }
        finally { loading = false }
    }

    MediaFactsContent(
        facts = facts,
        loading = loading,
        error = error,
    )
}

private suspend fun resolveUrl(file: PanFile): String {
    val direct = file.downloadUrl
    if (MediaSourceRepository.isDirectMediaUrl(direct)) return direct
    // 没有随行直链时退回 v2 download_info；失败则抛给 UI。
    return MediaSourceRepository.downloadInfo(file)
}

private suspend fun readMedia(file: PanFile, audio: Boolean): List<Fact> {
    val retriever = MediaMetadataRetriever()
    try {
        val url = resolveUrl(file)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        retriever.setDataSource(url, com.cloud123.app.core.DeviceIdentity.headers().toMutableMap().apply { put("Referer", "https://www.123pan.com/") })
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val out = mutableListOf<Fact>()
        if (audio) {
            val tags = com.cloud123.app.data.AudioTagRepository.read(file, url)
            fun tag(key: Int): String = retriever.extractMetadata(key).orEmpty()
            listOf(
                "标题" to tags.title.ifBlank { tag(MediaMetadataRetriever.METADATA_KEY_TITLE) },
                "艺术家" to tags.artist.ifBlank { tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) },
                "专辑" to tags.album.ifBlank { tag(MediaMetadataRetriever.METADATA_KEY_ALBUM) },
                "专辑艺术家" to tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                "年份" to tag(MediaMetadataRetriever.METADATA_KEY_YEAR),
                "类型" to tag(MediaMetadataRetriever.METADATA_KEY_GENRE),
            ).forEach { (label, value) -> if (value.isNotBlank()) out += Fact(label, value) }
            if (tags.track.isNotBlank()) out += Fact("曲目", tags.track)
            if (tags.disc.isNotBlank()) out += Fact("碟号", tags.disc)
            if (tags.cover != null) out += Fact("内嵌封面", "有")
            durationText(tag(MediaMetadataRetriever.METADATA_KEY_DURATION))?.let { out += Fact("时长", it) }
            val mime = tag(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            if (mime.isNotBlank()) out += Fact("音频格式", mimeLabel(mime))
            val bitrate = tag(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            if (bitrate.isNotBlank()) bitrateText(bitrate.toLongOrNull())?.let { out += Fact("码率", it) }
            val channels = tag(MediaMetadataRetriever.METADATA_KEY_NUM_TRACKS)
            if (channels.isNotBlank() && channels != "0") out += Fact("音轨数量", "$channels 条")
        } else {
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            durationText(duration.toString())?.let { out += Fact("时长", it) }
            if (width > 0 && height > 0) {
                val w = if (rotation == 90 || rotation == 270) height else width
                val h = if (rotation == 90 || rotation == 270) width else height
                out += Fact("分辨率", "${w} × ${h}")
            }
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            bitrateText(bitrate)?.let { out += Fact("码率", it) }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf { it.isNotBlank() }
                ?.let { out += Fact("封装格式", mimeLabel(it)) }
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            if (hasAudio == "yes") out += Fact("音频", "有")
            val frameRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
            if (frameRate != null && frameRate > 0) out += Fact("帧率", String.format(Locale.US, "%.2f fps", frameRate))
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return out
    } finally {
        runCatching { retriever.release() }
    }
}

private suspend fun readImage(file: PanFile): List<Fact> {
    val url = resolveUrl(file)
    // 同一份最多8MiB头部，Range被忽略也不读完整原图；共享可取消的响应消费。
    val bytes = com.cloud123.app.data.MediaMetaRepository.imagePrefix(url)
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outWidth > 0 && options.outHeight > 0) { "在有界文件头内未找到有效图片尺寸，请下载查看" }
    val facts = mutableListOf(Fact("宽度", "${options.outWidth} px"), Fact("高度", "${options.outHeight} px"))
    val mime = options.outMimeType.orEmpty()
    if (mime.isNotBlank()) facts += Fact("图片格式", mime.substringAfter('/').uppercase(Locale.US))
    try { bytes.inputStream().use { facts += exifFacts(ExifInterface(it)) } }
    catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
    catch (_: Exception) { /* 头部之外或私有EXIF不猜测，仍显示已确认的图片尺寸。 */ }
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    return facts
}

private fun exifFacts(exif: ExifInterface): List<Fact> {
    val out = mutableListOf<Fact>()
    fun tag(key: String): String = exif.getAttribute(key).orEmpty().trim()
    tag(ExifInterface.TAG_DATETIME_ORIGINAL).ifBlank { tag(ExifInterface.TAG_DATETIME) }
        .takeIf { it.isNotBlank() }?.let { raw ->
            val parsed = runCatching {
                SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(raw)
            }.getOrNull()
            out += Fact(
                "拍摄时间",
                parsed?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(it) } ?: raw,
            )
        }
    val make = tag(ExifInterface.TAG_MAKE)
    val model = tag(ExifInterface.TAG_MODEL)
    if (make.isNotBlank() || model.isNotBlank()) {
        out += Fact("拍摄设备", listOf(make, model).filter { it.isNotBlank() }.distinct().joinToString(" "))
    }
    tag(ExifInterface.TAG_LENS_MODEL).takeIf { it.isNotBlank() }?.let { out += Fact("镜头", it) }
    tag(ExifInterface.TAG_F_NUMBER).takeIf { it.isNotBlank() }?.let { out += Fact("光圈", "f/$it") }
    tag(ExifInterface.TAG_EXPOSURE_TIME).takeIf { it.isNotBlank() }?.let { raw ->
        val seconds = raw.toDoubleOrNull()
        out += Fact(
            "快门",
            if (seconds != null && seconds > 0 && seconds < 1) "1/${(1 / seconds).toInt()} s" else "$raw s",
        )
    }
    tag(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY).ifBlank { tag(ExifInterface.TAG_ISO_SPEED_RATINGS) }
        .takeIf { it.isNotBlank() }?.let { out += Fact("ISO", it) }
    tag(ExifInterface.TAG_FOCAL_LENGTH).takeIf { it.isNotBlank() }?.let { raw ->
        val value = raw.substringBefore('/').toDoubleOrNull()?.let { String.format(Locale.US, "%.0f mm", it) } ?: "$raw mm"
        out += Fact("焦距", value)
    }
    tag(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM).takeIf { it.isNotBlank() }?.let { out += Fact("等效焦距", "$it mm") }
    val lat = tag(ExifInterface.TAG_GPS_LATITUDE)
    val lon = tag(ExifInterface.TAG_GPS_LONGITUDE)
    if (lat.isNotBlank() && lon.isNotBlank()) out += Fact("位置信息", "照片含 GPS 坐标")
    tag(ExifInterface.TAG_SOFTWARE).takeIf { it.isNotBlank() }?.let { out += Fact("处理软件", it) }
    return out
}

private fun durationText(raw: String?): String? {
    val ms = raw?.toLongOrNull() ?: return null
    if (ms <= 0) return null
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun bitrateText(bps: Long?): String? {
    if (bps == null || bps <= 0) return null
    return if (bps >= 1_000_000) String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
    else String.format(Locale.US, "%.0f kbps", bps / 1000.0)
}

private fun mimeLabel(mime: String): String {
    val tail = mime.substringAfter('/').uppercase(Locale.US)
    return when {
        tail.contains("MP4") -> "MP4"
        tail.contains("MATROSKA") -> "MKV"
        tail.contains("QUICKTIME") -> "MOV"
        tail.contains("MPEG") && mime.startsWith("audio/", true) -> "MP3"
        tail.contains("MPEG") -> "MPEG"
        tail.contains("FLAC") -> "FLAC"
        tail.contains("AAC") -> "AAC"
        else -> tail.ifBlank { mime }
    }
}

@Composable
internal fun MediaFactsContent(
    facts: List<Fact>,
    loading: Boolean,
    error: String,
) {
    Column(Modifier.fillMaxWidth().padding(top = Space.sm)) {
        Text(
            "媒体信息",
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = Space.xs, bottom = 2.dp),
        )
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 2.dp),
        ) {
            facts.forEachIndexed { index, fact ->
                DetailRow(fact.label, fact.value, maxLines = 2)
                if (index < facts.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
            if (loading) {
                Text(
                    "正在读取文件头…",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(vertical = Space.xs),
                )
            } else if (error.isNotEmpty() && facts.isEmpty()) {
                Text(
                    "无法读取媒体信息：$error",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(vertical = Space.xs),
                )
            }
        }
    }
}
