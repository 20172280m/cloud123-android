package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask
import io.github.nihildigit.pikpak.CreateUrlResult
import io.github.nihildigit.pikpak.TaskPhase
import io.github.nihildigit.pikpak.clearOfflineTasks
import io.github.nihildigit.pikpak.createUrlFile
import io.github.nihildigit.pikpak.deleteOfflineTasks
import io.github.nihildigit.pikpak.listOfflineTasks
import io.github.nihildigit.pikpak.resolveMagnet
import kotlinx.coroutines.CancellationException

/**
 * PikPak 离线下载后端（复用 pikpak-kotlin 的 resolveMagnet / createUrlFile / listOfflineTasks）。
 * PikPak 离线任务下载整个磁力或直链，支持指定目标父目录。
 */
class PikPakOfflineBackend(
    private val auth: PikPakAuthRepository,
) : CloudOfflineBackend {

    override suspend fun listAll(): List<OfflineTask> = try {
        val cli = auth.client()
        val phases = "${TaskPhase.PENDING},${TaskPhase.RUNNING},${TaskPhase.COMPLETE},${TaskPhase.ERROR}"
        val collected = mutableListOf<OfflineTask>()
        var pageToken: String? = null
        val seen = HashSet<String>()
        do {
            val resp = cli.listOfflineTasks(phaseFilter = phases, limit = 500, pageToken = pageToken)
            resp.tasks.forEach { collected += PikPakMappers.toOfflineTask(it) }
            val next = resp.nextPageToken.orEmpty()
            pageToken = if (next.isNotEmpty() && seen.add(next)) next else null
        } while (pageToken != null)
        collected.sortedByDescending { it.createdAt }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun resolve(url: String): OfflineApi.Resolved {
        val clean = url.trim()
        require(clean.isNotEmpty()) { "请输入磁力或下载链接" }
        val isMagnet = clean.startsWith("magnet:", ignoreCase = true)
        if (!isMagnet && !clean.startsWith("http://", ignoreCase = true) && !clean.startsWith("https://", ignoreCase = true)) {
            throw ApiException("PikPak 离线下载仅支持 magnet: 或 http(s):// 链接")
        }
        return try {
            if (isMagnet) {
                val info = auth.client().resolveMagnet(clean)
                if (info != null && info.files.isNotEmpty()) {
                    val totalSize = info.files.sumOf { it.size.coerceAtLeast(0L) }
                    return OfflineApi.Resolved(
                        resourceId = clean,
                        name = info.name.ifBlank { clean.take(48) },
                        size = totalSize,
                        fileIds = listOf("all"),
                    )
                }
            }
            OfflineApi.Resolved(
                resourceId = clean,
                name = clean.substringAfter("dn=").substringBefore('&')
                    .takeIf { it.isNotBlank() && isMagnet }
                    ?: clean.substringAfterLast('/').substringBefore('?').ifBlank { clean.take(48) },
                size = 0L,
                fileIds = listOf("all"),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun resolveTorrent(fileName: String, bytes: ByteArray): OfflineApi.Resolved =
        throw ApiException("PikPak 当前暂不支持直接上传 .torrent 种子文件，请改用磁力链接")

    override suspend fun submit(resourceId: String, fileIds: List<String>) =
        submitToFolder(resourceId, fileIds, "0")

    override suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) {
        val clean = resourceId.trim()
        require(clean.isNotEmpty()) { "离线链接不能为空" }
        try {
            when (val res = auth.client().createUrlFile(PikPakConfig.toApiParentId(targetParentId), clean)) {
                is CreateUrlResult.Queued -> Unit
                is CreateUrlResult.InstantComplete -> Unit
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun abort(ids: List<String>) =
        throw ApiException("PikPak 暂不支持暂停离线任务，可直接删除")

    override suspend fun retry(ids: List<String>) =
        throw ApiException("PikPak 暂不支持重试离线任务，请重新添加链接")

    override suspend fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        try {
            auth.client().deleteOfflineTasks(ids, deleteFiles = false)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun removeByStatus(statuses: List<Int>) {
        val phases = statuses.mapNotNull { st ->
            when (st) {
                0 -> TaskPhase.RUNNING
                1 -> TaskPhase.ERROR
                2 -> TaskPhase.COMPLETE
                3 -> TaskPhase.PENDING
                else -> null
            }
        }.distinct()
        if (phases.isEmpty()) return
        try {
            auth.client().clearOfflineTasks(phases, deleteFiles = false)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override fun clearPendingSubmit(resourceId: String): Boolean = false
}
