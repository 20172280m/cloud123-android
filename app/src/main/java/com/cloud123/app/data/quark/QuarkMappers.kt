package com.cloud123.app.data.quark

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.model.UserProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 夸克网盘 JSON 响应与领域模型映射工具。 */
object QuarkMappers {
    fun normalizeDirId(parentId: String): String {
        val clean = parentId.trim()
        return if (clean.isEmpty() || clean == "/") "0" else clean
    }

    fun sortExpr(sortKey: SortKey, ascending: Boolean): String {
        val field = when (sortKey) {
            SortKey.NAME -> "file_name"
            SortKey.SIZE -> "size"
            SortKey.MODIFIED -> "updated_at"
            SortKey.CREATED -> "created_at"
        }
        val dir = if (ascending) "asc" else "desc"
        return "file_type:asc,$field:$dir"
    }

    fun str(obj: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val v = (obj[k] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!v.isNullOrEmpty() && !v.equals("null", ignoreCase = true)) return v
        }
        return null
    }

    fun long(obj: JsonObject, vararg keys: String): Long? {
        for (k in keys) {
            val p = obj[k] as? JsonPrimitive ?: continue
            p.longOrNull?.let { return it }
            p.contentOrNull?.trim()?.toLongOrNull()?.let { return it }
        }
        return null
    }

    fun bool(obj: JsonObject, vararg keys: String): Boolean? {
        for (k in keys) {
            val p = obj[k] as? JsonPrimitive ?: continue
            p.booleanOrNull?.let { return it }
            when (p.contentOrNull?.trim()?.lowercase(Locale.ROOT)) {
                "true", "1" -> return true
                "false", "0" -> return false
            }
        }
        return null
    }

    private fun toMillis(raw: Long?): Long {
        if (raw == null || raw <= 0L) return 0L
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }

    fun toPanFile(obj: JsonObject, fallbackParent: String = "0", trashed: Boolean = false): PanFile? {
        val fid = if (trashed) {
            str(obj, "record_id", "fid") ?: return null
        } else {
            str(obj, "fid") ?: return null
        }
        val name = str(obj, "file_name", "name") ?: return null
        val fileType = long(obj, "file_type")
        val isDir = bool(obj, "dir") ?: (fileType == 0L)
        val size = if (isDir) 0L else (long(obj, "size") ?: 0L).coerceAtLeast(0L)
        val mtime = toMillis(long(obj, "updated_at", "l_updated_at"))
        val ctime = toMillis(long(obj, "created_at", "l_created_at"))
        val trashedAt = if (trashed) toMillis(long(obj, "deleted_at", "updated_at")) else 0L
        val parent = str(obj, "pdir_fid") ?: normalizeDirId(fallbackParent)
        val thumb = str(obj, "thumbnail", "preview_url", "big_thumbnail").orEmpty()
        val extra = str(obj, "obj_key", "md5", "sha1", "fid").orEmpty()
        return PanFile(
            id = fid,
            name = name,
            isFolder = isDir,
            size = size,
            downloadSize = size,
            modifiedAt = mtime,
            createdAt = ctime,
            isSystem = false,
            parentId = if (trashed) "0" else parent,
            etag = str(obj, "md5", "sha1").orEmpty(),
            s3KeyFlag = if (trashed) str(obj, "fid").orEmpty() else extra,
            downloadUrl = str(obj, "download_url").orEmpty(),
            thumbnail = thumb,
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = trashedAt,
            trashed = trashed,
        )
    }

    fun toUserProfile(
        account: JsonObject?,
        member: JsonObject?,
        cookieUid: String = "",
        fallbackUid: String = "",
    ): UserProfile {
        val accData = (account?.get("data") as? JsonObject) ?: account
        val memData = (member?.get("data") as? JsonObject) ?: member
        val accSuccess = (account?.get("success") as? JsonPrimitive)?.contentOrNull?.equals("true", true) == true
        val nicknameRaw = accData?.let { JsonDeep.findString(it, listOf("nickname", "name")) }
            ?: memData?.let { JsonDeep.findString(it, listOf("nickname", "name")) }
            ?: ""
        val nickname = nicknameRaw.ifBlank { "夸克用户" }
        val avatar = accData?.let { JsonDeep.findString(it, listOf("avatarUri", "avatar_url", "avatar")) }.orEmpty()
        val total = memData?.let { long(it, "total_capacity") ?: JsonDeep.findLong(it, listOf("total_capacity")) } ?: 0L
        val used = memData?.let { long(it, "use_capacity") ?: JsonDeep.findLong(it, listOf("use_capacity")) } ?: 0L
        val explicitUid = accData?.let { JsonDeep.findString(it, listOf("uid", "user_id", "userId", "suid")) ?: str(it, "id") }
            ?: memData?.let { JsonDeep.findString(it, listOf("uid", "user_id", "userId", "suid")) ?: str(it, "id") }
            ?: cookieUid.trim().takeIf { it.isNotEmpty() }
            ?: ""
        val hasVerifiedIdentity =
            (accData != null && accData.isNotEmpty() && (accSuccess || nicknameRaw.isNotBlank() || avatar.isNotBlank())) ||
                (memData != null && total > 0L)
        val uidRaw = explicitUid.ifBlank {
            if (hasVerifiedIdentity) fallbackUid.trim() else ""
        }
        val memberType = memData?.let { JsonDeep.findString(it, listOf("member_type")) }.orEmpty().uppercase(Locale.ROOT)
        val vipLevel = when {
            "SUPER_VIP" in memberType || "SVIP" in memberType -> 2
            "VIP" in memberType -> 1
            else -> 0
        }
        val memberLabel = when (vipLevel) {
            2 -> "SVIP"
            1 -> "VIP"
            else -> "普通用户"
        }
        return UserProfile(
            uid = uidRaw.toLongOrNull() ?: 0L,
            nickname = nickname,
            avatarUrl = avatar,
            isVip = vipLevel > 0,
            vipLevel = vipLevel,
            spaceUsed = used.coerceAtLeast(0L),
            spaceTotal = total.coerceAtLeast(0L),
            provider = CloudProvider.QUARK,
            rawUid = uidRaw,
            memberLabel = memberLabel,
        )
    }

    fun toShareRecord(obj: JsonObject): ShareRecord? {
        val shareId = str(obj, "share_id") ?: return null
        val pwdId = str(obj, "pwd_id") ?: shareId
        val title = str(obj, "title").orEmpty().ifBlank { "夸克分享 $pwdId" }
        val passcode = str(obj, "passcode").orEmpty()
        val rawUrl = str(obj, "share_url").orEmpty().ifBlank { QuarkConfig.sharePageUrl(pwdId) }
        val createdMs = toMillis(long(obj, "created_at"))
        val expiredMs = toMillis(long(obj, "expired_at"))
        val expiredType = (obj["expired_type"] as? JsonPrimitive)?.intOrNull ?: 1
        val status = (obj["status"] as? JsonPrimitive)?.intOrNull ?: 1
        val now = System.currentTimeMillis()
        val expired = status != 1 || (expiredType != 1 && expiredMs in 1..now)
        val clickPv = long(obj, "click_pv")?.takeIf { it >= 0L }
        val viewCount = long(obj, "view_count")?.takeIf { it >= 0L }
        val visitUsers = long(obj, "visit_user_count")?.takeIf { it >= 0L }
        val views = (clickPv ?: viewCount ?: visitUsers ?: 0L).coerceAtLeast(0L).toInt()
        val saves = (long(obj, "save_pv", "save_count") ?: 0L).coerceAtLeast(0L).toInt()
        val downloads = (long(obj, "download_pv", "download_count") ?: 0L).coerceAtLeast(0L).toInt()
        val expirationLabel = when {
            expired -> "已失效"
            expiredType == 1 -> "2099-12-31"
            expiredMs > 0L -> formatDate(expiredMs)
            else -> ""
        }
        val firstFile = obj["first_file"] as? JsonObject
        val firstFileDir = firstFile?.let { bool(it, "dir") }
        val firstFileType = long(obj, "first_file_type") ?: firstFile?.let { long(it, "file_type") }
        val fileNum = (long(obj, "file_num") ?: 0L).toInt().coerceAtLeast(1)
        val isFolder = when {
            fileNum > 1 -> true
            firstFileDir != null -> firstFileDir
            firstFileType == 0L -> true
            firstFileType != null && firstFileType > 0L -> false
            else -> null
        }
        return ShareRecord(
            shareId = shareId,
            shareName = title,
            shareKey = pwdId,
            sharePwd = passcode,
            fileCount = fileNum,
            createdAt = createdMs,
            expiration = expirationLabel,
            expired = expired,
            previewCount = views,
            downloadCount = downloads,
            saveCount = saves,
            fileIds = emptyList(),
            customUrlBase = rawUrl,
            isFolder = isFolder,
        )
    }

    fun toSharedLinkFile(obj: JsonObject): Pair<SharedLinkFile, String>? {
        val fid = str(obj, "fid") ?: return null
        val name = str(obj, "file_name", "name") ?: return null
        val fileType = long(obj, "file_type")
        val isDir = bool(obj, "dir") ?: (fileType == 0L)
        val size = if (isDir) 0L else (long(obj, "size") ?: 0L).coerceAtLeast(0L)
        val token = str(obj, "share_fid_token").orEmpty()
        return SharedLinkFile(
            id = fid,
            name = name,
            isFolder = isDir,
            size = size,
            etag = str(obj, "md5", "sha1").orEmpty(),
        ) to token
    }

    private fun formatDate(ms: Long): String {
        if (ms <= 0L) return ""
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(Date(ms))
    }
}
