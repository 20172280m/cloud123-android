package com.cloud123.app.data.pan115

import com.cloud123.app.data.shareBytes
import com.cloud123.app.data.shareCount
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.UserProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal object Pan115Mappers {
    private val shanghaiTz: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    fun normalizeParentId(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return clean.ifEmpty { "0" }
    }

    /** 将 `webapi.115.com/files` 或 `files/search` 单行映射为 [PanFile]（`s3KeyFlag` 存放 115 `pickCode`）。 */
    fun toPanFile(obj: JsonObject): PanFile? {
        val fid = directString(obj, "fid").orEmpty()
        val cid = directString(obj, "cid").orEmpty()
        val pid = directString(obj, "pid").orEmpty()
        val name = directString(obj, "n") ?: directString(obj, "fn") ?: directString(obj, "file_name") ?: return null
        val isFolder = fid.isEmpty()
        val id = if (isFolder) cid.ifEmpty { directString(obj, "id").orEmpty() } else fid
        if (id.isBlank()) return null
        val parentId = normalizeParentId(if (isFolder) pid else cid)
        val size = if (isFolder) 0L else (directLong(obj, "s") ?: directLong(obj, "fs") ?: 0L).coerceAtLeast(0L)
        val sha1 = directString(obj, "sha").orEmpty()
        val pickCode = directString(obj, "pc") ?: directString(obj, "pick_code") ?: ""
        val thumb = directString(obj, "u") ?: directString(obj, "thumb") ?: ""
        val createdAt = parseAnyTimestampMs(directString(obj, "tp") ?: directString(obj, "te"))
        val modifiedAt = parseAnyTimestampMs(directString(obj, "t") ?: directString(obj, "te"))
        return PanFile(
            id = id,
            name = name,
            isFolder = isFolder,
            size = size,
            downloadSize = size,
            modifiedAt = if (modifiedAt > 0L) modifiedAt else createdAt,
            createdAt = if (createdAt > 0L) createdAt else modifiedAt,
            isSystem = false,
            parentId = parentId,
            etag = sha1,
            s3KeyFlag = pickCode,
            downloadUrl = "",
            thumbnail = thumb,
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = 0L,
            folderSize = null,
            folderFileCount = null,
            folderDirCount = null,
            cloudStarred = pan115Flag(obj, "m", "is_mark", "ism", "star"),
            cloudPinned = pan115Flag(obj, "is_top", "top"),
            trashed = false,
        )
    }

    /** 将 `webapi.115.com/rb` 回收站单行映射为 [PanFile]（`id` 保存回收站 `rid` 以便还原/彻底删除）。 */
    fun toTrashFile(obj: JsonObject): PanFile? {
        val id = directString(obj, "id") ?: directString(obj, "rid") ?: return null
        val name = directString(obj, "file_name") ?: directString(obj, "n") ?: return null
        val type = directString(obj, "type").orEmpty()
        val ico = directString(obj, "ico").orEmpty()
        val isFolder = type == "2" || ico.equals("folder", ignoreCase = true) || directString(obj, "file_size") == null && directLong(obj, "s") == null
        val size = if (isFolder) 0L else (directLong(obj, "file_size") ?: directLong(obj, "s") ?: 0L).coerceAtLeast(0L)
        val deletedAt = parseAnyTimestampMs(directString(obj, "dtime"))
        return PanFile(
            id = id,
            name = name,
            isFolder = isFolder,
            size = size,
            downloadSize = size,
            modifiedAt = deletedAt,
            createdAt = deletedAt,
            isSystem = false,
            parentId = normalizeParentId(directString(obj, "cid") ?: directString(obj, "pid")),
            etag = directString(obj, "sha").orEmpty(),
            s3KeyFlag = directString(obj, "pc").orEmpty(),
            downloadUrl = "",
            thumbnail = directString(obj, "ico_url").orEmpty(),
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = deletedAt,
            trashed = true,
        )
    }

    /** 将 `webapi.115.com/files/get_info` 响应映射为 [PanFile]。 */
    fun toFileInfo(obj: JsonObject): PanFile? {
        val dataArr = obj["data"] as? JsonArray
        val row = (dataArr?.firstOrNull() as? JsonObject) ?: (obj["data"] as? JsonObject) ?: obj
        val fid = directString(row, "file_id") ?: directString(row, "fid") ?: ""
        val cid = directString(row, "category_id") ?: directString(row, "cid") ?: ""
        val pid = directString(row, "parent_id") ?: directString(row, "pid") ?: "0"
        val name = directString(row, "file_name") ?: directString(row, "n") ?: return null
        val isFolder = (directString(row, "file_category") == "0") || fid.isEmpty()
        val id = if (isFolder) cid.ifEmpty { pid } else fid
        if (id.isBlank()) return null
        val size = if (isFolder) 0L else (directLong(row, "size_byte") ?: directLong(row, "file_size") ?: directLong(row, "s") ?: 0L).coerceAtLeast(0L)
        val pickCode = directString(row, "pick_code") ?: directString(row, "pc") ?: ""
        val sha1 = directString(row, "sha1") ?: directString(row, "sha") ?: ""
        val parentId = normalizeParentId(if (isFolder) pid else cid)
        val createdAt = parseAnyTimestampMs(directString(row, "ptime") ?: directString(row, "user_ptime") ?: directString(row, "tp"))
        val modifiedAt = parseAnyTimestampMs(directString(row, "utime") ?: directString(row, "user_utime") ?: directString(row, "t"))
        return PanFile(
            id = id,
            name = name,
            isFolder = isFolder,
            size = size,
            downloadSize = size,
            modifiedAt = if (modifiedAt > 0L) modifiedAt else createdAt,
            createdAt = if (createdAt > 0L) createdAt else modifiedAt,
            isSystem = false,
            parentId = parentId,
            etag = sha1,
            s3KeyFlag = pickCode,
            downloadUrl = "",
            cloudStarred = pan115Flag(row, "m", "is_mark", "ism", "star"),
            cloudPinned = pan115Flag(row, "is_top", "top"),
            thumbnail = directString(row, "thumb_url") ?: directString(row, "u") ?: "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashed = false,
        )
    }

    fun toUserProfile(navJson: JsonObject, spaceJson: JsonObject?): UserProfile {
        val navData = navJson["data"] as? JsonObject ?: navJson
        val uidStr = JsonDeep.findString(navData, listOf("user_id", "uid", "id")).orEmpty()
        val nickname = JsonDeep.findString(navData, listOf("user_name", "name", "nickname")) ?: "115用户"
        val avatar = JsonDeep.findString(navData, listOf("face", "avatar", "head_img")).orEmpty()
        val vipRaw = JsonDeep.findInt(navData, listOf("vip", "is_vip")) ?: 0
        val expireSec = JsonDeep.findLong(navData, listOf("expire")) ?: 0L
        val expireStr = if (expireSec > 0L) {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = shanghaiTz }.format(java.util.Date(expireSec * 1000L))
        } else ""
        val spaceRoot = spaceJson?.let { it["data"] as? JsonObject ?: it }
        val spaceInfo = spaceRoot?.get("space_info") as? JsonObject ?: spaceRoot
        val allTotal = (spaceInfo?.get("all_total") as? JsonObject)?.let { directLong(it, "size") }
            ?: JsonDeep.findLong(spaceInfo, listOf("all_total", "total_size", "total")) ?: 0L
        val allUse = (spaceInfo?.get("all_use") as? JsonObject)?.let { directLong(it, "size") }
            ?: JsonDeep.findLong(spaceInfo, listOf("all_use", "used_size", "used")) ?: 0L
        val vipLabel = when {
            vipRaw >= 2 -> "长期/超级VIP"
            vipRaw == 1 -> "VIP"
            else -> "普通用户"
        }
        return UserProfile(
            uid = uidStr.toLongOrNull() ?: 0L,
            nickname = nickname,
            avatarUrl = avatar,
            passport = "",
            mail = "",
            authentication = true,
            isVip = vipRaw > 0,
            vipLevel = vipRaw,
            vipExpire = expireStr,
            spaceUsed = allUse.coerceAtLeast(0L),
            spaceTotal = allTotal.coerceAtLeast(0L),
            provider = CloudProvider.PAN115,
            rawUid = uidStr,
            memberLabel = vipLabel,
        )
    }

    /** 下载完成后仍可能因空间不足而未能转存到网盘。 */
    fun toOfflineTask(obj: JsonObject): OfflineTask? {
        val hash = directString(obj, "info_hash") ?: return null
        val name = directString(obj, "name") ?: directString(obj, "url") ?: hash
        val size = (directLong(obj, "size") ?: 0L).coerceAtLeast(0L)
        val rawStatus = directInt(obj, "status") ?: 0
        val saveFailed = rawStatus == 2 && directInt(obj, "move") == -1
        val display = directString(obj, "display_status")
        val mappedStatus = when {
            saveFailed || rawStatus == -1 || display == "failed" || display == "forbidden" -> 1
            rawStatus == 2 || display == "finished" -> 2
            rawStatus == 0 -> 3
            else -> 0
        }
        val percentRaw = directString(obj, "percentDone")?.toDoubleOrNull() ?: 0.0
        val progress = percentRaw.toInt().coerceIn(0, 100)
        val speed = (directString(obj, "rateDownload")?.toDoubleOrNull() ?: 0.0).toLong().coerceAtLeast(0L)
        val downloaded = if (mappedStatus == 2) size else ((size * progress) / 100L)
        val addTime = parseAnyTimestampMs(directString(obj, "add_time"))
        val updateTime = parseAnyTimestampMs(directString(obj, "last_update"))
        return OfflineTask(
            id = hash,
            infoHash = hash,
            name = name,
            size = size,
            downloaded = downloaded,
            progress = if (mappedStatus == 2) 100 else progress,
            speed = speed,
            status = mappedStatus,
            failReason = if (mappedStatus == 1) {
                (directString(obj, "msg")
                    ?: directString(obj, "err_msg")
                    ?: directString(obj, "error_msg")
                    ?: directString(obj, "status_text"))
                    .orEmpty()
                    .ifBlank { if (saveFailed) "网盘空间不足，未能转存" else "离线下载失败" }
            } else "",
            createdAt = addTime,
            finishedAt = if (mappedStatus == 2) updateTime else 0L,
            type = 1,
            fileId = directString(obj, "file_id").orEmpty(),
            parentFileId = normalizeParentId(directString(obj, "wp_path_id")),
        )
    }

    fun toShareRecord(obj: JsonObject): ShareRecord? {
        val code = directString(obj, "share_code") ?: return null
        val title = directString(obj, "share_title") ?: directString(obj, "file_name") ?: code
        val pwd = directString(obj, "receive_code").orEmpty()
        val shareUrl = directString(obj, "share_url").orEmpty()
            .substringBefore('?')
            .ifBlank { "https://115cdn.com/s/$code" }
        val state = directInt(obj, "share_state") ?: 1
        val expired = state != 1
        val createTime = parseAnyTimestampMs(directString(obj, "create_time"))
        val expireTime = directString(obj, "share_ex_time").orEmpty()
        val expireText = if (expireTime.isBlank() || expireTime == "-1" || expireTime == "0") "" else {
            val ms = parseAnyTimestampMs(expireTime)
            if (ms > 0L) SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = shanghaiTz }.format(java.util.Date(ms)) else expireTime
        }
        val files = obj.shareCount("file_count") ?: 0
        val folders = obj.shareCount("folder_count") ?: 0
        val fileNum = (obj.shareCount("file_num")?.takeIf { it > 0 } ?: (files + folders)).coerceAtLeast(1)
        val explicitIsDir = directInt(obj, "is_dir")
        val explicitCategory = directInt(obj, "file_category")
        val isFolder = when {
            fileNum > 1 -> true
            explicitIsDir != null -> explicitIsDir == 1
            explicitCategory != null -> explicitCategory == 0
            else -> null
        }
        return ShareRecord(
            provider = com.cloud123.app.core.CloudProvider.PAN115,
            shareId = code,
            shareName = title,
            shareKey = code,
            sharePwd = pwd,
            fileCount = fileNum,
            createdAt = createTime,
            expiration = expireText,
            expired = expired,
            // have_vio_file 是违规标识，不能用作浏览次数。
            previewCount = obj.shareCount("view_count", "browse_count"),
            downloadCount = obj.shareCount("total_down", "download_count"),
            saveCount = obj.shareCount("receive_count"),
            sizeBytes = obj.shareBytes("file_size"),
            customUrlBase = shareUrl,
            isFolder = isFolder,
        )
    }

    fun toSharedLinkInfo(snapData: JsonObject): SharedLinkInfo {
        val shareInfo = snapData["shareinfo"] as? JsonObject ?: snapData
        val userInfo = snapData["userinfo"] as? JsonObject
        val title = directString(shareInfo, "share_title").orEmpty().ifBlank { "115分享" }
        val sharer = userInfo?.let { directString(it, "user_name") }.orEmpty().ifBlank { "115用户" }
        val avatar = userInfo?.let { directString(it, "face") }.orEmpty()
        val state = directInt(shareInfo, "share_state") ?: 1
        val expireTime = directString(shareInfo, "share_ex_time").orEmpty()
        val expireText = if (expireTime.isBlank() || expireTime == "-1" || expireTime == "0") "" else {
            val ms = parseAnyTimestampMs(expireTime)
            if (ms > 0L) SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = shanghaiTz }.format(java.util.Date(ms)) else expireTime
        }
        return SharedLinkInfo(
            shareName = title,
            sharerName = sharer,
            sharerAvatar = avatar,
            hasPwd = (directString(shareInfo, "has_pwd") == "1") || !directString(shareInfo, "receive_code").isNullOrBlank(),
            expired = state != 1,
            expiration = expireText,
        )
    }

    fun toSharedLinkFile(obj: JsonObject): SharedLinkFile? {
        val fid = directString(obj, "fid").orEmpty()
        val cid = directString(obj, "cid").orEmpty()
        val name = directString(obj, "n") ?: return null
        val isFolder = fid.isEmpty()
        val id = if (isFolder) cid else fid
        if (id.isBlank()) return null
        val size = if (isFolder) 0L else (directLong(obj, "s") ?: 0L).coerceAtLeast(0L)
        return SharedLinkFile(
            id = id,
            name = name,
            isFolder = isFolder,
            size = size,
            etag = directString(obj, "sha").orEmpty(),
        )
    }

    internal fun parseAnyTimestampMs(raw: String?): Long {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty() || s == "0") return 0L
        s.toLongOrNull()?.let { num ->
            return if (num > 10_000_000_000L) num else num * 1000L
        }
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd")
        for (pattern in patterns) {
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { timeZone = shanghaiTz }.parse(s)?.time
            }.getOrNull()?.let { return it }
        }
        return 0L
    }

    internal fun parseSizeBytes(raw: String?): Long? {
        val text = raw?.trim().orEmpty().replace(",", "")
        if (text.isEmpty()) return null
        text.toLongOrNull()?.let { return it.coerceAtLeast(0L) }
        val match = Regex("^([0-9]+(?:\\.[0-9]+)?)\\s*([KMGTPE]?i?B|[KMGTPE])$", RegexOption.IGNORE_CASE).find(text)
            ?: return null
        val number = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase(Locale.US)
        val multiplier = when {
            unit == "B" -> 1.0
            unit.startsWith("K") -> 1024.0
            unit.startsWith("M") -> 1024.0 * 1024.0
            unit.startsWith("G") -> 1024.0 * 1024.0 * 1024.0
            unit.startsWith("T") -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            unit.startsWith("P") -> 1024.0 * 1024.0 * 1024.0 * 1024.0 * 1024.0
            unit.startsWith("E") -> 1024.0 * 1024.0 * 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> return null
        }
        return (number * multiplier).toLong().coerceAtLeast(0L)
    }

    internal fun directString(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    internal fun directLong(obj: JsonObject, key: String): Long? {
        val p = obj[key] as? JsonPrimitive ?: return null
        return p.longOrNull ?: p.contentOrNull?.toLongOrNull()
    }

    internal fun directInt(obj: JsonObject, key: String): Int? {
        val p = obj[key] as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.contentOrNull?.toIntOrNull()
    }
}
