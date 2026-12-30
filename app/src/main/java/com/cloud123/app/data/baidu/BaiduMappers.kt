package com.cloud123.app.data.baidu

import com.cloud123.app.data.shareBytes
import com.cloud123.app.data.shareCount
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.UserProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 百度网盘 JSON 响应与领域模型之间的映射工具。 */
object BaiduMappers {
    /** 将 UI 层 parentId（根目录 "0"）归一化为百度网盘路径（根目录 "/"）。 */
    fun normalizeDirPath(parentId: String): String {
        val raw = parentId.trim()
        if (raw.isEmpty() || raw == "0" || raw == "/") return "/"
        val withLeading = if (raw.startsWith("/")) raw else "/$raw"
        val collapsed = withLeading.replace(Regex("/+"), "/")
        return if (collapsed.length > 1) collapsed.trimEnd('/') else "/"
    }

    /** 将百度完整路径反推为 UI 层的 parentId（根目录返回 "0"）。 */
    fun parentDirOf(path: String): String {
        val normalized = normalizeDirPath(path)
        if (normalized == "/") return "0"
        val idx = normalized.lastIndexOf('/')
        return if (idx <= 0) "0" else normalized.substring(0, idx)
    }

    fun joinPath(parentId: String, name: String): String {
        val dir = normalizeDirPath(parentId)
        val cleanName = name.trim().trim('/')
        return if (dir == "/") "/$cleanName" else "$dir/$cleanName"
    }

    fun fileNameOf(path: String): String {
        val normalized = normalizeDirPath(path)
        if (normalized == "/") return "根目录"
        return normalized.substringAfterLast('/')
    }

    fun directString(obj: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            val value = (obj[key] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    fun directLong(obj: JsonObject, vararg keys: String): Long? {
        for (key in keys) {
            val prim = obj[key] as? JsonPrimitive ?: continue
            prim.longOrNull?.let { return it }
            prim.contentOrNull?.trim()?.toLongOrNull()?.let { return it }
        }
        return null
    }

    fun directInt(obj: JsonObject, vararg keys: String): Int? =
        directLong(obj, *keys)?.toInt()

    private fun toMillis(ts: Long?): Long {
        if (ts == null || ts <= 0L) return 0L
        return if (ts < 10_000_000_000L) ts * 1000L else ts
    }

    private fun extractThumbnail(obj: JsonObject): String {
        val thumbs = obj["thumbs"] as? JsonObject ?: return ""
        return directString(thumbs, "url3", "url2", "url1", "icon").orEmpty()
    }

    fun toPanFile(obj: JsonObject, fallbackParent: String = "0"): PanFile? {
        val rawPath = directString(obj, "path")
        val name = directString(obj, "server_filename", "filename")
            ?: rawPath?.let(::fileNameOf)
            ?: return null
        val path = if (!rawPath.isNullOrBlank()) {
            normalizeDirPath(rawPath)
        } else {
            joinPath(fallbackParent, name)
        }
        val fsId = directString(obj, "fs_id", "fsid").orEmpty()
        val isDir = (directInt(obj, "isdir") ?: 0) == 1
        val size = if (isDir) 0L else (directLong(obj, "size") ?: 0L).coerceAtLeast(0L)
        val mtime = toMillis(directLong(obj, "server_mtime", "local_mtime"))
        val ctime = toMillis(directLong(obj, "server_ctime", "local_ctime"))
        val md5 = directString(obj, "md5").orEmpty()
        val dlink = directString(obj, "dlink").orEmpty()
        return PanFile(
            id = path,
            name = name,
            isFolder = isDir,
            size = size,
            downloadSize = size,
            modifiedAt = mtime,
            createdAt = ctime,
            isSystem = false,
            parentId = parentDirOf(path),
            etag = md5,
            s3KeyFlag = fsId,
            downloadUrl = dlink,
            thumbnail = extractThumbnail(obj),
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashed = false,
        )
    }

    fun toTrashFile(obj: JsonObject): PanFile? {
        val fsId = directString(obj, "fs_id", "fsid") ?: return null
        val rawPath = directString(obj, "path").orEmpty()
        val name = directString(obj, "server_filename", "filename")
            ?: rawPath.takeIf { it.isNotBlank() }?.let(::fileNameOf)
            ?: return null
        val isDir = (directInt(obj, "isdir") ?: 0) == 1
        val size = if (isDir) 0L else (directLong(obj, "size") ?: 0L).coerceAtLeast(0L)
        val mtime = toMillis(directLong(obj, "server_mtime", "local_mtime"))
        val ctime = toMillis(directLong(obj, "server_ctime", "local_ctime"))
        val trashedAt = toMillis(directLong(obj, "delete_time", "dtime", "server_mtime"))
        return PanFile(
            id = fsId,
            name = name,
            isFolder = isDir,
            size = size,
            downloadSize = size,
            modifiedAt = mtime,
            createdAt = ctime,
            isSystem = false,
            parentId = "0",
            etag = directString(obj, "md5").orEmpty(),
            s3KeyFlag = rawPath,
            downloadUrl = "",
            thumbnail = extractThumbnail(obj),
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = trashedAt,
            trashed = true,
        )
    }

    fun extractQuotaTotal(quota: JsonObject): Long =
        (directLong(quota, "total", "quota")
            ?: JsonDeep.findLong(quota, listOf("total", "quota"))
            ?: 0L).coerceAtLeast(0L)

    fun extractQuotaUsed(quota: JsonObject): Long =
        (directLong(quota, "used")
            ?: JsonDeep.findLong(quota, listOf("used"))
            ?: 0L).coerceAtLeast(0L)

    fun toUserProfile(uinfo: JsonObject, quota: JsonObject?): UserProfile {
        val uk = directString(uinfo, "uk", "uid")
            ?: JsonDeep.findString(uinfo, listOf("uk", "uid")).orEmpty()
        val name = directString(uinfo, "netdisk_name", "baidu_name", "username")
            ?: JsonDeep.findString(uinfo, listOf("netdisk_name", "baidu_name", "username")).orEmpty()
            .ifBlank { "百度网盘用户" }
        val avatar = directString(uinfo, "avatar_url", "photo")
            ?: JsonDeep.findString(uinfo, listOf("avatar_url", "photo")).orEmpty()
        val vipType = directInt(uinfo, "vip_type")
            ?: JsonDeep.findInt(uinfo, listOf("vip_type"))
            ?: 0
        val spaceTotal = quota?.let(::extractQuotaTotal) ?: 0L
        val spaceUsed = quota?.let(::extractQuotaUsed) ?: 0L
        val memberLabel = when (vipType) {
            2 -> "超级会员"
            1 -> "普通会员"
            else -> "普通用户"
        }
        return UserProfile(
            uid = uk.toLongOrNull() ?: 0L,
            nickname = name,
            avatarUrl = avatar,
            isVip = vipType > 0,
            vipLevel = vipType,
            spaceUsed = spaceUsed.coerceAtLeast(0L),
            spaceTotal = spaceTotal.coerceAtLeast(0L),
            provider = CloudProvider.BAIDU,
            rawUid = uk,
            memberLabel = memberLabel,
        )
    }

    fun toShareRecord(obj: JsonObject): ShareRecord? {
        val shareId = directString(obj, "shareId", "share_id", "shareid") ?: return null
        val shortLink = directString(obj, "shortlink", "shorturl", "link").orEmpty()
        val shareKey = extractShareKeyFromUrl(shortLink)
            .ifBlank { directString(obj, "shorturl").orEmpty() }
            .let { if (it.isNotBlank()) BaiduConfig.normalizeShareKey(it) else shareId }
        val typicalPath = directString(obj, "typicalPath", "typical_path").orEmpty()
        // 百度 share/record 常把未设置的 title/name/passwd 返回为 "0"（整数或字符串），需过滤哨兵值后回退到 typicalPath。
        val explicitName = directString(obj, "name", "title")
            ?.takeIf { it.isNotBlank() && it != "0" && !it.equals("null", ignoreCase = true) }
        val pathName = typicalPath
            .takeIf { it.isNotBlank() && it != "/" && it != "0" }
            ?.let(::fileNameOf)
            ?.takeIf { it.isNotBlank() && it != "根目录" }
        val shareName = pathName ?: explicitName ?: "未命名分享"
        val pwd = directString(obj, "passwd", "pwd")
            ?.takeIf { it.isNotBlank() && it != "0" && !it.equals("null", ignoreCase = true) }
            .orEmpty()
        val fsIds = (obj["fsIds"] as? JsonArray ?: obj["fsids"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
        val ctime = toMillis(directLong(obj, "ctime"))
        val lastExpireTime = toMillis(directLong(obj, "lastExpireTime", "last_expire_time"))
        val rawExpiredTime = directLong(obj, "expiredTime", "expired_time") ?: 0L
        val expiredTimeMs = when {
            lastExpireTime > 0L -> lastExpireTime
            rawExpiredTime >= 1_000_000_000L -> toMillis(rawExpiredTime)
            else -> 0L
        }
        val expiredType = directInt(obj, "expiredType", "expired_type") ?: 0
        val status = directInt(obj, "status") ?: 0
        val nowMs = System.currentTimeMillis()
        val deletedOrExpiredName = shareName == "分享的文件已被删除" || shareName == "分享已过期"
        val expired = when {
            status != 0 -> true
            expiredType == -1 -> true
            deletedOrExpiredName -> true
            expiredTimeMs > 0L -> nowMs > expiredTimeMs
            rawExpiredTime in 1L until 1_000_000_000L && ctime > 0L -> nowMs > ctime + rawExpiredTime * 1000L
            // 百度 share/record 中 expiredType == 1 且 status == 0 表示永久有效；> 1 表示有效天数。
            expiredType == 1 -> false
            expiredType > 1 && ctime > 0L -> nowMs > ctime + expiredType * 86_400_000L
            else -> false
        }
        val expiration = when {
            expired -> "已失效"
            expiredTimeMs > 0L -> formatDate(expiredTimeMs)
            rawExpiredTime in 1L until 1_000_000_000L && ctime > 0L -> formatDate(ctime + rawExpiredTime * 1000L)
            expiredType <= 1 -> "2099-12-31"
            ctime > 0L -> formatDate(ctime + expiredType * 86_400_000L)
            else -> "${expiredType}天有效"
        }
        val typicalCategory = directInt(obj, "typicalCategory", "typical_category")
        val isFolder = when {
            fsIds.size > 1 -> true
            typicalCategory == -1 -> true
            typicalCategory != null && typicalCategory >= 0 -> false
            else -> null
        }
        val customUrlBase = shortLink.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: BaiduConfig.sharePageUrl(shareKey)
        return ShareRecord(
            provider = com.cloud123.app.core.CloudProvider.BAIDU,
            shareId = shareId,
            shareName = shareName,
            shareKey = shareKey,
            sharePwd = pwd,
            fileCount = fsIds.size.coerceAtLeast(1),
            createdAt = ctime,
            expiration = expiration,
            expired = expired,
            previewCount = obj.shareCount("vCnt", "view_count"),
            downloadCount = obj.shareCount("dCnt", "download_count"),
            saveCount = obj.shareCount("tCnt", "save_count"),
            sizeBytes = obj.shareBytes("file_size", "total_size", "size"),
            fileIds = fsIds,
            customUrlBase = customUrlBase,
            isFolder = isFolder,
        )
    }

    fun toSharedLinkFile(obj: JsonObject): Pair<SharedLinkFile, String>? {
        val fsId = directString(obj, "fs_id", "fsid") ?: return null
        val path = directString(obj, "path")?.let(::normalizeDirPath).orEmpty()
        val name = directString(obj, "server_filename", "filename")
            ?: path.takeIf { it.isNotBlank() }?.let(::fileNameOf)
            ?: return null
        val isDir = (directInt(obj, "isdir") ?: 0) == 1
        val size = if (isDir) 0L else (directLong(obj, "size") ?: 0L).coerceAtLeast(0L)
        val md5 = directString(obj, "md5").orEmpty()
        return SharedLinkFile(
            id = fsId,
            name = name,
            isFolder = isDir,
            size = size,
            etag = md5,
        ) to path
    }

    fun extractShareKeyFromUrl(url: String): String {
        val sMatch = Regex("""/(?:s|share/init)/?([A-Za-z0-9_-]{4,32})""", RegexOption.IGNORE_CASE).find(url)
        if (sMatch != null) return sMatch.groupValues[1]
        val surlMatch = Regex("""[?&]surl=([A-Za-z0-9_-]{4,32})""", RegexOption.IGNORE_CASE).find(url)
        return surlMatch?.groupValues?.get(1).orEmpty()
    }

    fun extractJsonObjects(element: JsonElement?): List<JsonObject> =
        (element as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun formatDate(millis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date(millis))
    }
}
