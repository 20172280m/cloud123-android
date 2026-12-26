package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.ArchiveNode
import com.cloud123.app.data.ArchivePasswordRequired
import com.cloud123.app.model.PanFile
import io.github.nihildigit.pikpak.ArchiveEntry
import io.github.nihildigit.pikpak.ArchivePasswordException
import io.github.nihildigit.pikpak.DecompressProgress
import io.github.nihildigit.pikpak.TaskPhase
import io.github.nihildigit.pikpak.decompressArchive
import io.github.nihildigit.pikpak.getDecompressProgress
import io.github.nihildigit.pikpak.getFile
import io.github.nihildigit.pikpak.listArchive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 将 PikPak ArchiveEntry 映射为云合通用的 ArchiveNode（保留原始 path 供逐层浏览与选择性解压）。 */
internal fun mapPikPakArchiveEntry(entry: ArchiveEntry, parentPath: String): ArchiveNode {
    val cleanName = entry.name.trim().ifBlank { entry.path.trimEnd('/').substringAfterLast('/') }
    val normalizedParent = parentPath.trim().trim('/')
    val key = entry.path.trim().ifBlank {
        if (normalizedParent.isEmpty()) cleanName else "$normalizedParent/$cleanName"
    }
    return ArchiveNode(
        key = key,
        name = cleanName.ifBlank { key },
        size = if (entry.isFolder) 0L else entry.sizeBytes.coerceAtLeast(0L),
        isFolder = entry.isFolder,
        children = emptyList(),
        payload = buildJsonObject {
            put("path", entry.path.ifBlank { key })
            put("gcid", entry.gcid)
        },
    )
}

/**
 * PikPak 云端压缩包免解压浏览与选择性解压后端：
 * - 复用 pikpak-kotlin 的 `listArchive`（支持从未解压过的 zip/7z/rar 与加密包）；
 * - 复用 `decompressArchive` + `getDecompressProgress` 按所选路径云端解压至指定目录。
 */
class PikPakArchiveBackend(
    private val auth: PikPakAuthRepository,
) {
    private suspend fun resolveGcid(file: PanFile): String {
        val existing = file.etag.trim()
        if (existing.isNotEmpty()) return existing
        val fetched = auth.client().getFile(file.id).hash.trim()
        if (fetched.isEmpty()) {
            throw ApiException("未获取到压缩包哈希，请刷新目录后重试")
        }
        return fetched
    }

    /** 列出压缩包内指定目录层（path 为 "" 表示根目录）。 */
    suspend fun listLevel(
        file: PanFile,
        path: String = "",
        password: String = "",
    ): List<ArchiveNode> = try {
        val gcid = resolveGcid(file)
        val listing = auth.client().listArchive(
            fileId = file.id,
            gcid = gcid,
            path = path,
            password = password,
        )
        listing.files
            .map { mapPikPakArchiveEntry(it, path) }
            .sortedWith(compareByDescending<ArchiveNode> { it.isFolder }.thenBy { it.name.lowercase() })
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (pwd: ArchivePasswordException) {
        throw ArchivePasswordRequired(if (pwd.incorrect) "压缩包密码错误，请重新输入" else "请输入压缩包密码")
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    /** 云端解压所选路径；paths 为空表示解压全部。 */
    suspend fun extract(
        file: PanFile,
        targetParentId: String,
        password: String = "",
        paths: List<String> = emptyList(),
    ): DecompressProgress = try {
        val gcid = resolveGcid(file)
        val apiParent = PikPakConfig.toApiParentId(targetParentId)
        val task = auth.client().decompressArchive(
            fileId = file.id,
            gcid = gcid,
            toParentId = apiParent,
            password = password,
            paths = paths.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        )
        val taskId = task.taskId
        if (taskId.isBlank()) {
            throw ApiException("解压请求已提交，未返回任务 ID，请稍后到目标目录查看")
        }
        repeat(MAX_POLL_ATTEMPTS) {
            delay(POLL_INTERVAL_MS)
            val progress = auth.client().getDecompressProgress(taskId)
            when (progress.phase) {
                TaskPhase.COMPLETE -> return progress
                TaskPhase.ERROR -> throw ApiException(progress.errorDescription.ifBlank { "云端解压失败" })
            }
        }
        throw ApiException("解压任务仍在后台执行（$taskId），请稍后到目标目录查看")
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (pwd: ArchivePasswordException) {
        throw ArchivePasswordRequired(if (pwd.incorrect) "压缩包密码错误，请重新输入" else "请输入压缩包密码")
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    private companion object {
        const val MAX_POLL_ATTEMPTS = 60
        const val POLL_INTERVAL_MS = 1_000L
    }
}
