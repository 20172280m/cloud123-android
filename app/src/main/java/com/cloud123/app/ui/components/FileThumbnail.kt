package com.cloud123.app.ui.components

import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.core.fileExtOf
import com.cloud123.app.model.PanFile
import java.security.MessageDigest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val HEX_CHARS = "0123456789abcdef".toCharArray()

/**
 * 列表缩略图：与鸿蒙 ThumbnailRepository 同口径。
 * 列表随行 Thumbnail 是合法 https 时直接使用，否则在 DownloadUrl 上追加官方等比参数
 * （图片 h=0&type=jpg、视频 h=-1&type=video）+ trade_key；CDN 必须带 Referer 才不判盗链。
 * 加载失败静默回落文件类型图标。
 */
private fun thumbCategory(file: PanFile): FileCategory? {
    if (file.isFolder) return null
    return fileCategoryOf(file.name).takeIf { it == FileCategory.IMAGE || it == FileCategory.VIDEO }
}

/** Cache identity follows the account and cloud-file version, not a possibly reused signed URL. */
internal fun fileImageCacheKey(
    file: PanFile,
    widthPx: Int,
    original: Boolean = false,
    attempt: Int = 0,
    account: String = AccountStorage.namespace,
): String {
    require(widthPx >= 0 && attempt >= 0)
    val fields = listOf(
        account, file.id, file.name, file.etag, file.size.toString(), file.modifiedAt.toString(),
        file.thumbnail, widthPx.toString(), original.toString(), attempt.toString(),
    )
    val identity = buildString {
        fields.forEach { field -> append(field.length).append(':').append(field).append(';') }
    }
    val raw = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
    val chars = CharArray(raw.size * 2)
    for (i in raw.indices) {
        val b = raw[i].toInt() and 0xFF
        chars[i * 2] = HEX_CHARS[b ushr 4]
        chars[i * 2 + 1] = HEX_CHARS[b and 0x0F]
    }
    val digest = String(chars)
    return "cloud123-image-v1:$digest"
}

fun fileThumbnailUrl(file: PanFile, widthPx: Int): String? {
    val category = thumbCategory(file) ?: return null
    val provided = file.thumbnail
    if (provided.startsWith("https://")) return provided
    val source = file.downloadUrl
    if (!source.startsWith("http")) return null
    val base = source.toHttpUrlOrNull()?.newBuilder()
        ?.setQueryParameter("w", widthPx.toString())
        ?.setQueryParameter("h", if (category == FileCategory.VIDEO) "-1" else "0")
        ?.setQueryParameter("type", if (category == FileCategory.VIDEO) "video" else "jpg")
        ?.setQueryParameter("trade_key", "123pan-thumbnail")
        ?.build()
        ?: return null
    return base.toString()
}

/** 列表/弹层方形缩略图；不合格或失败时显示官方类型图标。 */
@Composable
fun FileRowThumb(
    file: PanFile,
    size: Dp = 44.dp,
    badgeBorderColor: Color = MiuixTheme.colorScheme.surface,
) {
    if (InstallerIcon(file, Modifier.size(size))) return
    val density = LocalDensity.current
    val widthPx = remember(size, density) { (size.value * density.density * 2).toInt().coerceAtLeast(48) }
    val url = remember(file.id, file.name, file.isFolder, file.etag, file.size, file.modifiedAt, file.downloadUrl, file.thumbnail, widthPx) {
        fileThumbnailUrl(file, widthPx)
    }
    if (url == null) {
        FileTypeIcon(file, size, badgeBorderColor = badgeBorderColor)
        return
    }
    val context = LocalContext.current
    val account = AccountStorage.namespace
    val cacheKey = remember(account, file.id, file.name, file.etag, file.size, file.modifiedAt, file.thumbnail, widthPx) {
        fileImageCacheKey(file, widthPx, account = account)
    }
    val userAgent = remember { DeviceIdentity.headers()["user-agent"].orEmpty() }
    val model = remember(file.id, file.name, file.etag, file.size, file.modifiedAt, file.thumbnail, widthPx, url, cacheKey) {
        ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .addHeader("Accept", "*/*")
            .addHeader("Referer", "https://www.123pan.com/")
            .addHeader("User-Agent", userAgent)
            .crossfade(120)
            .build()
    }
    var loaded by remember(model) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size)
            .squircleClip(9.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) FileTypeIcon(file, size, badgeBorderColor = badgeBorderColor)
        AsyncImage(
            model = model,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onSuccess = { loaded = true },
            onError = { loaded = false },
        )
    }
}

/** 平铺封面：图片/视频铺满 16:9，文件夹与其它类型维持原图标布局。 */
@Composable
fun FileCoverVisual(
    file: PanFile,
    iconSize: Dp,
    folderWidth: Dp,
) {
    if (InstallerIcon(file, Modifier.size(iconSize))) return
    if (file.isFolder) {
        FolderIcon(width = folderWidth)
        return
    }
    val density = LocalDensity.current
    val widthPx = remember(density) { (density.density * 360).toInt().coerceAtLeast(240) }
    val url = remember(file.id, file.name, file.isFolder, file.etag, file.size, file.modifiedAt, file.downloadUrl, file.thumbnail, widthPx) {
        fileThumbnailUrl(file, widthPx)
    }
    if (url == null) {
        FileTypeIcon(
            file = file,
            size = iconSize,
            inCover = true,
            badgeBorderColor = MiuixTheme.colorScheme.background,
        )
        return
    }
    val context = LocalContext.current
    val account = AccountStorage.namespace
    val cacheKey = remember(account, file.id, file.name, file.etag, file.size, file.modifiedAt, file.thumbnail, widthPx) {
        fileImageCacheKey(file, widthPx, account = account)
    }
    val userAgent = remember { DeviceIdentity.headers()["user-agent"].orEmpty() }
    val model = remember(file.id, file.name, file.etag, file.size, file.modifiedAt, file.thumbnail, widthPx, url, cacheKey) {
        ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .addHeader("Accept", "*/*")
            .addHeader("Referer", "https://www.123pan.com/")
            .addHeader("User-Agent", userAgent)
            .crossfade(120)
            .build()
    }
    var loaded by remember(model) { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!loaded) {
            FileTypeIcon(
                file = file,
                size = iconSize,
                inCover = true,
                badgeBorderColor = MiuixTheme.colorScheme.background,
            )
        }
        AsyncImage(
            model = model,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onSuccess = { loaded = true },
            onError = { loaded = false },
        )
    }
}

/** 图片预览地址：GIF 保留原图，其余走 w=1920 + h=0 + type=jpg 的服务端缩图。 */
fun filePreviewImageUrl(file: PanFile, widthPx: Int = 1920): String? {
    if (file.isFolder || fileCategoryOf(file.name) != FileCategory.IMAGE) return null
    val source = file.downloadUrl.takeIf { it.startsWith("http") } ?: return null
    if (fileExtOf(file.name) == "gif") return source
    return source.toHttpUrlOrNull()?.newBuilder()
        ?.setQueryParameter("w", widthPx.toString())
        ?.setQueryParameter("h", "0")
        ?.setQueryParameter("type", "jpg")
        ?.setQueryParameter("trade_key", "123pan-thumbnail")
        ?.build()
        ?.toString()
}

/** 未命中/失败时继续使用已有文件类型图标，列表和封面共用缓存。 */
@Composable
private fun InstallerIcon(file: PanFile, modifier: Modifier): Boolean {
    if (!com.cloud123.app.data.InstallerIconRepository.supports(file)) return false
    val image = androidx.compose.runtime.produceState<java.io.File?>(null, file.id, file.name, file.size, file.etag, file.modifiedAt) {
        value = com.cloud123.app.data.InstallerIconRepository.icon(file)
    }.value ?: return false
    coil.compose.AsyncImage(model = image, contentDescription = "安装包图标", modifier = modifier.clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Fit)
    return true
}
