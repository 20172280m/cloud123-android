package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.fileExtOf
import com.cloud123.app.core.hasKnownFileVisual
import com.cloud123.app.data.remote.OpenApiClient
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * 分享域：列表（游标透传 + 服务端搜索）、逐文件创建/复用、取消、CSV 导出。
 * 口径与鸿蒙端 openapi/ShareApi.ets + CloudRepository.createSharesForFiles 一致。
 */
data class ShareRecord(
    val shareId: String,
    val shareName: String,
    val shareKey: String,
    val sharePwd: String,
    val fileCount: Int,
    val createdAt: Long,
    val expiration: String = "",
    val expired: Boolean = false,
    // null 表示当前分享没有返回这项统计，0 是网盘明确返回的计数。
    val previewCount: Int?,
    val downloadCount: Int?,
    val saveCount: Int?,
    val fileIds: List<String> = emptyList(),
    val customUrlBase: String = "",
    val maxSaveCount: Int = 0,
    val statsResolved: Boolean = true,
    /** 后端或批量详情确认的目录标识；null 表示接口未提供，交由 [isShareRecordFolder] 智能回退。 */
    val isFolder: Boolean? = null,
    val sizeBytes: Long? = null,
    val provider: com.cloud123.app.core.CloudProvider = com.cloud123.app.core.CloudProvider.CLOUD123,
) {
    val plainUrl: String get() = shareLink(this, includeCode = false)
    val url: String get() = shareLink(this, includeCode = true)
    val copyText: String get() = ShareApi.copyText(shareName, url) +
        if (sharePwd.isNotBlank() && url == plainUrl) "\n提取码：$sharePwd" else ""

    /** 已失效 / 永久有效 / 限时有效。 */
    val typeLabel: String get() = when {
        expired -> "已失效"
        expiration.isBlank() || expiration.startsWith("2099") -> "永久有效"
        else -> "限时有效"
    }
}

data class SharePage(
    val records: List<ShareRecord>,
    /** 服务端 Next 游标原样透传；空串表示没有下一页。 */
    val nextCursor: String,
    val hasMore: Boolean,
)

/** 影视压制目录常见结尾标签，恰好与常见扩展名表重叠时需结合目录特征消歧。 */
private val AMBIGUOUS_MEDIA_FOLDER_EXTS = setOf("hdr", "dv", "h264", "h265", "dts", "ac3", "aac")

private val MEDIA_RELEASE_FOLDER_HINT = Regex(
    """(?i)(?:^|[.\s_\-\[\(])(s\d{1,2}(?:e\d{1,3})?|1080p|2160p|720p|4k|web-?dl|webrip|blu-?ray|remux|hdtv|2audio|3audio|multi|complete|season)(?:$|[.\s_\-\]\)])""",
)

/**
 * 判定分享条目是否按文件夹图标展示：
 * 1) 优先使用后端或 `/file/info` 确认的 `isFolder`；
 * 2) 多文件/多目录合并分享统一按文件夹展示；
 * 3) 回退按名称判定：无后缀、后缀不在已知文件扩展名表（如 `.2Audio` / `.x265-Group`），
 *    或命中影视压制目录特征但以编码/规格标签结尾时按文件夹展示。
 */
internal fun isShareRecordFolder(record: ShareRecord): Boolean {
    record.isFolder?.let { return it }
    if (record.fileCount > 1 || record.fileIds.size > 1) return true
    val name = record.shareName.trim()
    if (name.isEmpty()) return true
    if (!hasKnownFileVisual(name)) return true
    val ext = fileExtOf(name)
    if (ext in AMBIGUOUS_MEDIA_FOLDER_EXTS && MEDIA_RELEASE_FOLDER_HINT.containsMatchIn(name)) {
        return true
    }
    return false
}

/** Missing/malformed list data is not an empty page. */
internal fun sharePageRows(data: JsonObject, limit: Int, label: String): JsonArray {
    require(limit in 1..500) { "分享分页条目上限无效" }
    val raw = data["InfoList"] ?: data["infoList"] ?: data["fileList"]
        ?: throw ApiException("${label}未返回列表，不能认为读取完成")
    val rows = raw as? JsonArray ?: throw ApiException("${label}列表格式无效，不能认为读取完成")
    require(rows.size <= limit) { "${label}单页超出请求上限，不能安全分页" }
    return rows
}

/** A full page without a cursor could have more rows; fail closed instead of claiming completion. */
internal fun validateShareRecordIds(records: List<ShareRecord>) {
    require(records.all { it.shareId.toLongOrNull()?.let { id -> id > 0 } == true }) {
        "分享列表缺少有效分享 ID，不能认为读取完成"
    }
    require(records.map { it.shareId }.toSet().size == records.size) {
        "分享列表包含重复分享 ID，不能认为读取完成"
    }
}

internal fun sharePageHasMore(next: String, count: Int, limit: Int): Boolean {
    require(limit in 1..500 && count in 0..limit) { "分享分页长度无效" }
    val cursor = next.trim()
    if (cursor.isBlank()) {
        require(count < limit) { "完整分享页缺少下一页游标，不能确认读取完成" }
        return false
    }
    if (cursor == "-1") return false
    require(count > 0) { "分享页为空但仍返回下一页游标" }
    return true
}

/** 全量翻页结果；complete=false 表示中途失败，只含已读到的部分。 */
data class SharesFetchResult(
    val records: List<ShareRecord>,
    val complete: Boolean,
)

/** 单文件分享结果：同名且只有该文件 id 时复用，否则新建。 */
data class ShareResultItem(
    val name: String,
    val url: String,
    val copyText: String,
    val reused: Boolean,
    val fileId: String = "",
)

class ShareApi(private val client: OpenApiClient) : CloudShareBackend {

    /**
     * GET /share/list：服务端按 share_id 倒序；Next 为不透明游标必须原样透传。
     * 搜索走服务端 SearchData（与网页端一致的 shareListFile）。
     */
    override suspend fun list(cursor: String, keyword: String, limit: Int): SharePage {
        val query = linkedMapOf(
            "driveId" to "0",
            "limit" to limit.toString(),
            "next" to cursor.ifEmpty { "0" },
            "orderBy" to "share_id",
            "orderDirection" to "desc",
            "operateType" to "1",
        )
        val trimmed = keyword.trim()
        if (trimmed.isNotEmpty()) {
            query["event"] = "shareListFile"
            query["SearchData"] = trimmed
        }
        require(limit in 1..EXPORT_PAGE_LIMIT) { "分享分页条目上限无效" }
        val data = client.get("/share/list", query)
            ?: throw ApiException("分享列表未返回数据")
        val batch = sharePageRows(data, limit, "分享列表")
        val records = batch.map { element ->
            element.toShareRecord() ?: throw ApiException("分享列表包含无效条目，不能认为读取完成")
        }
        validateShareRecordIds(records)
        val next = data.stringAny("Next", "next")
        val hasMore = sharePageHasMore(next, records.size, limit)
        return SharePage(records, if (hasMore) next else "", hasMore)
    }

    private fun JsonElement.toShareRecord(): ShareRecord? {
        val item = this as? JsonObject ?: return null
        val shareId = item.stringAny("ShareId", "shareId")
        require(shareId.toLongOrNull()?.let { it > 0 } == true) {
            "分享列表缺少有效分享 ID，不能认为读取完成"
        }
        val key = item.stringAny("ShareKey", "shareKey")
            .ifBlank {
                (item["ShareKeyList"] as? JsonArray)
                    ?.firstOrNull()
                    ?.let { it as? JsonPrimitive }
                    ?.contentOrNull
                    .orEmpty()
            }
        if (key.isBlank()) return null
        val expiredFlag = item.boolAny("Expired", "expired") ||
            item.intAny("Status", "status") == 2
        val fileCount = item.intAny("FileCount", "fileCount").takeIf { it > 0 } ?: 1
        val fileIds = item.fileIdsOf()
        return ShareRecord(
            shareId = shareId,
            shareName = item.stringAny("ShareName", "shareName"),
            shareKey = key,
            sharePwd = item.stringAny("SharePwd", "sharePwd"),
            fileCount = fileCount,
            createdAt = parseDateTime(item.stringAny("CreateAt", "createAt")),
            expiration = item.stringAny("Expiration", "expiration"),
            expired = expiredFlag,
            previewCount = item.shareCount("PreviewCount", "previewCount"),
            downloadCount = item.shareCount("DownloadCount", "downloadCount"),
            saveCount = item.shareCount("SaveCount", "saveCount"),
            sizeBytes = item.shareBytes("FileSize", "fileSize", "TotalSize", "totalSize"),
            fileIds = fileIds,
            isFolder = if (fileCount > 1 || fileIds.size > 1) true else null,
        )
    }

    /** 批量调用 123 `/file/info`（每批 33 个）解析单条分享背后到底是文件夹还是文件，失败静默回退。 */
    override suspend fun resolveShareTypes(records: List<ShareRecord>): Map<String, Boolean> {
        val byFileId = linkedMapOf<String, MutableList<String>>()
        for (record in records) {
            if (record.isFolder != null) continue
            if (record.fileCount > 1 || record.fileIds.size > 1) continue
            val singleId = record.fileIds.singleOrNull()?.trim().orEmpty()
            if (singleId.toLongOrNull()?.let { it > 0L } == true) {
                byFileId.getOrPut(singleId) { mutableListOf() }.add(record.shareId)
            }
        }
        if (byFileId.isEmpty()) return emptyMap()
        val resolved = linkedMapOf<String, Boolean>()
        for (batch in byFileId.keys.toList().chunked(33)) {
            currentCoroutineContext().ensureActive()
            val data = try {
                client.post("/file/info", FileApi.infoBody(batch))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } ?: continue
            val rows = runCatching { FileResponse.rows(data) }.getOrDefault(emptyList())
            for (dto in rows) {
                val file = toPanFile(dto)
                val shareIds = byFileId[file.id] ?: continue
                for (shareId in shareIds) {
                    resolved[shareId] = file.isFolder
                }
            }
        }
        return resolved
    }

    /** FileIdList 实测为逗号分隔字符串，也兼容数字数组与 {FileId} 对象数组。 */
    private fun JsonObject.fileIdsOf(): List<String> {
        val raw = this["FileIdList"] ?: this["fileIdList"] ?: return emptyList()
        if (raw is JsonPrimitive) {
            return raw.contentOrNull.orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
        val array = raw as? JsonArray ?: return emptyList()
        return array.mapNotNull { entry ->
            when (entry) {
                is JsonPrimitive -> entry.contentOrNull?.takeIf { it.isNotBlank() }
                is JsonObject -> entry.longAny("FileId", "fileId").takeIf { it > 0 }?.toString()
                else -> null
            }
        }
    }

    override suspend fun cancel(shareId: String) {
        val body = buildJsonObject {
            put("shareInfoList", buildJsonArray { add(buildJsonObject { put("shareId", shareId.toLongOrNull() ?: 0L) }) })
            put("driveId", 0)
            put("event", "shareCancel")
            put("isPayShare", false)
            put("operatePlace", 1)
            put("shareId", shareId.toLongOrNull() ?: 0L)
        }
        client.post("/share/delete", body)
    }

    /** 返回 shareKey；链接由 UI 拼成 https://www.123865.com/s/{key}?pwd=。 */
    override suspend fun create(name: String, fileIds: List<String>, password: String): String {
        if (fileIds.isEmpty()) throw ApiException("没有可分享的文件")
        val body = buildJsonObject {
            put("fileIdList", fileIds.joinToString(","))
            put("shareName", name)
            put("sharePwd", password)
            put("expiration", "2099-12-12T08:00:00+08:00")
            put("driveId", 0)
            put("event", "shareCreate")
            put("fileNum", fileIds.size)
            put("fillPwdSwitch", 0)
            put("isPayShare", false)
            put("renameVisible", false)
            put("shareModality", 4)
            put("trafficLimitSwitch", 1)
            put("trafficSwitch", 1)
        }
        val data = client.post("/share/create", body)
            ?: throw ApiException("创建分享失败：接口未返回数据")
        val key = data.stringAny("ShareKey", "shareKey")
            .ifBlank { (data["Info"] as? JsonObject)?.stringAny("ShareKey", "shareKey").orEmpty() }
        if (key.isBlank()) throw ApiException("创建分享未返回分享链接")
        return key
    }

    /**
     * 仅复用同名且只含当前文件 ID 的有效分享，避免单项分享带出其他文件。
     * 否则新建永久分享（2099 到期、4 位随机提取码）。每处理完一个立即回调，UI 渐进展示。
     */
    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> {
        val results = mutableListOf<ShareResultItem>()
        val byName = mutableMapOf<String, List<ShareRecord>>()
        var done = 0
        for (file in files) {
            val candidates = byName.getOrPut(file.name) { listSharesByName(file.name) }
            val existing = candidates.firstOrNull { record ->
                !record.expired && record.shareName == file.name && record.fileCount == 1 && record.fileIds.singleOrNull() == file.id
            }
            val url: String
            val reused: Boolean
            if (existing != null) {
                url = ShareApi.shareUrl(existing.shareKey, existing.sharePwd)
                reused = true
            } else {
                val password = randomPassword(PASSWORD_LENGTH)
                val shareKey = create(file.name, listOf(file.id), password)
                url = ShareApi.shareUrl(shareKey, password)
                reused = false
            }
            val item = ShareResultItem(
                name = file.name,
                url = url,
                copyText = copyText(file.name, url),
                reused = reused,
                fileId = file.id,
            )
            results += item
            onResult?.invoke(item)
            done += 1
            onProgress?.invoke(done, files.size)
        }
        return results
    }

    /** 服务端按分享名搜索（复用检查），候选极少，最多 20 页。 */
    private suspend fun listSharesByName(name: String): List<ShareRecord> {
        val all = mutableListOf<ShareRecord>()
        var cursor = ""
        var page = 0
        while (page < NAME_SEARCH_MAX_PAGES) {
            val result = list(cursor, name)
            all += result.records
            if (!result.hasMore || result.nextCursor == cursor) break
            cursor = result.nextCursor
            page += 1
            delay(PAGE_DELAY_MS)
        }
        return all
    }

    /** 导出用全量拉取：单页 500、页间停顿防限流；单页失败保留已读内容。 */
    override suspend fun listAll(keyword: String): SharesFetchResult {
        val all = mutableListOf<ShareRecord>()
        var cursor = ""
        val cursors = mutableSetOf<String>()
        repeat(MAX_PAGES) {
            val result = try {
                list(cursor, keyword, EXPORT_PAGE_LIMIT)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException || error is com.cloud123.app.core.AuthExpiredException) throw error
                return SharesFetchResult(all, complete = false)
            }
            all += result.records
            if (!result.hasMore) return SharesFetchResult(all, complete = true)
            if (result.nextCursor == cursor || !cursors.add(result.nextCursor)) return SharesFetchResult(all, complete = false)
            cursor = result.nextCursor
            delay(PAGE_DELAY_MS)
        }
        return SharesFetchResult(all, complete = false)
    }

    private fun JsonObject.arrayAny(vararg keys: String): List<JsonElement> {
        for (key in keys) {
            val array = this[key] as? JsonArray
            if (array != null) return array
        }
        return emptyList()
    }

    companion object {
        const val PAGE_LIMIT = 200
        const val EXPORT_PAGE_LIMIT = 500
        const val NAME_SEARCH_MAX_PAGES = 20
        const val MAX_PAGES = 200
        const val PAGE_DELAY_MS = 600L
        private const val PASSWORD_LENGTH = 4
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private val CSV_HEADERS = listOf(
            "名称", "分享链接", "提取码", "带密码链接", "浏览次数", "下载次数", "转存次数", "创建时间", "过期时间",
        )

        fun randomPassword(length: Int = PASSWORD_LENGTH): String {
            val size = length.coerceAtLeast(1)
            return buildString(size) {
                repeat(size) { append(ALPHABET.random()) }
            }
        }

        fun shareUrl(shareKey: String, password: String): String {
            val key = shareKey.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringAfterLast('/')
                .removeSuffix(".html")
            val base = "https://www.123865.com/s/$key"
            return if (password.isBlank()) base else "$base?pwd=$password"
        }

        fun copyText(name: String, url: String): String = "🎬：$name\n🔗：$url"

        /** 导出 CSV：列与鸿蒙 common/ShareExport.ets 逐字一致，带 UTF-8 BOM。 */
        fun buildCsv(records: List<ShareRecord>): String {
            val rows = records.mapNotNull { record ->
                val link = record.plainUrl
                if (link.isBlank()) return@mapNotNull null
                listOf(
                    record.shareName,
                    link,
                    record.sharePwd,
                    record.url,
                    record.previewCount?.toString().orEmpty(),
                    record.downloadCount?.toString().orEmpty(),
                    record.saveCount?.toString().orEmpty(),
                    if (record.createdAt > 0) formatDateTime(record.createdAt) else "",
                    record.expiration,
                ).joinToString(",") { csvCell(it) }
            }
            return "\uFEFF" + CSV_HEADERS.joinToString(",") + "\n" +
                rows.joinToString("\n") + if (rows.isNotEmpty()) "\n" else ""
        }

        private fun csvCell(value: String): String {
            val text = value.replace("\"", "\"\"")
            return if (text.contains(',') || text.contains('"') || text.contains('\n')) {
                "\"$text\""
            } else {
                text
            }
        }

        private fun formatDateTime(timestamp: Long): String =
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date(timestamp))
    }
}
