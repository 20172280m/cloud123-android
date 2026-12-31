package com.cloud123.app.data.guangya

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.UserProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal object GuangyaMappers {
    private val LIST_ARRAY_KEYS = listOf(
        "list", "files", "fileList", "items", "records", "rows", "dataList", "resList", "resourceList", "taskList",
        "subscriptions", "subscriptionList", "subscribeList", "shareList", "updateList", "shares",
    )

    fun extractRows(root: JsonObject): List<JsonObject> {
        val dataNode = root["data"]
        val candidateArray = when (dataNode) {
            is JsonArray -> dataNode
            is JsonObject -> LIST_ARRAY_KEYS.firstNotNullOfOrNull { dataNode[it] as? JsonArray }
            else -> null
        } ?: LIST_ARRAY_KEYS.firstNotNullOfOrNull { root[it] as? JsonArray }
            ?: JsonDeep.findArray(root, LIST_ARRAY_KEYS)
            ?: JsonArray(emptyList())
        return candidateArray.mapNotNull { it as? JsonObject }
    }

    fun normalizeParentId(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return if (clean.isEmpty() || clean == "root") "0" else clean
    }

    fun toApiParentId(parentId: String): String {
        val clean = parentId.trim()
        return if (clean.isEmpty() || clean == "0") "" else clean
    }

    fun toPanFile(json: JsonObject, forcedTrashed: Boolean = false): PanFile? {
        val id = directString(json, listOf("fileId", "id", "resId", "dirId"))
            ?: JsonDeep.findString(json, listOf("fileId", "id", "resId", "dirId"))
            ?: return null
        val name = directString(json, listOf("fileName", "name", "resName", "dirName", "title"))
            ?: JsonDeep.findString(json, listOf("fileName", "name", "resName", "dirName", "title"))
            ?: return null

        val explicitDir = json["isDir"] ?: json["dir"] ?: json["directoryType"]
        val resType = directInt(json, listOf("resType")) ?: JsonDeep.findInt(json, listOf("resType"))
        val fileType = directInt(json, listOf("fileType", "type")) ?: 0
        val isFolder = when {
            explicitDir != null -> truthyDirectory(explicitDir)
            resType != null -> resType == 2
            else -> fileType == 0 && (json.containsKey("dirName") || json.containsKey("children"))
        }

        val size = (JsonDeep.findLong(json, listOf("size", "fileSize", "resSize", "totalSize", "dirSize", "folderSize")) ?: 0L)
            .coerceAtLeast(0L)
        val gcid = JsonDeep.findString(json, listOf("gcid", "gcId", "gcidValue", "hash", "etag", "eTag", "md5"))
            .orEmpty()
        val parentRaw = directString(json, listOf("parentId", "parent_id", "parentID", "parentFileId", "parent_file_id"))
            ?: JsonDeep.findString(json, listOf("parentId", "parent_id", "parentID", "parentFileId", "parent_file_id"))
        val parentId = normalizeParentId(parentRaw)
        val modifiedAt = parseTimestampMillis(
            json,
            listOf("updateTime", "updatedAt", "modifyTime", "utime", "createTime", "ctime"),
        )
        val createdAt = parseTimestampMillis(
            json,
            listOf("createTime", "createdAt", "ctime", "utime"),
        )
        val subDirs = JsonDeep.findLong(json, listOf("subDirCount", "subDirectoryCount", "directoryCount", "dirCount"))
        val subFiles = JsonDeep.findLong(json, listOf("subFileCount", "subFileNum", "fileCount"))
        val thumbnail = JsonDeep.findString(json, listOf("thumbnail", "cover", "thumbUrl", "posterUrl", "icon")).orEmpty()
        val trashed = forcedTrashed || (JsonDeep.findBoolean(json, listOf("trashed", "isRecycle", "deleted")) == true)
        val trashedAt = if (trashed) modifiedAt else 0L

        return PanFile(
            id = id,
            name = name,
            isFolder = isFolder,
            size = if (isFolder) 0L else size,
            downloadSize = if (isFolder) 0L else size,
            modifiedAt = modifiedAt,
            createdAt = if (createdAt > 0L) createdAt else modifiedAt,
            isSystem = false,
            parentId = parentId,
            etag = gcid,
            s3KeyFlag = "",
            downloadUrl = JsonDeep.findString(json, listOf("url", "downloadUrl", "download_url", "dlink")).orEmpty(),
            thumbnail = thumbnail,
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = trashedAt,
            folderSize = if (isFolder && size > 0L) size else null,
            folderFileCount = subFiles,
            folderDirCount = subDirs,
            trashed = trashed,
        )
    }

    fun toUserProfile(me: JsonObject, assets: JsonObject): UserProfile {
        val rawUid = JsonDeep.findString(me, listOf("userId", "user_id", "id", "uid", "sub"))
            ?: JsonDeep.findString(assets, listOf("userId", "user_id"))
            ?: ""
        val nickname = JsonDeep.findString(me, listOf("nickName", "nickname", "userName", "username", "name"))
            ?: "光鸭用户"
        val avatar = JsonDeep.findString(me, listOf("avatar", "avatarUrl", "headImg", "head_img", "picture")).orEmpty()
        val phone = JsonDeep.findString(me, listOf("phoneNumber", "phone_number", "phone", "mobile")).orEmpty()
        val mail = JsonDeep.findString(me, listOf("email", "mail")).orEmpty()

        val used = (JsonDeep.findLong(assets, listOf("usedSpaceSize", "usedCapacity", "usedSpace", "spaceUsed", "used", "usedSize")) ?: 0L)
            .coerceAtLeast(0L)
        val total = (JsonDeep.findLong(assets, listOf("totalSpaceSize", "capacity", "totalCapacity", "spaceTotal", "quota", "totalSize")) ?: 0L)
            .coerceAtLeast(0L)
        val svip = JsonDeep.findInt(assets, listOf("svipStatus")) ?: 0
        val vip = JsonDeep.findInt(assets, listOf("vipStatus")) ?: 0
        val vipName = JsonDeep.findString(assets, listOf("vipName", "memberLevel", "levelName")).orEmpty()
        val memberLabel = when {
            vipName.isNotBlank() -> vipName
            svip > 0 -> "SVIP"
            vip > 0 -> "VIP"
            else -> "免费用户"
        }

        return UserProfile(
            uid = rawUid.toLongOrNull() ?: 0L,
            nickname = nickname,
            avatarUrl = avatar,
            passport = phone,
            mail = mail,
            authentication = true,
            isVip = svip > 0 || vip > 0,
            vipLevel = maxOf(svip, vip),
            vipExpire = "",
            spaceUsed = used,
            spaceTotal = total,
            fileCount = 0L,
            safeBoxFileId = 0L,
            growthLevel = 0,
            provider = CloudProvider.GUANGYA,
            rawUid = rawUid,
            memberLabel = memberLabel,
        )
    }

    fun toOfflineTask(json: JsonObject): OfflineTask? {
        val id = directString(json, listOf("taskId", "task_id", "id"))
            ?: JsonDeep.findString(json, listOf("taskId", "task_id", "id"))
            ?: return null
        val name = JsonDeep.findString(json, listOf("fileName", "name", "resName", "taskName", "title"))
            ?: id
        val size = (JsonDeep.findLong(json, listOf("fileSize", "size", "resSize", "totalSize")) ?: 0L).coerceAtLeast(0L)
        val downloaded = (JsonDeep.findLong(json, listOf("downloaded", "downloadedSize", "finishedSize", "finishSize")) ?: 0L)
            .coerceAtLeast(0L)
        val rawStatus = JsonDeep.findInt(json, listOf("status", "taskStatus")) ?: 0
        // 光鸭官方状态: 0=排队/等待, 1=下载中, 2=已完成, 3=失败, 4=已取消, 5=部分完成
        // 应用内 Status: 0=下载中, 1=失败, 2=已完成, 3=重试中, 4=等待中
        val mappedStatus = when (rawStatus) {
            1 -> 0
            2 -> 2
            3, 4, 5 -> 1
            else -> 4
        }
        val rawProgress = JsonDeep.findDouble(json, listOf("progress", "percent", "process"))
        val progress = when {
            mappedStatus == 2 -> 100
            rawProgress != null -> {
                when {
                    rawProgress > 0.0 && rawProgress < 1.0 -> (rawProgress * 100).toInt().coerceIn(0, 100)
                    rawProgress == 1.0 && size > 0L && downloaded >= size -> 100
                    else -> rawProgress.toInt().coerceIn(0, 100)
                }
            }
            size > 0L && downloaded > 0L -> ((downloaded * 100L) / size).toInt().coerceIn(0, 100)
            rawStatus == 1 -> 1
            else -> 0
        }
        val effectiveDownloaded = if (mappedStatus == 2 && downloaded == 0L && size > 0L) size else downloaded
        val speed = (JsonDeep.findLong(json, listOf("speed", "downloadSpeed")) ?: 0L).coerceAtLeast(0L)
        val rawErr = JsonDeep.findString(json, listOf("failReason", "errMsg", "errorMsg", "errorMessage", "message")).orEmpty()
        val failReason = when {
            mappedStatus != 1 -> ""
            rawErr.isNotBlank() -> rawErr
            rawStatus == 4 -> "任务已取消"
            rawStatus == 5 -> "部分完成"
            else -> ""
        }
        val createdAt = parseTimestampMillis(json, listOf("createTime", "createdAt", "ctime"))
        val finishedAt = if (mappedStatus == 2) {
            parseTimestampMillis(json, listOf("finishTime", "finishedAt", "updateTime", "utime"))
        } else 0L
        val fileId = JsonDeep.findString(json, listOf("fileId", "file_id", "resFileId", "targetFileId"))
            ?.trim()?.takeIf { it.isNotEmpty() && it != "0" }.orEmpty()
        val parentFileId = JsonDeep.findString(json, listOf("parentId", "parent_id", "parentFileId", "parent_file_id", "dirId"))
            ?.trim().orEmpty()

        return OfflineTask(
            id = id,
            name = name,
            size = size,
            downloaded = effectiveDownloaded,
            progress = progress,
            speed = speed,
            status = mappedStatus,
            failReason = failReason,
            createdAt = createdAt,
            finishedAt = finishedAt,
            type = 0,
            fileId = fileId,
            parentFileId = parentFileId,
            infoHash = JsonDeep.findString(json, listOf("infoHash", "info_hash", "btih"))
                ?: com.cloud123.app.data.ResourceLinkTools.extractInfoHash(
                    JsonDeep.findString(json, listOf("url", "resUrl", "taskUrl", "sourceUrl", "magnetUrl", "magnet")).orEmpty(),
                ).orEmpty(),
        )
    }

    fun toResolvedOffline(url: String, resp: JsonObject): OfflineApi.Resolved {
        val name = JsonDeep.findString(resp, listOf("resName", "fileName", "name", "title"))
            ?: url.substringAfter("dn=").substringBefore('&').let {
                runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
            }.ifBlank { "离线资源" }
        val size = (JsonDeep.findLong(resp, listOf("fileSize", "size", "resSize", "totalSize")) ?: 0L).coerceAtLeast(0L)
        val resolvedUrl = JsonDeep.findString(resp, listOf("url", "magnetUrl", "resUrl")) ?: url
        return OfflineApi.Resolved(
            resourceId = resolvedUrl,
            name = name,
            size = size,
            fileIds = listOf("guangya"),
        )
    }

    private val SHARE_PREVIEW_COUNT_KEYS = listOf(
        "viewCount", "view_count", "viewNum", "view_num",
        "previewCount", "preview_count",
        "browseCount", "browse_count", "browseNum", "browse_num",
        "visitCount", "visit_count", "views",
    )
    private val SHARE_DOWNLOAD_COUNT_KEYS = listOf(
        "downloadCount", "download_count", "downloadNum", "download_num", "downloads",
    )
    private val SHARE_SAVE_COUNT_KEYS = listOf(
        "restoreCount", "restore_count", "restoreNum", "restore_num",
        "curRestoreCount", "cur_restore_count", "currentRestoreCount", "current_restore_count",
        "restoredCount", "restored_count", "usedRestoreCount", "used_restore_count",
        "restoreTimes", "restore_times",
        "saveCount", "save_count", "saveNum", "save_num",
        "transferCount", "transfer_count", "transferNum", "transfer_num",
        "resaveCount", "resave_count",
    )
    private val SHARE_MAX_SAVE_COUNT_KEYS = listOf(
        "maxRestoreCount", "max_restore_count", "maxSaveCount", "max_save_count",
    )

    private fun nonNegInt(root: JsonObject, keys: List<String>): Int? =
        JsonDeep.findInt(root, keys)?.takeIf { it >= 0 }

    fun toShareRecord(json: JsonObject): ShareRecord? {
        val rawUrl = JsonDeep.findString(json, listOf("shareUrl", "share_url", "link", "url")).orEmpty()
        val publicShareId = JsonDeep.findString(json, listOf("shareId", "share_id"))
            ?: shareIdFromUrl(rawUrl)
            ?: return null
        // delete_share expects the numeric list-record id when available.
        val recordId = directString(json, listOf("id")) ?: publicShareId
        val code = directString(json, listOf("shareCode", "share_code", "extractCode", "code"))
            ?: shareCodeFromUrl(rawUrl)
            ?: ""
        val name = JsonDeep.findString(json, listOf("title", "shareTitle", "fileName", "name"))
            ?: "光鸭分享"
        val explicitDir = json["isDir"] ?: json["dir"] ?: json["directoryType"]
        val resType = JsonDeep.findInt(json, listOf("resType"))
        val fileCount = (nonNegInt(json, listOf("fileCount", "file_count", "fileNum", "file_num"))
            ?: if (resType == 2) 1 else 1).coerceAtLeast(1)
        val isFolder = when {
            fileCount > 1 -> true
            explicitDir != null -> truthyDirectory(explicitDir)
            resType == 2 -> true
            resType == 1 -> false
            else -> null
        }
        val createdAt = parseTimestampMillis(json, listOf("createTime", "createdAt", "ctime", "updateTime"))
        val status = JsonDeep.findInt(json, listOf("status", "shareStatus"))
        val expired = (status != null && status != 1 && status != 0) ||
            (JsonDeep.findBoolean(json, listOf("expired", "isExpired")) == true)
        val expiration = JsonDeep.findString(json, listOf("expiration", "expireTime", "expire_time", "expiredAt", "expireDate")).orEmpty()
        val explicitSave = nonNegInt(json, SHARE_SAVE_COUNT_KEYS)
        val preview = nonNegInt(json, SHARE_PREVIEW_COUNT_KEYS)
        val download = nonNegInt(json, SHARE_DOWNLOAD_COUNT_KEYS)
        val maxSave = nonNegInt(json, SHARE_MAX_SAVE_COUNT_KEYS) ?: 0
        val customUrl = rawUrl.ifBlank { GuangyaConfig.shareUrl(publicShareId, "") }
        return ShareRecord(
            provider = com.cloud123.app.core.CloudProvider.GUANGYA,
            shareId = recordId,
            shareName = name,
            shareKey = publicShareId,
            sharePwd = code,
            fileCount = fileCount,
            createdAt = createdAt,
            expiration = expiration,
            expired = expired,
            previewCount = preview,
            downloadCount = download,
            saveCount = explicitSave,
            sizeBytes = JsonDeep.findLong(json, listOf("fileSize", "totalSize", "file_size"))?.takeIf { it >= 0L },
            customUrlBase = customUrl.substringBefore('?'),
            maxSaveCount = maxSave,
            statsResolved = explicitSave != null,
            isFolder = isFolder,
        )
    }

    /** 将 get_share_summary 返回的转存/浏览/下载与状态信息合并回现有分享记录。 */
    fun mergeShareSummary(record: ShareRecord, summary: JsonObject): ShareRecord {
        val summarySave = nonNegInt(summary, SHARE_SAVE_COUNT_KEYS)
        val summaryDownload = nonNegInt(summary, SHARE_DOWNLOAD_COUNT_KEYS)
        val summaryPreview = nonNegInt(summary, SHARE_PREVIEW_COUNT_KEYS)
        val summaryMaxSave = nonNegInt(summary, SHARE_MAX_SAVE_COUNT_KEYS)
        val summaryFileCount = nonNegInt(summary, listOf("fileCount", "file_count", "fileNum", "file_num"))
        val status = JsonDeep.findInt(summary, listOf("status", "shareStatus"))
        val expiredFromSummary = (status != null && status != 1 && status != 0) ||
            (JsonDeep.findBoolean(summary, listOf("expired", "isExpired")) == true)
        val expiration = JsonDeep.findString(summary, listOf("expiration", "expireTime", "expire_time", "expiredAt", "expireDate"))
            ?.takeIf { it.isNotBlank() } ?: record.expiration
        return record.copy(
            fileCount = summaryFileCount?.coerceAtLeast(1) ?: record.fileCount,
            expiration = expiration,
            expired = record.expired || expiredFromSummary,
            previewCount = summaryPreview ?: record.previewCount,
            downloadCount = summaryDownload ?: record.downloadCount,
            saveCount = summarySave ?: record.saveCount,
            maxSaveCount = summaryMaxSave ?: record.maxSaveCount,
            sizeBytes = JsonDeep.findLong(summary, listOf("fileSize", "totalSize", "file_size"))?.takeIf { it >= 0L } ?: record.sizeBytes,
            statsResolved = true,
        )
    }

    fun toSharedLinkFile(json: JsonObject): SharedLinkFile? {
        val id = directString(json, listOf("fileId", "id", "resId")) ?: return null
        val name = directString(json, listOf("fileName", "name", "resName", "title")) ?: return null
        val explicitDir = json["isDir"] ?: json["dir"] ?: json["directoryType"]
        val resType = directInt(json, listOf("resType"))
        val isFolder = when {
            explicitDir != null -> truthyDirectory(explicitDir)
            resType != null -> resType == 2
            else -> false
        }
        val size = (JsonDeep.findLong(json, listOf("size", "fileSize", "resSize")) ?: 0L).coerceAtLeast(0L)
        val gcid = JsonDeep.findString(json, listOf("gcid", "gcId", "etag", "hash")).orEmpty()
        return SharedLinkFile(id = id, name = name, isFolder = isFolder, size = if (isFolder) 0L else size, etag = gcid)
    }

    fun toSharedLinkInfo(summary: JsonObject, fallbackTitle: String?): SharedLinkInfo {
        val title = JsonDeep.findString(summary, listOf("title", "shareTitle", "name"))
            ?: fallbackTitle?.ifBlank { null }
            ?: "光鸭分享"
        val owner = JsonDeep.findString(summary, listOf("nickName", "nickname", "userName", "ownerName")).orEmpty()
        val avatar = JsonDeep.findString(summary, listOf("avatar", "headImg", "ownerAvatar")).orEmpty()
        val hasPwd = JsonDeep.findBoolean(summary, listOf("hasPwd", "needCode", "needPasscode")) ?: false
        val expired = JsonDeep.findBoolean(summary, listOf("expired", "isExpired")) ?: false
        return SharedLinkInfo(
            shareName = title,
            sharerName = owner,
            sharerAvatar = avatar,
            hasPwd = hasPwd,
            expired = expired,
            expiration = "",
        )
    }

    fun extractDownloadUrl(root: JsonObject): String? {
        val keys = listOf(
            "url", "dlink", "downloadUrl", "download_url", "downloadlink", "download_link",
            "signedUrl", "signedURL", "signed_url", "signedlink", "signed_link",
        )
        return JsonDeep.findString(root, keys)?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
    }

    fun parseShareLink(text: String): SharedLinkRef? {
        val urlMatch = GUANGYA_SHARE_PATTERN.find(text) ?: return null
        val shareId = urlMatch.groupValues[1]
        val fullUrl = urlMatch.groupValues[0].replace("&amp;", "&", ignoreCase = true)
        val queryCode = Regex("[?&]code=([A-Za-z0-9]{1,12})", RegexOption.IGNORE_CASE)
            .find(fullUrl)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val afterStart = urlMatch.range.last + 1
        val rawAfter = text.substring(afterStart, minOf(text.length, afterStart + 80))
        val stopAt = NEXT_URL_OR_BARE_CODE_PATTERN.find(rawAfter)?.range?.first ?: rawAfter.length
        val textCode = GUANGYA_CODE_PATTERN.find(rawAfter.substring(0, stopAt))
            ?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return SharedLinkRef(shareKey = shareId, sharePwd = queryCode.ifBlank { textCode })
    }

    private fun shareIdFromUrl(url: String): String? =
        GUANGYA_SHARE_PATTERN.find(url)?.groupValues?.getOrNull(1)?.ifBlank { null }

    private fun shareCodeFromUrl(url: String): String? =
        Regex("[?&]code=([A-Za-z0-9]{1,12})", RegexOption.IGNORE_CASE)
            .find(url.replace("&amp;", "&", ignoreCase = true))?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }

    private fun directString(obj: JsonObject, keys: List<String>): String? =
        keys.firstNotNullOfOrNull { key ->
            (obj[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
        }

    private fun directInt(obj: JsonObject, keys: List<String>): Int? =
        keys.firstNotNullOfOrNull { key ->
            val p = obj[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.intOrNull ?: p.doubleOrNull?.toInt() ?: p.contentOrNull?.trim()?.toIntOrNull()
        }

    private fun truthyDirectory(el: JsonElement): Boolean {
        val p = el as? JsonPrimitive ?: return false
        p.booleanOrNull?.let { return it }
        p.intOrNull?.let { return it == 1 }
        val text = p.contentOrNull?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return text == "1" || text == "true" || text == "folder" || text == "dir"
    }

    private fun parseTimestampMillis(obj: JsonObject, keys: List<String>): Long {
        for (key in keys) {
            val raw = obj[key] ?: continue
            val p = raw as? JsonPrimitive ?: continue
            val num = p.longOrNull ?: p.contentOrNull?.trim()?.toLongOrNull()
            if (num != null && num > 0L) {
                return if (num > 9_999_999_999L) num else num * 1000L
            }
            val text = p.contentOrNull?.trim().orEmpty()
            if (text.isNotEmpty()) {
                for (pattern in DATE_PATTERNS) {
                    val parsed = runCatching {
                        SimpleDateFormat(pattern, Locale.US).apply {
                            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
                        }.parse(text)?.time
                    }.getOrNull()
                    if (parsed != null && parsed > 0L) return parsed
                }
            }
        }
        return 0L
    }

    private val DATE_PATTERNS = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
    )

    private val GUANGYA_SHARE_PATTERN = Regex(
        "(?:^|(?<![A-Za-z0-9/?&=#._-]))https?://(?:www\\.)?guangyapan\\.com/s/([A-Za-z0-9_-]+)(?:\\?[^\\s\"'<>()\\[\\]]*)?",
        RegexOption.IGNORE_CASE,
    )
    private val NEXT_URL_OR_BARE_CODE_PATTERN = Regex(
        "(?i)https?://|(?<![A-Za-z0-9_-])[A-Za-z0-9]{4,10}-[A-Za-z0-9]{3,10}(?![A-Za-z0-9_-])",
    )
    private val GUANGYA_CODE_PATTERN = Regex(
        "(?:提取码|访问码|密码)\\s*[:：]?\\s*([A-Za-z0-9]{1,12})",
        RegexOption.IGNORE_CASE,
    )
}
