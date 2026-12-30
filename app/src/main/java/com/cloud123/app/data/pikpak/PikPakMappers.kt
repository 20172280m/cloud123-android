package com.cloud123.app.data.pikpak

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.OnlineSubtitleCandidate
import com.cloud123.app.data.OnlineSubtitleService
import com.cloud123.app.data.OnlineSubtitleSource
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.UserProfile
import io.github.nihildigit.pikpak.CloudSubtitle
import io.github.nihildigit.pikpak.CloudSubtitleSource
import io.github.nihildigit.pikpak.DeviceAuthorizationException
import io.github.nihildigit.pikpak.DeviceAuthorizationFailureReason
import io.github.nihildigit.pikpak.DriveTask
import io.github.nihildigit.pikpak.FileDetail
import io.github.nihildigit.pikpak.FileKind
import io.github.nihildigit.pikpak.FileStat
import io.github.nihildigit.pikpak.InteractiveLoginRequiredException
import io.github.nihildigit.pikpak.PikPakException
import io.github.nihildigit.pikpak.QuotaResponse
import io.github.nihildigit.pikpak.ShareStatus
import io.github.nihildigit.pikpak.ShareSummary
import io.github.nihildigit.pikpak.ShareUnavailableException
import io.github.nihildigit.pikpak.TaskPhase
import io.github.nihildigit.pikpak.UserProfile as SdkUserProfile
import java.util.Locale

/** pikpak-kotlin SDK 模型与异常到云合领域模型的统一映射层。 */
object PikPakMappers {

    fun toPanFile(stat: FileStat): PanFile {
        val size = stat.sizeBytes.coerceAtLeast(0L)
        return PanFile(
            id = stat.id,
            name = stat.name,
            isFolder = stat.isFolder,
            size = if (stat.isFolder) 0L else size,
            downloadSize = if (stat.isFolder) 0L else size,
            modifiedAt = PikPakConfig.parseIsoMillis(stat.modifiedTime),
            createdAt = PikPakConfig.parseIsoMillis(stat.createdTime),
            isSystem = false,
            parentId = PikPakConfig.fromApiParentId(stat.parentId),
            etag = stat.hash,
            s3KeyFlag = stat.mimeType,
            downloadUrl = "",
            thumbnail = stat.thumbnailLink.ifBlank { stat.iconLink },
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = if (stat.trashed) PikPakConfig.parseIsoMillis(stat.deleteTime).takeIf { it > 0L }
                ?: PikPakConfig.parseIsoMillis(stat.modifiedTime) else 0L,
            trashed = stat.trashed,
        )
    }

    fun toPanFile(detail: FileDetail): PanFile {
        val size = detail.sizeBytes.coerceAtLeast(0L)
        val isFolder = detail.kind == FileKind.FOLDER
        return PanFile(
            id = detail.id,
            name = detail.name,
            isFolder = isFolder,
            size = if (isFolder) 0L else size,
            downloadSize = if (isFolder) 0L else size,
            modifiedAt = PikPakConfig.parseIsoMillis(detail.modifiedTime),
            createdAt = PikPakConfig.parseIsoMillis(detail.createdTime),
            isSystem = false,
            parentId = PikPakConfig.fromApiParentId(detail.parentId),
            etag = detail.hash,
            s3KeyFlag = detail.mimeType,
            downloadUrl = detail.downloadUrl.orEmpty(),
            thumbnail = "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
            trashedAt = if (detail.trashed) PikPakConfig.parseIsoMillis(detail.deleteTime).takeIf { it > 0L }
                ?: PikPakConfig.parseIsoMillis(detail.modifiedTime) else 0L,
            trashed = detail.trashed,
        )
    }

    fun toUserProfile(
        profile: SdkUserProfile,
        quota: QuotaResponse?,
        fallbackLabel: String = "",
    ): UserProfile {
        val isVip = quota?.userType == 1
        val memberLabel = when (quota?.userType) {
            1 -> "PikPak 会员"
            2 -> "普通用户"
            else -> if (isVip) "PikPak 会员" else "普通用户"
        }
        val displayName = profile.name.trim()
            .ifBlank { profile.email.trim() }
            .ifBlank { profile.phoneNumber.trim() }
            .ifBlank { fallbackLabel.trim() }
            .ifBlank { "PikPak 用户" }
        return UserProfile(
            uid = 0L,
            nickname = displayName,
            avatarUrl = profile.avatarUrl.orEmpty(),
            passport = profile.phoneNumber.ifBlank { fallbackLabel },
            mail = profile.email,
            authentication = true,
            isVip = isVip,
            vipLevel = if (isVip) 1 else 0,
            vipExpire = quota?.expiresAt.orEmpty(),
            spaceUsed = quota?.quota?.usageBytes?.coerceAtLeast(0L) ?: 0L,
            spaceTotal = quota?.quota?.limitBytes?.coerceAtLeast(0L) ?: 0L,
            fileCount = 0L,
            safeBoxFileId = 0L,
            growthLevel = 0,
            provider = CloudProvider.PIKPAK,
            rawUid = profile.sub,
            memberLabel = memberLabel,
        )
    }

    fun toShareRecord(summary: ShareSummary): ShareRecord {
        val fileCount = summary.fileNum.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val isFolder = when {
            fileCount > 1 -> true
            summary.fileKind == FileKind.FOLDER -> true
            summary.fileKind == FileKind.FILE -> false
            else -> null
        }
        val expired = summary.shareStatus != ShareStatus.OK
        val rawExp = summary.expirationAt.trim()
        val expiration = when {
            rawExp.isEmpty() || rawExp == "-1" -> ""
            else -> rawExp
        }
        val customBase = summary.shareUrl.ifBlank { PikPakConfig.shareUrl(summary.shareId) }
        return ShareRecord(
            provider = com.cloud123.app.core.CloudProvider.PIKPAK,
            shareId = summary.shareId,
            shareName = summary.title.ifBlank { "PikPak 分享" },
            shareKey = summary.shareId,
            sharePwd = summary.passCode,
            fileCount = fileCount,
            createdAt = PikPakConfig.parseIsoMillis(summary.createTime),
            expiration = expiration,
            expired = expired,
            previewCount = summary.viewCount.toIntOrNull()?.takeIf { it >= 0 },
            downloadCount = null,
            saveCount = summary.restoreCount.toIntOrNull()?.takeIf { it >= 0 },
            sizeBytes = summary.fileSize.toLongOrNull()?.takeIf { it >= 0L },
            fileIds = listOfNotNull(summary.fileId.takeIf { it.isNotBlank() }),
            customUrlBase = customBase,
            statsResolved = true,
            isFolder = isFolder,
        )
    }

    fun toSharedLinkFile(stat: FileStat): SharedLinkFile = SharedLinkFile(
        id = stat.id,
        name = stat.name,
        isFolder = stat.isFolder,
        size = if (stat.isFolder) 0L else stat.sizeBytes.coerceAtLeast(0L),
        etag = stat.hash,
    )

    fun toOfflineTask(task: DriveTask): OfflineTask {
        val status = when (task.phase) {
            TaskPhase.COMPLETE -> 2
            TaskPhase.ERROR -> 1
            TaskPhase.RUNNING -> 0
            TaskPhase.PENDING -> 3
            else -> 0
        }
        val size = task.fileSize.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val progress = task.progress.coerceIn(0, 100)
        val downloaded = if (size > 0L) (size * progress) / 100L else 0L
        val parentId = task.params["parent_id"].orEmpty()
        return OfflineTask(
            id = task.id,
            infoHash = task.params["info_hash"] ?: com.cloud123.app.data.ResourceLinkTools.extractInfoHash(
                extractPikPakRetryUrl(task.params).orEmpty(),
            ).orEmpty(),
            name = task.name.ifBlank { task.fileName }.ifBlank { "离线任务" },
            size = size,
            downloaded = downloaded,
            progress = progress,
            speed = 0L,
            status = status,
            failReason = if (status == 1) task.message.ifBlank { "离线任务失败" } else "",
            createdAt = PikPakConfig.parseIsoMillis(task.createdTime),
            finishedAt = if (status == 2) PikPakConfig.parseIsoMillis(task.updatedTime) else 0L,
            type = 1,
            fileId = task.fileId,
            parentFileId = PikPakConfig.fromApiParentId(parentId),
        )
    }

    /**
     * 将 FileDetail 中的直链与高画质转码候选按优先级去重排序，供播放器与下载器消费。
     * 当 [includeTranscoded] 为 false 时仅保留原画/原始二进制直链（避免 CID 采样误读转码流）。
     */
    fun extractDownloadUrls(detail: FileDetail, includeTranscoded: Boolean = true): List<String> {
        val urls = LinkedHashSet<String>()
        detail.downloadUrl?.takeIf { it.isNotBlank() }?.let { urls += it }
        detail.octetStream.url.takeIf { it.isNotBlank() }?.let { urls += it }
        if (includeTranscoded) {
            detail.links.values.forEach { link ->
                link.url.takeIf { it.isNotBlank() }?.let { urls += it }
            }
        } else {
            detail.links["application/octet-stream"]?.url?.takeIf { it.isNotBlank() }?.let { urls += it }
        }
        val mediaCandidates = if (includeTranscoded) detail.medias else detail.medias.filter { it.isOrigin }
        mediaCandidates
            .sortedByDescending { variant ->
                val height = variant.video?.height ?: 0
                val originBonus = if (variant.isOrigin) 100_000 else 0
                originBonus + height
            }
            .forEach { variant ->
                variant.url?.takeIf { it.isNotBlank() }?.let { urls += it }
            }
        return urls.toList()
    }

    /** 将 PikPak 官方 /oracle/subtitle 返回映射为播放器在线字幕候选，过滤不支持格式并按语言与评分排序。 */
    fun toOnlineSubtitleCandidates(subtitles: List<CloudSubtitle>): List<OnlineSubtitleCandidate> {
        val seenUrls = HashSet<String>()
        data class Ranked(val candidate: OnlineSubtitleCandidate, val langRank: Int, val score: Long, val sourceRank: Int)
        val ranked = mutableListOf<Ranked>()
        subtitles.forEachIndexed { index, sub ->
            val url = sub.url.trim()
            if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                return@forEachIndexed
            }
            val format = OnlineSubtitleService.normalizeFormat(sub.ext.trim().trimStart('.')) ?: return@forEachIndexed
            if (!seenUrls.add(url.lowercase(Locale.ROOT))) return@forEachIndexed

            val title = sub.name.trim().ifBlank { "PikPak 云端字幕 ${index + 1}" }
            val normalizedLangs = sub.languages
                .mapNotNull { normalizeSubtitleLanguage(it) }
                .distinct()
            val langLabel = normalizedLangs.joinToString("/").ifBlank { "未知语言" }
            val (sourceLabel, sourceRank) = when (sub.source) {
                CloudSubtitleSource.UPLOADED -> "用户上传" to 0
                CloudSubtitleSource.EXTRACTED -> "视频提取" to 1
                CloudSubtitleSource.SPEECH -> "语音识别" to 2
                else -> "官方云端" to 3
            }
            ranked += Ranked(
                candidate = OnlineSubtitleCandidate(
                    id = "pikpak:${url.hashCode()}:$index",
                    source = OnlineSubtitleSource.PIKPAK,
                    title = title,
                    format = format,
                    language = langLabel,
                    isHashMatch = true,
                    detailText = sourceLabel,
                    downloadUrl = url,
                ),
                langRank = subtitleLanguageRank(langLabel),
                score = sub.score,
                sourceRank = sourceRank,
            )
        }
        return ranked
            .sortedWith(
                compareByDescending<Ranked> { it.langRank }
                    .thenByDescending { it.score }
                    .thenBy { it.sourceRank },
            )
            .take(MAX_CLOUD_SUBTITLES)
            .map { it.candidate }
    }

    private fun normalizeSubtitleLanguage(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return when (trimmed.lowercase(Locale.ROOT).replace('_', '-')) {
            "zh-cn", "zh-hans", "zh-sg", "chs", "sc", "simp" -> "简体"
            "zh-tw", "zh-hk", "zh-hant", "cht", "tc", "trad" -> "繁体"
            "zh", "zho", "chi" -> "中文"
            "en", "eng", "en-us", "en-gb" -> "英文"
            "ja", "jpn", "ja-jp" -> "日文"
            "ko", "kor", "ko-kr" -> "韩文"
            else -> trimmed
        }
    }

    private fun subtitleLanguageRank(label: String): Int {
        val lower = label.lowercase(Locale.ROOT)
        return when {
            lower.contains("简体") || lower.contains("简中") -> 2
            lower.contains("繁体") || lower.contains("繁中") || lower.contains("双语") || lower.contains("中") -> 1
            else -> 0
        }
    }

    private const val MAX_CLOUD_SUBTITLES = 20

    /** 将 SDK 异常转换为云合异常（交互登录失效转换为 AuthExpiredException）。 */
    fun rethrowAsAppError(error: Throwable): Nothing {
        if (error is InteractiveLoginRequiredException) {
            throw AuthExpiredException("PikPak 登录已过期，请重新登录")
        }
        if (error is AuthExpiredException || error is ApiException) throw error
        throw ApiException(friendlyError(error))
    }

    fun friendlyError(error: Throwable): String = when (error) {
        is InteractiveLoginRequiredException -> "PikPak 登录已过期，请重新登录"
        is DeviceAuthorizationException -> when (error.reason) {
            DeviceAuthorizationFailureReason.EXPIRED_TOKEN -> "授权已过期，请刷新重试"
            DeviceAuthorizationFailureReason.ACCESS_DENIED -> "已取消授权登录"
            else -> "浏览器授权失败：${error.errorDescription ?: error.errorMessage}"
        }
        is ShareUnavailableException -> when (error.status) {
            ShareStatus.PASS_CODE_EMPTY -> "该分享需要提取码，请输入提取码后重试"
            ShareStatus.PASS_CODE_ERROR -> "提取码错误，请核对后重试"
            ShareStatus.DELETED -> "该分享已取消或源文件已删除"
            ShareStatus.EXPIRED -> "该分享已过期"
            ShareStatus.NOT_FOUND -> "未找到该 PikPak 分享"
            else -> error.statusText.ifBlank { "分享不可访问（${error.status}）" }
        }
        is PikPakException -> {
            val msg = error.errorMessage.lowercase()
            when {
                msg.contains("invalid_grant") || msg.contains("invalid_account") || msg.contains("password") ->
                    "账号或密码错误，请核对后重试"
                msg.contains("file_restore_own") -> "不能转存自己创建的分享"
                msg.contains("file_space_not_enough") || msg.contains("quota") -> "PikPak 云端空间不足"
                msg.contains("file_move_or_copy_to_cur") -> "不能移动到当前目录或自身子目录"
                msg.contains("captcha") -> "人机校验未通过，请稍后重试"
                else -> error.errorDescription?.takeIf { it.isNotBlank() }
                    ?: error.errorMessage.takeIf { it.isNotBlank() }
                    ?: "PikPak 请求失败（${error.errorCode}）"
            }
        }
        else -> error.message?.takeIf { it.isNotBlank() } ?: "PikPak 操作失败"
    }
}
