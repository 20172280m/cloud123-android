package com.cloud123.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.AppGraph
import com.cloud123.app.core.*
import com.cloud123.app.data.TmdbApi
import com.cloud123.app.model.PanFile
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal fun previewKey(account: String, file: PanFile): String {
    val key = listOf(account, file.id, file.etag.ifBlank { file.id }, file.size.toString()).joinToString("\u0000")
    return MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
}

private val coverRequests = Semaphore(3)
private val frameWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
private fun frameFile(context: Context, key: String) = File(context.cacheDir, "playback_frames/v2-$key.jpg")

// 只从播放器已经渲染的画面取一帧，不为列表重新下载视频。
internal fun capturePlaybackCover(context: Context, owner: String, file: PanFile, surface: View?, done: (Boolean) -> Unit) {
    if (surface == null || surface.width <= 0 || surface.height <= 0 || AccountStorage.namespace != owner) return done(false)
    val target = frameFile(context, previewKey(owner, file))
    if (target.isFile) return done(true)
    val w = 432
    val h = (w.toLong() * surface.height / surface.width).toInt().coerceIn(96, 768)
    fun store(bitmap: Bitmap?) {
        if (bitmap == null) return done(false)
        if (!bitmap.hasPreviewDetail()) { bitmap.recycle(); done(false); return }
        done(true)
        frameWrites.launch {
            try {
                val dir = target.parentFile ?: return@launch
                dir.mkdirs()
                val temp = File.createTempFile("thumb", ".tmp", dir)
                try {
                    if (temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }) temp.renameTo(target)
                } finally { temp.delete() }
                dir.listFiles()?.filter { it.extension == "jpg" }?.sortedByDescending { it.lastModified() }?.drop(150)?.forEach { it.delete() }
            } catch (_: Exception) { /* 缓存写入失败不影响播放 */ }
            finally { bitmap.recycle() }
        }
    }
    try {
        when (surface) {
            is TextureView -> store(surface.getBitmap(w, h))
            is SurfaceView -> {
                val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                PixelCopy.request(surface, image, { status ->
                    if (status == PixelCopy.SUCCESS) store(image) else { image.recycle(); done(false) }
                }, Handler(Looper.getMainLooper()))
            }
            else -> done(false)
        }
    } catch (_: Exception) { done(false) }
}

internal fun matchesHistoryFile(file: PanFile, fresh: PanFile): Boolean =
    !fresh.isFolder && !fresh.trashed && file.id == fresh.id &&
        (file.size <= 0L || fresh.size <= 0L || file.size == fresh.size) &&
        (file.etag.isBlank() || file.etag == file.id || fresh.etag.isBlank() || file.etag.equals(fresh.etag, true))

internal suspend fun resolveHistoryFile(
    file: PanFile,
    owner: String,
    provider: CloudProvider,
    allowBackground: Boolean = false,
): PanFile? = coverRequests.withPermit {
    val isActiveOwner = { AccountStorage.namespace == owner }
    val isAuthorized = {
        if (allowBackground && !isActiveOwner()) {
            owner.isNotBlank() && AppGraph.verifiedNamespace(provider) == owner
        } else {
            isActiveOwner()
        }
    }
    if (!isAuthorized() || !validCloudFileId(file.id, provider)) return@withPermit null
    val api = AppGraph.filesFor(provider)
    val fresh = try { api.info(file.id) }
        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    if (!isAuthorized()) return@withPermit null
    if (fresh != null && !matchesHistoryFile(file, fresh)) return@withPermit null
    if (fresh != null && fresh.thumbnail.startsWith("https://")) return@withPermit fresh
    // 部分网盘的单文件详情没有缩略图，目录接口才会返回。只读一页，避免遍历大目录。
    val sibling = if (validCloudFileId(file.parentId, provider, rootAllowed = true)) try {
        api.list(parentId = file.parentId, page = 1).files.firstOrNull { matchesHistoryFile(file, it) }
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null } else null
    if (isAuthorized()) sibling ?: fresh else null
}

@Composable
internal fun HistoryCover(
    file: PanFile,
    modifier: Modifier = Modifier,
    provider: CloudProvider = AccountStorage.provider,
    owner: String = AccountStorage.namespace,
) {
    val context = LocalContext.current
    val allowBackground = owner != AccountStorage.namespace
    val isAuthorized = {
        if (owner == AccountStorage.namespace) true
        else allowBackground && owner.isNotBlank() && AppGraph.verifiedNamespace(provider) == owner
    }
    val id = remember(owner, provider, file) { previewKey(owner, file) }
    val category = fileCategoryOf(file.name)
    val image = category == FileCategory.IMAGE
    fun thumbnail(item: PanFile): String? = when {
        item.thumbnail.startsWith("https://") -> item.thumbnail
        item.thumbnail.startsWith("//") -> "https:" + item.thumbnail
        item.thumbnail.startsWith("http://") -> "https://" + item.thumbnail.removePrefix("http://")
        else -> null
    }
        ?: if (provider == CloudProvider.CLOUD123) fileThumbnailUrl(item, 640)?.takeIf { it.startsWith("https://") } else null
    val resolved = remember(id) { java.util.concurrent.atomic.AtomicReference<PanFile?>(null) }
    var source by remember(id) { mutableStateOf<Any?>(null) }
    var stage by remember(id) { mutableIntStateOf(0) }
    var loaded by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, stage, provider, owner) {
        if (stage >= 5 || (!image && category != FileCategory.VIDEO)) return@LaunchedEffect
        val candidate: Any? = try { withContext(Dispatchers.IO) {
            when (stage) {
                0 -> frameFile(context, id).takeIf { it.isFile }
                1 -> if (isAuthorized()) thumbnail(file) else null
                2 -> if (owner == AccountStorage.namespace) {
                    AppGraph.mediaLibraryStore.load().firstOrNull { item -> item.files.any { it.id == file.id } }
                        ?.let { it.backdropPath.ifBlank { it.posterPath } }?.takeIf { it.isNotBlank() }?.let { TmdbApi.posterUrl(it, "w780") }
                } else null
                3 -> resolveHistoryFile(file, owner, provider, allowBackground = allowBackground)?.let { fresh ->
                    resolved.set(fresh)
                    thumbnail(fresh)
                }
                else -> {
                    if (owner != AccountStorage.namespace) return@withContext null
                    val item = resolved.get() ?: return@withContext null
                    if (item.isFolder || !validCloudFileId(item.id, provider)) null
                    else loadSmallPreview(item, owner, provider, frameFile(context, id), image)
                }
            }
        } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        if (stage == 0 || isAuthorized()) {
            if (candidate == null) stage++ else source = candidate
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!loaded) FileTypeIcon(file = file, size = 36.dp)
        source?.let { data ->
            val model = remember(id, data) {
                ImageRequest.Builder(context).data(data).size(640, 360).apply {
                    if (provider == CloudProvider.PAN115 && data is String && stage != 2) {
                        addHeader("Referer", Pan115Config.REFERER)
                        addHeader("User-Agent", Pan115Config.USER_AGENT)
                    }
                    if (provider == CloudProvider.CLOUD123 && data is String && stage != 2) {
                        addHeader("Referer", "https://www.123pan.com/")
                        addHeader("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
                    }
                }.build()
            }
            AsyncImage(model = model, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                onSuccess = { loaded = true }, onError = { if (source == data) { source = null; stage++ } })
        }
    }
}
