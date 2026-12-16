package com.cloud123.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 从安装包按 Range 读取资源；不安装、不调用包内类，不请求安装权限。 */
object InstallerIconRepository {
    private val slots = Semaphore(2)
    private val cacheLock = Any()
    private val epoch = java.util.concurrent.atomic.AtomicLong()
    fun clearSession() = synchronized(cacheLock) {
        epoch.incrementAndGet()
        synchronized(failed) { failed.clear() }
        File(AppGraph.appContext.cacheDir, "installer-icons").listFiles()?.forEach { it.delete() }
    }
    private val failed = linkedMapOf<String, Long>()
    private const val TTL = 30 * 60 * 1000L
    private const val FAIL_TTL = 10 * 60 * 1000L
    private const val MAX_ICON_BYTES = 8 * 1024 * 1024
    fun supports(file: PanFile) = file.id.isNotEmpty() && file.name.substringAfterLast('.', "").lowercase().let {
        if (file.isFolder) it == "app" else it in setOf("apk", "ipa", "hap", "exe", "msi", "app")
    }

    suspend fun icon(file: PanFile): File? {
        if (!supports(file)) return null
        val generation = epoch.get()
        val session = AppGraph.auth.loginUuid()
        return slots.withPermit {
            withContext(Dispatchers.IO) {
                if (generation != epoch.get() || session != AppGraph.auth.loginUuid()) throw CancellationException("图标所属会话已变化")
                val key = "v3|$session|${file.id}|${file.size}|${file.etag}|${file.modifiedAt}"
                val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
                val dir = File(AppGraph.appContext.cacheDir, "installer-icons").apply { mkdirs() }
                val target = File(dir, "$hash.png")
                val now = System.currentTimeMillis()
                if (target.isFile && now - target.lastModified() in 0..TTL) return@withContext target
                synchronized(failed) { failed[key]?.takeIf { now - it in 0..FAIL_TTL } }?.let { return@withContext null }
                try {
                    val raw = if (file.isFolder) appFolderIcon(file) else {
                    val url = file.downloadUrl.takeIf(MediaSourceRepository::isDirectMediaUrl) ?: MediaSourceRepository.downloadInfo(file)
                    suspend fun read(entry: RemoteZip.Entry, limit: Int = MAX_ICON_BYTES): ByteArray = RemoteZip.readBytes(url, entry, limit) ?: error("无法读取图标资源")
                    suspend fun entries(): List<RemoteZip.Entry> {
                        val listing = RemoteZip.entries(url, 100_000)
                        require(listing.complete) {
                            if (listing.truncated) "安装包目录超过100000项上限，未完整扫描" else "无法完整读取安装包目录"
                        }
                        return listing.entries
                    }
                    val ext = file.name.substringAfterLast('.').lowercase()
                    when (ext) {
                        "exe", "msi" -> {
                            val reader = InstallerRangeReader(file.size, { start, end -> RemoteZip.resourceRange(url, start, end) })
                            if (ext == "exe") WindowsInstallerIcons.executable(reader) else WindowsInstallerIcons.msi(reader)
                        }
                        "app" -> {
                            val entries = entries()
                            val plist = MacInstallerIconPlan.plist(entries)
                            val declaration = plist?.let { read(it, 2 * 1024 * 1024) }
                            read(MacInstallerIconPlan.icon(entries, plist, declaration) ?: error("macOS应用包没有可用图标"))
                        }
                        "apk" -> {
                            val entries = entries()
                            val manifest = entries.firstOrNull { it.name == "AndroidManifest.xml" } ?: error("APK 缺少清单")
                            val ids = AndroidIconResources.references(read(manifest), "application", setOf("icon", "roundIcon"))
                            val resources = entries.firstOrNull { it.name == "resources.arsc" } ?: error("APK 缺少资源表")
                            val table = read(resources, 32 * 1024 * 1024)
                            var found: ByteArray? = null
                            for (id in ids) {
                                for (candidate in AndroidIconResources.candidates(table, id)) {
                                    val entry = entries.firstOrNull { it.name == candidate.path } ?: continue
                                    if (entry.name.endsWith(".xml", true)) {
                                        val foreground = AndroidIconResources.references(read(entry), "foreground", setOf("drawable"))
                                        for (ref in foreground) {
                                            val bitmap = AndroidIconResources.candidates(table, ref).firstOrNull { !it.path.endsWith(".xml", true) } ?: continue
                                            val image = entries.firstOrNull { it.name == bitmap.path } ?: continue
                                            found = read(image); break
                                        }
                                    } else found = read(entry)
                                    if (found != null) break
                                }
                                if (found != null) break
                            }
                            found ?: error("没有可解码的 APK 图标")
                        }
                        "ipa" -> read(InstallerIconPlan.ipa(entries()) ?: error("IPA 未找到 PNG 图标"))
                        else -> {
                            val entries = entries()
                            val module = entries.firstOrNull { it.name == "module.json" } ?: error("HAP 缺少 module.json")
                            read(InstallerIconPlan.hap(entries, read(module, 2 * 1024 * 1024).toString(Charsets.UTF_8)) ?: error("HAP 未找到图标"))
                        }
                    }
                    }
                    val bytes = InstallerImages.normalize(raw)
                    // 解码前先检查尺寸，再下采样，避免小体积恶意图片触发大分配。
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    require(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384) { "图标尺寸无效" }
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 256) inSampleSize *= 2
                    }
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("图标格式不受支持")
                    val temp = try { File.createTempFile("$hash-", ".tmp", dir) }
                        catch (error: Exception) { bitmap.recycle(); throw error }
                    try {
                        try { temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
                        finally { bitmap.recycle() }
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        synchronized(cacheLock) {
                            if (generation != epoch.get() || session != AppGraph.auth.loginUuid()) throw CancellationException("图标所属会话已变化")
                            check(temp.renameTo(target)) { "无法保存图标缓存" }
                            dir.listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() }?.drop(256)?.forEach { it.delete() }
                        }
                        target
                    } finally { temp.delete() }
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) {
                    synchronized(failed) {
                        if (generation != epoch.get()) return@synchronized
                        if (failed.size >= 64) failed.remove(failed.keys.first())
                        failed[key] = now
                    }
                    null
                }
            }
        }
    }
    private suspend fun appFolderIcon(folder: PanFile): ByteArray {
        var listed = 0
        suspend fun children(parent: PanFile): List<PanFile> {
            val result = mutableListOf<PanFile>(); val pages = mutableSetOf<Int>(); var page = 1
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                require(pages.add(page) && pages.size <= 100) { "应用包目录分页异常或过大" }
                val batch = AppGraph.files.list(parent.id, page, com.cloud123.app.model.SortKey.NAME, true)
                listed += batch.files.size; require(listed <= 20_000) { "应用包目录过大" }
                result += batch.files
                if (!batch.hasMore) break
                page = batch.nextPage
            }
            return result
        }
        val contents = children(folder).firstOrNull { it.isFolder && it.name.equals("Contents", true) } ?: error("应用包缺少Contents目录")
        val entries = children(contents)
        val resources = entries.firstOrNull { it.isFolder && it.name.equals("Resources",true) } ?: error("应用包缺少Resources目录")
        suspend fun read(file: PanFile, max: Int): ByteArray {
            require(file.size in 1..max.toLong()) { "应用包资源过大或为空" }
            val url = file.downloadUrl.takeIf(MediaSourceRepository::isDirectMediaUrl) ?: MediaSourceRepository.downloadInfo(file)
            return RemoteZip.resourceRange(url,0,file.size-1)
        }
        val plist = entries.firstOrNull { !it.isFolder && it.name.equals("Info.plist",true) }
        val names = if(plist!=null) runCatching { PlistIconNames.read(read(plist,2*1024*1024)) }.getOrElse { error ->
            if(error is CancellationException) throw error
            emptyList()
        } else emptyList()
        val images = children(resources).filter { !it.isFolder }
        val aliases = (names+listOf("AppIcon","Icon")).flatMap { name ->
            if(name.endsWith(".png",true) || name.endsWith(".icns",true)) listOf(name) else listOf("$name.icns","$name.png",name)
        }
        val image = aliases.firstNotNullOfOrNull { name -> images.firstOrNull { it.name.equals(name,true) } }
            ?: images.filter { it.name.endsWith(".icns",true) }.minWithOrNull(compareBy<PanFile> { it.name.length }.thenBy { it.name })
            ?: error("应用包Resources没有可用图标")
        return read(image,MAX_ICON_BYTES)
    }

}

/** 基于鸿蒙 AppIconPlan 的候选优先级；不把猜测的文件名当成 Manifest 声明。 */
object InstallerIconPlan {
    private val ipaNames = listOf("appicon60x60@3x.png", "appicon83.5x83.5@2x.png", "appicon76x76@2x~ipad.png", "appicon72x72@2x~ipad.png", "appicon60x60@2x.png", "appicon512@2x.png", "appicon512.png", "appicon50x50@2x.png", "appicon40x40@2x.png", "appicon29x29@2x.png", "appicon20x20@2x.png", "appicon@2x.png", "appicon.png", "appicon~ipad.png", "itunesartwork@2x", "itunesartwork", "icon@2x.png", "icon.png")
    fun ipa(entries: List<RemoteZip.Entry>): RemoteZip.Entry? {
        val candidates = entries.mapNotNull { entry -> Regex("^payload/[^/]+\\.app/([^/]+)$").matchEntire(entry.name.lowercase())?.let { it.groupValues[1] to entry } }
        return ipaNames.firstNotNullOfOrNull { name -> candidates.firstOrNull { it.first == name }?.second }
    }
    fun hap(entries: List<RemoteZip.Entry>, moduleJson: String): RemoteZip.Entry? {
        val root = JSONObject(moduleJson)
        val module = root.optJSONObject("module")
        val names = linkedSetOf<String>()
        fun add(value: String?) { if (value?.startsWith("\$media:") == true) names += value.substring(7) }
        add(root.optJSONObject("app")?.optString("icon")); add(module?.optString("icon"))
        module?.optJSONArray("abilities")?.let { rows -> repeat(rows.length()) { add(rows.optJSONObject(it)?.optString("icon")) } }
        names += listOf("app_icon", "icon")
        return names.firstNotNullOfOrNull { name ->
            entries.filter { it.name.startsWith("resources/base/media/$name.") && it.name.substringAfterLast('.').lowercase() in setOf("png", "webp", "jpg", "jpeg") }.minByOrNull { it.name }
        }
    }
}
