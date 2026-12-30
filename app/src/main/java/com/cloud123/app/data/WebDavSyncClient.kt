package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.BuildConfig
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Http
import com.cloud123.app.core.WebDavSyncConfig
import com.cloud123.app.core.WebDavSyncConfigStore
import com.cloud123.app.core.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class RemoteBackupEntry(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

data class WebDavUploadResult(
    val fileName: String,
    val sizeBytes: Long,
    val prunedCount: Int,
)

/**
 * 通用 WebDAV 备份同步客户端（兼容 123 云盘 WebDAV、飞牛 NAS、Alist / OpenList、群晖、坚果云等）：
 * - 禁用自动跨域重定向，避免 Basic 凭证泄露至其他域名；
 * - PROPFIND XML 解析禁用外部实体与 DTD（防 XXE）；
 * - 仅自动清理符合 yunhe-backup-YYYYMMDD-HHmmss.json 命名规则的旧快照。
 */
class WebDavSyncClient(
    baseClient: OkHttpClient = Http.client,
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun testConnection(config: WebDavSyncConfig): Int = withContext(Dispatchers.IO) {
        ensureDirectory(config)
        listBackups(config).size
    }

    private fun executeSameOrigin(request: Request): okhttp3.Response {
        var current = request
        repeat(3) { hop ->
            val response = client.newCall(current).execute()
            if (response.code !in setOf(301, 302, 307, 308) || hop == 2) return response
            val location = response.header("Location")?.trim().orEmpty()
            val target = if (location.isNotEmpty()) current.url.resolve(location) else null
            if (target == null ||
                !target.scheme.equals(current.url.scheme, ignoreCase = true) ||
                !target.host.equals(current.url.host, ignoreCase = true) ||
                target.port != current.url.port
            ) {
                return response
            }
            response.close()
            current = current.newBuilder().url(target).build()
        }
        error("WebDAV 重定向次数过多")
    }

    suspend fun ensureDirectory(config: WebDavSyncConfig) = withContext(Dispatchers.IO) {
        val base = requireBaseUrl(config)
        val segments = pathSegments(config.remoteDir)
        val auth = authHeader(config)
        var current = base
        for (segment in segments) {
            current = current.newBuilder().addPathSegment(segment).build()
            val collectionUrl = withTrailingSlash(current)
            val probeReq = Request.Builder()
                .url(collectionUrl)
                .header("Authorization", auth)
                .header("User-Agent", USER_AGENT)
                .header("Depth", "0")
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                .build()
            val probeCode = executeSameOrigin(probeReq).use { it.code }
            if (probeCode in setOf(200, 207)) continue
            if (probeCode == 401) throw ApiException("WebDAV 账号或密码错误（401）", 401)
            if (probeCode == 403) throw ApiException("无权限访问该目录，请检查 WebDAV 权限（403）", 403)

            val mkcolReq = Request.Builder()
                .url(collectionUrl)
                .header("Authorization", auth)
                .header("User-Agent", USER_AGENT)
                .method("MKCOL", null)
                .build()
            executeSameOrigin(mkcolReq).use { resp ->
                when (resp.code) {
                    in 200..299, 405 -> Unit // 405 通常表示目录已存在
                    401 -> throw ApiException("WebDAV 账号或密码错误（401）", 401)
                    403 -> throw ApiException("没有写入权限，请确认 123 WebDAV 为读写权限（403）", 403)
                    409 -> throw ApiException("父目录不存在或冲突，请检查远端目录路径（409）", 409)
                    507 -> throw ApiException("WebDAV 存储空间不足（507）", 507)
                    else -> throw ApiException("创建远端备份目录失败（HTTP ${resp.code}）", resp.code)
                }
            }
        }
    }

    suspend fun listBackups(config: WebDavSyncConfig): List<RemoteBackupEntry> = withContext(Dispatchers.IO) {
        val dirUrl = withTrailingSlash(buildDirUrl(config))
        val request = Request.Builder()
            .url(dirUrl)
            .header("Authorization", authHeader(config))
            .header("User-Agent", USER_AGENT)
            .header("Depth", "1")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .build()
        val xml = executeSameOrigin(request).use { resp ->
            when (resp.code) {
                200, 207 -> resp.body?.string().orEmpty()
                401 -> throw ApiException("WebDAV 账号或密码错误（401）", 401)
                403 -> throw ApiException("没有访问权限，请确认 WebDAV 账号权限（403）", 403)
                404 -> return@withContext emptyList()
                else -> throw ApiException("读取远端备份列表失败（HTTP ${resp.code}）", resp.code)
            }
        }
        try {
            parsePropfindXml(xml, dirUrl.encodedPath)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: ApiException) {
            throw err
        } catch (err: Exception) {
            throw ApiException("WebDAV 目录响应解析失败：${err.javaClass.simpleName}").apply { initCause(err) }
        }
    }

    suspend fun uploadBackup(
        config: WebDavSyncConfig,
        jsonText: String,
        fileName: String = generateBackupFileName(),
    ): WebDavUploadResult = withContext(Dispatchers.IO) {
        require(validBackupFileName(fileName)) { "备份文件名无效" }
        val payload = jsonText.toByteArray(StandardCharsets.UTF_8)
        require(payload.size <= BackupStore.MAX_BACKUP_BYTES) { "备份数据超过 32 MB 上限" }
        ensureDirectory(config)
        val fileUrl = buildFileUrl(config, fileName)
        val request = Request.Builder()
            .url(fileUrl)
            .header("Authorization", authHeader(config))
            .header("User-Agent", USER_AGENT)
            .put(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeSameOrigin(request).use { resp ->
            when (resp.code) {
                in 200..299 -> Unit
                401 -> throw ApiException("WebDAV 账号或密码错误（401）", 401)
                403 -> throw ApiException("无写入权限，请确认 123 WebDAV 为读写权限（403）", 403)
                507 -> throw ApiException("WebDAV 存储空间不足（507）", 507)
                else -> throw ApiException("上传备份失败（HTTP ${resp.code}）", resp.code)
            }
        }
        var pruned = 0
        runCatching {
            val all = listBackups(config).filter { AUTO_BACKUP_FILE_REGEX.matches(it.name) }
            val keep = config.keepCount.coerceIn(3, 50)
            if (all.size > keep) {
                all.drop(keep).forEach { old ->
                    runCatching { deleteBackup(config, old) }.onSuccess { pruned++ }
                }
            }
        }
        WebDavUploadResult(fileName = fileName, sizeBytes = payload.size.toLong(), prunedCount = pruned)
    }

    suspend fun downloadBackup(config: WebDavSyncConfig, entry: RemoteBackupEntry): String = withContext(Dispatchers.IO) {
        require(validBackupFileName(entry.name)) { "备份文件名无效" }
        val fileUrl = buildFileUrl(config, entry.name)
        val request = Request.Builder()
            .url(fileUrl)
            .header("Authorization", authHeader(config))
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        executeSameOrigin(request).use { resp ->
            when (resp.code) {
                200 -> {
                    val stream = resp.body?.byteStream() ?: throw ApiException("远端备份文件内容为空")
                    BoundedInput.read(stream, BackupStore.MAX_BACKUP_BYTES.toLong()).toString(StandardCharsets.UTF_8)
                }
                401 -> throw ApiException("WebDAV 账号或密码错误（401）", 401)
                403 -> throw ApiException("无读取权限（403）", 403)
                404 -> throw ApiException("远端备份文件不存在或已被删除（404）", 404)
                else -> throw ApiException("下载备份失败（HTTP ${resp.code}）", resp.code)
            }
        }
    }

    suspend fun deleteBackup(config: WebDavSyncConfig, entry: RemoteBackupEntry) = withContext(Dispatchers.IO) {
        require(validBackupFileName(entry.name)) { "备份文件名无效" }
        val fileUrl = buildFileUrl(config, entry.name)
        val request = Request.Builder()
            .url(fileUrl)
            .header("Authorization", authHeader(config))
            .header("User-Agent", USER_AGENT)
            .delete()
            .build()
        executeSameOrigin(request).use { resp ->
            when (resp.code) {
                in 200..299, 404 -> Unit
                401 -> throw ApiException("WebDAV 账号或密码错误（401）", 401)
                403 -> throw ApiException("无删除权限（403）", 403)
                else -> throw ApiException("删除远端备份失败（HTTP ${resp.code}）", resp.code)
            }
        }
    }

    suspend fun tryAutoBackupIfDue(context: Context, account: String = AccountStorage.namespace) {
        val config = WebDavSyncConfigStore.load() ?: return
        if (!config.autoBackup || !config.isReady) return
        val meta = WebDavSyncConfigStore.loadMeta()
        val now = System.currentTimeMillis()
        if (meta.lastSyncAt > 0L && now - meta.lastSyncAt < AUTO_BACKUP_INTERVAL_MS) return
        if (!autoSyncInFlight.compareAndSet(false, true)) return
        try {
            val json = withContext(Dispatchers.IO) { BackupStore.export(context, account, includeAllAccounts = true) }
            val result = uploadBackup(config, json)
            WebDavSyncConfigStore.recordSyncSuccess("自动备份成功 · ${formatSize(result.sizeBytes)}")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            WebDavSyncConfigStore.recordSyncError("自动备份失败：${error.message ?: "网络异常"}")
        } finally {
            autoSyncInFlight.set(false)
        }
    }

    companion object {
        const val AUTO_BACKUP_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val USER_AGENT = "YunheAndroid/${BuildConfig.VERSION_NAME}"
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val autoSyncInFlight = AtomicBoolean(false)

        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:displayname/>
    <D:getcontentlength/>
    <D:getlastmodified/>
    <D:resourcetype/>
  </D:prop>
</D:propfind>"""

        internal val AUTO_BACKUP_FILE_REGEX = Regex("""^yunhe-backup-\d{8}-\d{6}\.json$""")
        private val UNSAFE_XML_DECL_REGEX = Regex("""<!\s*(DOCTYPE|ENTITY)\b""", RegexOption.IGNORE_CASE)

        fun generateBackupFileName(nowMs: Long = System.currentTimeMillis()): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(nowMs))
            return "yunhe-backup-$stamp.json"
        }

        internal fun validBackupFileName(name: String): Boolean =
            name.isNotBlank() &&
                name.endsWith(".json", ignoreCase = true) &&
                !name.contains('/') &&
                !name.contains('\\') &&
                !name.contains("..")

        private fun authHeader(config: WebDavSyncConfig): String =
            Credentials.basic(config.username, config.password, StandardCharsets.UTF_8)

        private fun requireBaseUrl(config: WebDavSyncConfig): HttpUrl {
            val url = config.serverUrl.trim().trimEnd('/').toHttpUrlOrNull()
                ?: throw IllegalArgumentException("WebDAV 服务器地址格式无效")
            require(url.scheme == "http" || url.scheme == "https") { "仅支持 http:// 或 https:// 地址" }
            return url
        }

        internal fun pathSegments(remoteDir: String): List<String> =
            WebDavSyncConfigStore.normalizeRemoteDir(remoteDir)
                .split('/')
                .filter { it.isNotEmpty() }

        internal fun buildDirUrl(config: WebDavSyncConfig): HttpUrl {
            val builder = requireBaseUrl(config).newBuilder()
            pathSegments(config.remoteDir).forEach { builder.addPathSegment(it) }
            return builder.build()
        }

        internal fun buildFileUrl(config: WebDavSyncConfig, fileName: String): HttpUrl =
            buildDirUrl(config).newBuilder().addPathSegment(fileName).build()

        private fun withTrailingSlash(url: HttpUrl): HttpUrl {
            if (url.encodedPath.endsWith('/')) return url
            return url.newBuilder().addPathSegment("").build()
        }

        internal fun parsePropfindXml(xml: String, collectionEncodedPath: String): List<RemoteBackupEntry> {
            val cleaned = xml.removePrefix("\uFEFF").trim()
            if (cleaned.isEmpty()) return emptyList()
            require(!UNSAFE_XML_DECL_REGEX.containsMatchIn(cleaned)) { "WebDAV 响应包含不安全的 XML 声明" }
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
                // Android libcore's DocumentBuilderFactoryImpl throws UnsupportedOperationException on setXIncludeAware.
                runCatching { isXIncludeAware = false }
                runCatching { isExpandEntityReferences = false }
            }
            val builder = factory.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> InputSource(StringReader("")) }
            }
            val doc = builder.parse(InputSource(StringReader(cleaned)))
            val normCollection = decodeNormalizedPath(collectionEncodedPath)
            val nodes = doc.documentElement.childNodes
            val results = mutableListOf<RemoteBackupEntry>()
            val seen = mutableSetOf<String>()
            for (i in 0 until nodes.length) {
                val response = nodes.item(i) as? Element ?: continue
                if (!localNameEquals(response, "response")) continue
                val href = childText(response, "href").trim()
                val prop = findProp(response) ?: continue
                val isCollection = findChild(prop, "resourcetype")?.let { rt ->
                    hasChildNamed(rt, "collection")
                } == true
                if (isCollection) continue

                val rawHrefPath = runCatching {
                    if (href.startsWith("http://", true) || href.startsWith("https://", true)) {
                        href.toHttpUrlOrNull()?.encodedPath.orEmpty()
                    } else href
                }.getOrDefault(href)
                val hrefPath = decodeNormalizedPath(rawHrefPath)
                if (hrefPath == normCollection) continue

                val decodedHrefName = hrefPath.substringAfterLast('/')
                val displayName = childText(prop, "displayname").trim()
                val name = when {
                    validBackupFileName(decodedHrefName) -> decodedHrefName
                    validBackupFileName(displayName) -> displayName
                    else -> continue
                }
                if (!seen.add(name)) continue
                val sizeBytes = childText(prop, "getcontentlength").trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                val lastModMs = parseHttpDate(childText(prop, "getlastmodified").trim())
                results += RemoteBackupEntry(name = name, sizeBytes = sizeBytes, lastModifiedMs = lastModMs)
            }
            return results.sortedWith(
                compareByDescending<RemoteBackupEntry> { it.lastModifiedMs }
                    .thenByDescending { it.name },
            )
        }

        private fun decodeNormalizedPath(raw: String): String =
            runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }
                .getOrDefault(raw)
                .trimEnd('/')
                .ifEmpty { "/" }

        private fun localNameEquals(node: Node, expected: String): Boolean {
            val local = node.localName ?: node.nodeName.substringAfter(':')
            return local.equals(expected, ignoreCase = true)
        }

        private fun findChild(parent: Element, localName: String): Element? {
            val list = parent.childNodes
            for (i in 0 until list.length) {
                val child = list.item(i) as? Element ?: continue
                if (localNameEquals(child, localName)) return child
            }
            return null
        }

        private fun hasChildNamed(parent: Element, localName: String): Boolean = findChild(parent, localName) != null

        private fun childText(parent: Element, localName: String): String =
            findChild(parent, localName)?.textContent.orEmpty()

        private fun findProp(response: Element): Element? {
            val list = response.childNodes
            var fallback: Element? = null
            for (i in 0 until list.length) {
                val propstat = list.item(i) as? Element ?: continue
                if (!localNameEquals(propstat, "propstat")) continue
                val status = childText(propstat, "status")
                val prop = findChild(propstat, "prop") ?: continue
                if (status.contains("200")) return prop
                if (fallback == null) fallback = prop
            }
            return fallback
        }

        internal fun parseHttpDate(raw: String): Long {
            if (raw.isBlank()) return 0L
            runCatching { return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            runCatching { return Instant.parse(raw).toEpochMilli() }
            return 0L
        }
    }
}
