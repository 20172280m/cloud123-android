package com.cloud123.app.data

import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * GitHub Release 更新源。
 *
 * 更新清单和 APK 都只通过这里列出的 GitHub 镜像请求。每次检查会并行请求清单，
 * 有新版本时再对 APK 做一个小范围测速，并按实测结果下载；某个镜像失败会自动换下一个。
 * 清单由 CI 随 Release 一起发布，避免把版本号和 APK 的 SHA-256 分开维护。
 */
class UpdateRepository(
    private val probeClient: OkHttpClient = Http.client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build(),
    private val downloadClient: OkHttpClient = Http.client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    data class Mirror(val name: String, val baseUrl: String) {
        fun proxy(target: String): String = "${baseUrl.trimEnd('/')}/$target"
    }

    /** 一次更新检查中记录的源测速结果，越小越快；Long.MAX_VALUE 表示清单请求失败。 */
    data class MirrorSource(
        val mirror: Mirror,
        val manifestLatencyMs: Long,
        val assetProbeLatencyMs: Long? = null,
        val assetProbeBytesPerSecond: Long? = null,
    ) {
        val isAvailable: Boolean get() = manifestLatencyMs != Long.MAX_VALUE || assetProbeLatencyMs != null
        val displayName: String get() = mirror.name
    }

    data class AppUpdate(
        val versionName: String,
        val versionCode: Long,
        val tag: String,
        val asset: String,
        val sha256: String,
        val sizeBytes: Long,
        val changelog: List<String>,
    ) {
        fun isNewerThan(currentVersionCode: Int, currentVersionName: String): Boolean =
            versionCode > currentVersionCode.toLong() ||
                (versionCode == currentVersionCode.toLong() && compareVersions(versionName, currentVersionName) > 0)
    }

    data class CheckResult(
        val update: AppUpdate?,
        val sources: List<MirrorSource>,
    ) {
        val fastestSource: MirrorSource? get() = sources.firstOrNull { it.isAvailable }
    }

    class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

    /**
     * 从所有镜像取同一份 latest/update.json，取版本号最高的清单，避免某个镜像缓存旧版本。
     * 有新版本时再对 release APK 做 64 KiB 探测，下载顺序以 APK 探测速度为准。
     */
    suspend fun check(currentVersionCode: Int, currentVersionName: String): CheckResult =
        withContext(Dispatchers.IO) {
            val manifestUrl = "$MANIFEST_URL?ts=${System.currentTimeMillis() / CACHE_BUST_INTERVAL_MS}"
            val probes = coroutineScope {
                MIRRORS.map { mirror ->
                    async { requestManifest(mirror, manifestUrl) }
                }.awaitAll().filterNotNull()
            }
            if (probes.isEmpty()) {
                throw UpdateException("所有更新镜像都无法连接")
            }

            val newest = probes.maxWithOrNull(Comparator { left, right ->
                val codeResult = left.update.versionCode.compareTo(right.update.versionCode)
                if (codeResult != 0) codeResult
                else compareVersions(left.update.versionName, right.update.versionName)
            }) ?: throw UpdateException("更新清单为空")
            val update = newest.update.takeIf { it.isNewerThan(currentVersionCode, currentVersionName) }

            val manifestSources = MIRRORS.map { mirror ->
                probes.firstOrNull { it.mirror == mirror }?.let {
                    MirrorSource(mirror, it.latencyMs)
                } ?: MirrorSource(mirror, Long.MAX_VALUE)
            }

            val sources = if (update == null) {
                manifestSources.sortedWith(compareBy<MirrorSource> { it.manifestLatencyMs })
            } else {
                rankAssetSources(update, manifestSources)
            }
            CheckResult(update, sources)
        }

    /** 按测速后的顺序尝试下载，下载完成前不会替换正式文件。 */
    suspend fun download(
        update: AppUpdate,
        sources: List<MirrorSource>,
        destination: File,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        require(update.sha256.matches(SHA256_PATTERN)) { "更新清单没有有效的 APK SHA-256" }
        require(update.sizeBytes in 1..MAX_APK_BYTES) { "更新清单没有有效的 APK 大小" }
        // mkdirs() 在目录已存在时也返回 false，不能用返回值判断成败。
        val updateDir = destination.parentFile
        require(updateDir != null && (updateDir.isDirectory || updateDir.mkdirs())) { "无法创建更新目录" }

        val orderedMirrors = (sources.map { it.mirror } + MIRRORS)
            .distinctBy { it.baseUrl }
        var lastError: Throwable? = null
        for (mirror in orderedMirrors) {
            currentCoroutineContext().ensureActive()
            val part = File(destination.parentFile, ".${destination.name}.${mirror.name}.part")
            runCatching { part.delete() }
            try {
                downloadFromMirror(mirror, update, part, onProgress)
                if (destination.exists()) destination.delete()
                require(part.renameTo(destination)) { "无法保存 APK 文件" }
                return@withContext destination
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                part.delete()
                throw cancel
            } catch (error: Exception) {
                part.delete()
                lastError = error
            }
        }
        throw UpdateException("所有镜像下载失败：${lastError?.message ?: "未知错误"}", lastError)
    }

    private suspend fun requestManifest(mirror: Mirror, manifestUrl: String): ManifestProbe? {
        val started = System.nanoTime()
        return try {
            val request = Request.Builder()
                .url(mirror.proxy(manifestUrl))
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "identity")
                .build()
            val update = CancellableHttp.use(probeClient.newCall(request)) { response, _ ->
                if (!response.isSuccessful) throw UpdateException("HTTP ${response.code}")
                val body = response.body ?: throw UpdateException("更新清单为空")
                if (body.contentLength() > MAX_MANIFEST_BYTES) throw UpdateException("更新清单过大")
                val text = body.string()
                if (text.toByteArray(Charsets.UTF_8).size > MAX_MANIFEST_BYTES) throw UpdateException("更新清单过大")
                parseManifest(text)
            }
            ManifestProbe(mirror, update, elapsedMillis(started))
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun rankAssetSources(
        update: AppUpdate,
        manifestSources: List<MirrorSource>,
    ): List<MirrorSource> {
        val probes = coroutineScope {
            MIRRORS.map { mirror ->
                async { probeAsset(mirror, update) }
            }.awaitAll().filterNotNull()
        }
        if (probes.isEmpty()) {
            return manifestSources.sortedWith(compareBy<MirrorSource> { it.manifestLatencyMs })
        }
        val byMirror = probes.associateBy { it.mirror }
        return MIRRORS.map { mirror ->
            byMirror[mirror] ?: manifestSources.first { it.mirror == mirror }
        }.sortedWith(
            compareBy<MirrorSource> { it.assetProbeLatencyMs == null }
                .thenByDescending { it.assetProbeBytesPerSecond ?: 0L }
                .thenBy { it.assetProbeLatencyMs ?: Long.MAX_VALUE }
                .thenBy { it.manifestLatencyMs },
        )
    }

    private suspend fun probeAsset(mirror: Mirror, update: AppUpdate): MirrorSource? {
        val started = System.nanoTime()
        return try {
            val request = Request.Builder()
                .url(mirror.proxy(releaseAssetUrl(update)))
                .header("Range", "bytes=0-${ASSET_PROBE_BYTES - 1}")
                .header("Accept", "application/vnd.android.package-archive")
                .header("Accept-Encoding", "identity")
                .build()
            val bytes = CancellableHttp.use(probeClient.newCall(request)) { response, job ->
                if (!response.isSuccessful) throw UpdateException("HTTP ${response.code}")
                val body = response.body ?: throw UpdateException("APK 响应为空")
                val input = body.byteStream()
                val buffer = ByteArray(16 * 1024)
                var count = 0
                while (count < ASSET_PROBE_BYTES) {
                    job.ensureActive()
                    val read = input.read(buffer, 0, minOf(buffer.size, ASSET_PROBE_BYTES - count))
                    if (read < 0) break
                    if (read == 0) continue
                    count += read
                }
                count
            }
            if (bytes <= 0) throw UpdateException("APK 没有数据")
            val elapsed = elapsedMillis(started).coerceAtLeast(1L)
            MirrorSource(
                mirror = mirror,
                manifestLatencyMs = Long.MAX_VALUE,
                assetProbeLatencyMs = elapsed,
                assetProbeBytesPerSecond = bytes * 1000L / elapsed,
            )
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun downloadFromMirror(
        mirror: Mirror,
        update: AppUpdate,
        part: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val request = Request.Builder()
            .url(mirror.proxy(releaseAssetUrl(update)))
            .header("Accept", "application/vnd.android.package-archive")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-cache")
            .build()
        CancellableHttp.use(downloadClient.newCall(request)) { response, job ->
            if (!response.isSuccessful) throw UpdateException("${mirror.name} 返回 HTTP ${response.code}")
            val body = response.body ?: throw UpdateException("${mirror.name} 返回空 APK")
            if (body.contentLength() > MAX_APK_BYTES) throw UpdateException("APK 超过大小限制")
            if (body.contentLength() > 0 && body.contentLength() != update.sizeBytes) {
                throw UpdateException("${mirror.name} 返回的 APK 大小不符")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            onProgress(0L, update.sizeBytes)
            FileOutputStream(part, false).use { output ->
                val input = body.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    job.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    downloaded += read
                    if (downloaded > MAX_APK_BYTES || downloaded > update.sizeBytes) {
                        throw UpdateException("APK 大小超过清单声明")
                    }
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    onProgress(downloaded, update.sizeBytes)
                }
                output.fd.sync()
            }
            require(downloaded == update.sizeBytes) { "下载不完整：${downloaded}/${update.sizeBytes}" }
            val actual = digest.digest().toHex()
            require(actual.equals(update.sha256, ignoreCase = true)) { "APK SHA-256 校验失败" }
        }
    }

    private data class ManifestProbe(val mirror: Mirror, val update: AppUpdate, val latencyMs: Long)

    companion object {
        const val OWNER = "20172280m"
        const val REPOSITORY = "cloud123-android"
        const val MANIFEST_URL = "https://github.com/$OWNER/$REPOSITORY/releases/latest/download/update.json"
        const val RELEASE_URL_PREFIX = "https://github.com/$OWNER/$REPOSITORY/releases/download/"

        // 顺序只是初始候选顺序，实际使用顺序由每次请求的测速结果决定。
        val MIRRORS: List<Mirror> = listOf(
            Mirror("gh.dpik.top", "https://gh.dpik.top"),
            Mirror("gh-proxy.com", "https://gh-proxy.com"),
            Mirror("hk.gh-proxy.com", "https://hk.gh-proxy.com"),
            Mirror("edgeone.gh-proxy.com", "https://edgeone.gh-proxy.com"),
        )

        private const val CACHE_BUST_INTERVAL_MS = 60_000L
        private const val MAX_MANIFEST_BYTES = 512 * 1024L
        private const val MAX_APK_BYTES = 200L * 1024L * 1024L
        private const val ASSET_PROBE_BYTES = 64 * 1024
        private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")
        private val SAFE_SEGMENT = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

        /** 供测试和发布脚本复用的清单解析器；未知字段会被忽略。 */
        fun parseManifest(raw: String): AppUpdate {
            val root = JSONObject(raw.removePrefix("\uFEFF").trim())
            val versionName = root.optString("versionName", "").trim()
            val versionCode = root.optLong("versionCode", 0L)
            val tag = root.optString("tag", "").trim()
            val asset = root.optString("asset", "").trim()
            val sha256 = root.optString("sha256", "").trim()
            val sizeBytes = root.optLong("size", root.optLong("sizeBytes", 0L))
            require(versionName.isNotEmpty() && versionName.length <= 64) { "更新版本号无效" }
            require(versionCode in 1..Int.MAX_VALUE.toLong()) { "更新版本编码无效" }
            require(SAFE_SEGMENT.matches(tag)) { "更新标签无效" }
            require(SAFE_SEGMENT.matches(asset) && asset.lowercase(Locale.ROOT).endsWith(".apk")) { "APK 文件名无效" }
            require(sha256.isEmpty() || SHA256_PATTERN.matches(sha256)) { "APK SHA-256 无效" }
            require(sizeBytes in 0..MAX_APK_BYTES) { "APK 大小无效" }
            return AppUpdate(
                versionName = versionName,
                versionCode = versionCode,
                tag = tag,
                asset = asset,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                changelog = changelog(root),
            )
        }

        fun releaseAssetUrl(update: AppUpdate): String =
            "$RELEASE_URL_PREFIX${update.tag}/${update.asset}"

        /** 比较数字版本段，非数字后缀按字符串稳定比较。 */
        fun compareVersions(left: String, right: String): Int {
            val leftParts = left.trim().split('.', '-', '_')
            val rightParts = right.trim().split('.', '-', '_')
            val count = max(leftParts.size, rightParts.size)
            for (index in 0 until count) {
                val a = leftParts.getOrNull(index).orEmpty()
                val b = rightParts.getOrNull(index).orEmpty()
                val numericA = a.toLongOrNull()
                val numericB = b.toLongOrNull()
                val result = when {
                    numericA != null && numericB != null -> numericA.compareTo(numericB)
                    numericA != null -> 1
                    numericB != null -> -1
                    else -> a.compareTo(b, ignoreCase = true)
                }
                if (result != 0) return result
            }
            return 0
        }

        private fun changelog(root: JSONObject): List<String> {
            val result = mutableListOf<String>()
            val array = root.optJSONArray("changelog")
            if (array != null) {
                repeat(minOf(array.length(), 32)) { index ->
                    array.optString(index, "").trim().takeIf { it.isNotEmpty() }?.let { result += it.take(500) }
                }
            } else {
                root.optString("changelog", root.optString("notes", ""))
                    .trim()
                    .split('\n')
                    .map { it.trim().removePrefix("-").trim() }
                    .filter { it.isNotEmpty() }
                    .take(32)
                    .forEach { result += it.take(500) }
            }
            return result
        }

        private fun elapsedMillis(started: Long): Long =
            ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
    }
}
