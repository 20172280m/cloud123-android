package com.cloud123.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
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

/** 同一文件的临时地址会变，播放截图、云端缩略图和海报分别缓存，避免互相覆盖。 */
internal class HistoryCoverKeys(provider: CloudProvider, preview: String, legacy: Boolean) {
    private val prefix = "history:${provider.id}:$preview:$legacy"
    val frame = "$prefix:frame"
    val thumbnail = "$prefix:thumbnail"
    val poster = "$prefix:poster"

    fun <T : Any> lookup(authorized: Boolean, read: (String) -> T?): T? =
        read(frame) ?: (if (authorized) read(thumbnail) else null) ?: read(poster)
}

internal fun isHistoryOwnerAuthorized(
    owner: String,
    provider: CloudProvider,
    allowBackground: Boolean,
): Boolean {
    if (AccountStorage.namespace == owner) return true
    return allowBackground && owner.isNotBlank() && AppGraph.verifiedNamespace(provider) == owner
}

internal fun canAdvanceHistoryStage(stage: Int, authorized: Boolean): Boolean =
    stage < 2 || authorized

internal fun findExistingFrameFile(
    framesDir: File,
    file: PanFile,
    candidateOwners: List<String>,
): File? = candidateOwners
    .asSequence()
    .filter { it.isNotBlank() }
    .distinct()
    .map { owner -> File(framesDir, "v2-${previewKey(owner, file)}.jpg") }
    .firstOrNull { it.isFile }

private val coverRequests = Semaphore(3)
private val frameWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
private fun framesDir(context: Context) = File(context.cacheDir, "playback_frames")
private fun frameFile(context: Context, key: String) = File(framesDir(context), "v2-$key.jpg")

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
    val isAuthorized = { isHistoryOwnerAuthorized(owner, provider, allowBackground) }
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
    legacyOwnerLookup: Boolean = false,
) {
    val context = LocalContext.current
    val allowBackground = owner != AccountStorage.namespace
    val isAuthorized = { isHistoryOwnerAuthorized(owner, provider, allowBackground) }
    val validLibraryOwner = owner == "guest" || AccountStorage.NAMESPACE_HEX.matches(owner)
    val id = remember(owner, provider, file) { previewKey(owner, file) }
    val category = fileCategoryOf(file.name)
    val image = category == FileCategory.IMAGE
    if (!image && category != FileCategory.VIDEO) {
        Box(modifier, contentAlignment = Alignment.Center) { FileTypeIcon(file = file, size = 36.dp) }
        return
    }
    val keys = remember(provider, id, legacyOwnerLookup) { HistoryCoverKeys(provider, id, legacyOwnerLookup) }
    val authorized = isAuthorized()
    // 返回首页时在首帧直接绘制 Coil 已解码的图片，不等待磁盘检查和异步加载。
    val frameRevision = frameFile(context, id).lastModified()
    val diskFrame = remember(id, frameRevision) {
        frameFile(context, id).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath)?.takeUnless { bitmap -> bitmap.isRecycled }?.asImageBitmap() }
    }
    if (diskFrame != null) {
        Image(diskFrame, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
        return
    }
    val cached = remember(keys, authorized, context) {
        val memory = context.imageLoader.memoryCache
        keys.lookup(authorized) { key ->
            memory?.get(MemoryCache.Key(key))?.bitmap?.takeUnless { it.isRecycled }?.let { key to it.asImageBitmap() }
        }
    }
    if (cached?.first == keys.frame) {
        Image(cached.second, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
        return
    }
    fun thumbnail(item: PanFile): String? = when {
        item.thumbnail.startsWith("https://") -> item.thumbnail
        item.thumbnail.startsWith("//") -> "https:" + item.thumbnail
        item.thumbnail.startsWith("http://") -> "https://" + item.thumbnail.removePrefix("http://")
        else -> null
    }
        ?: if (provider == CloudProvider.CLOUD123) fileThumbnailUrl(item, 640)?.takeIf { it.startsWith("https://") } else null
    val resolved = remember(keys, authorized) { java.util.concurrent.atomic.AtomicReference<PanFile?>(null) }
    var source by remember(keys, authorized) { mutableStateOf<Any?>(null) }
    var stage by remember(keys, authorized) { mutableIntStateOf(0) }
    var loaded by remember(keys, authorized) { mutableStateOf(false) }
    LaunchedEffect(keys, stage, authorized) {
        // 已有封面时只检查播放期间是否新生成了截图，不再请求网盘。
        if (stage >= 5 || (cached != null && stage > 0)) return@LaunchedEffect
        val candidate: Any? = try { withContext(Dispatchers.IO) {
            when (stage) {
                0 -> frameFile(context, id).takeIf { it.isFile }
                    ?: if (legacyOwnerLookup) {
                        val candidates = listOf(AccountStorage.namespace) + AccountStorage.readyAccounts(context)
                        findExistingFrameFile(framesDir(context), file, candidates)
                    } else null
                1 -> if (isAuthorized()) thumbnail(file) else null
                2 -> if (validLibraryOwner) {
                    AppGraph.mediaLibraryStoreFor(owner).load().firstOrNull { item -> item.files.any { it.id == file.id } }
                        ?.let { it.backdropPath.ifBlank { it.posterPath } }?.takeIf { it.isNotBlank() }?.let { TmdbApi.posterUrl(it, "w780") }
                } else null
                3 -> if (isAuthorized()) resolveHistoryFile(file, owner, provider, allowBackground = allowBackground)?.let { fresh ->
                    resolved.set(fresh)
                    thumbnail(fresh)
                } else null
                else -> {
                    if (!isAuthorized()) return@withContext null
                    val item = resolved.get() ?: return@withContext null
                    if (item.isFolder || !validCloudFileId(item.id, provider)) null
                    else loadSmallPreview(item, owner, provider, frameFile(context, id), image, allowBackground = allowBackground)
                }
            }
        } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        if (candidate != null) {
            if (stage == 0 || stage == 2 || isAuthorized()) {
                source = candidate
            }
        } else if (cached == null && canAdvanceHistoryStage(stage, isAuthorized())) {
            stage++
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!loaded) {
            if (cached != null) Image(cached.second, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else FileTypeIcon(file = file, size = 36.dp)
        }
        source?.let { data ->
            val model = remember(keys, data, stage) {
                val cacheKey = when {
                    data is File -> keys.frame
                    stage == 2 -> keys.poster
                    else -> keys.thumbnail
                }
                ImageRequest.Builder(context).data(data).size(640, 360).memoryCacheKey(cacheKey).apply {
                    if (data is String && stage != 2) diskCacheKey(cacheKey)
                    if (data is String && stage != 2) {
                        when (provider) {
                            CloudProvider.PAN115 -> {
                                addHeader("Referer", Pan115Config.REFERER)
                                addHeader("User-Agent", Pan115Config.USER_AGENT)
                            }
                            CloudProvider.CLOUD123 -> {
                                addHeader("Referer", "https://www.123pan.com/")
                                addHeader("User-Agent", DeviceIdentity.headers()["user-agent"].orEmpty())
                            }
                            CloudProvider.BAIDU -> {
                                AppGraph.baiduHttp.downloadHeaders()
                                    .filterKeys { !it.equals("Cookie", true) || AppGraph.baiduHttp.isBaiduUrl(data) }
                                    .forEach { (k, v) -> addHeader(k, v) }
                            }
                            CloudProvider.QUARK -> {
                                AppGraph.quarkHttp.downloadHeaders()
                                    .filterKeys { !it.equals("Cookie", true) || AppGraph.quarkHttp.isQuarkUrl(data) }
                                    .forEach { (k, v) -> addHeader(k, v) }
                            }
                            else -> Unit
                        }
                    }
                }.build()
            }
            AsyncImage(model = model, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                onSuccess = { loaded = true }, onError = { if (source == data) { source = null; stage++ } })
        }
    }
}
