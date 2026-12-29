package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.MagnetTicket
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask
import io.github.nihildigit.pikpak.CreateUrlResult
import io.github.nihildigit.pikpak.TaskPhase
import io.github.nihildigit.pikpak.clearOfflineTasks
import io.github.nihildigit.pikpak.createUrlFile
import io.github.nihildigit.pikpak.deleteOfflineTasks
import io.github.nihildigit.pikpak.getTasks
import io.github.nihildigit.pikpak.listOfflineTasks
import io.github.nihildigit.pikpak.resolveMagnet
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

private val RETRY_URL_PARAM_KEYS = listOf("url", "source_url", "original_url", "link", "magnet")

private fun isSupportedOfflineUrl(raw: String): Boolean {
    val clean = raw.trim()
    return clean.startsWith("magnet:", ignoreCase = true) ||
        clean.startsWith("http://", ignoreCase = true) ||
        clean.startsWith("https://", ignoreCase = true)
}

/** 从 PikPak 离线任务的 params 中提取可用于重新提交的原始下载/磁力链接。 */
internal fun extractPikPakRetryUrl(params: Map<String, String>): String? {
    for (key in RETRY_URL_PARAM_KEYS) {
        val candidate = params[key]?.trim().orEmpty()
        if (isSupportedOfflineUrl(candidate)) return candidate
    }
    return params.values
        .map { it.trim() }
        .firstOrNull(::isSupportedOfflineUrl)
}

/**
 * PikPak 离线下载后端（复用 pikpak-kotlin 的 resolveMagnet / createUrlFile / listOfflineTasks）。
 * PikPak 离线任务下载整个磁力或直链，支持指定目标父目录；重试通过提取原链接重新提交并清理旧失败记录实现。
 */
class PikPakOfflineBackend(
    private val auth: PikPakAuthRepository,
) : CloudOfflineBackend {
    private val submittedTargets = ConcurrentHashMap<String, Pair<String, String>>()

    override suspend fun listAll(): List<OfflineTask> = listTasks(allPages = true)

    internal suspend fun listTasks(taskId: String = "", allPages: Boolean = false): List<OfflineTask> = try {
        val cli = auth.client()
        if (taskId.isNotBlank()) {
            cli.getTasks(listOf(taskId)).map(PikPakMappers::toOfflineTask)
        } else {
            val phases = "${TaskPhase.PENDING},${TaskPhase.RUNNING},${TaskPhase.COMPLETE},${TaskPhase.ERROR}"
            val collected = mutableListOf<OfflineTask>()
            var pageToken: String? = null
            val seen = HashSet<String>()
            do {
                val resp = cli.listOfflineTasks(phaseFilter = phases, limit = if (allPages) 500 else 50, pageToken = pageToken)
                resp.tasks.forEach { collected += PikPakMappers.toOfflineTask(it) }
                val next = resp.nextPageToken.orEmpty()
                pageToken = if (next.isNotEmpty() && seen.add(next)) next else null
            } while (allPages && pageToken != null)
            collected.sortedByDescending { it.createdAt }
        }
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
        submitTracked(resourceId, targetParentId)
    }

    internal suspend fun submitTracked(resourceId: String, targetParentId: String): MagnetTicket {
        val clean = resourceId.trim()
        require(clean.isNotEmpty()) { "离线链接不能为空" }
        try {
            val apiParent = PikPakConfig.toApiParentId(targetParentId)
            return when (val res = auth.client().createUrlFile(apiParent, clean)) {
                is CreateUrlResult.Queued -> {
                    if (res.task.id.isNotBlank()) {
                        submittedTargets[res.task.id] = clean to apiParent
                    }
                    MagnetTicket(res.task.id, task = PikPakMappers.toOfflineTask(res.task))
                }
                is CreateUrlResult.InstantComplete -> MagnetTicket(
                    fileId = res.file?.id ?: (res.raw["file_id"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty(),
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun abort(ids: List<String>) =
        throw ApiException("PikPak 暂不支持暂停离线任务，可直接删除")

    override suspend fun retry(ids: List<String>) {
        val targetIds = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (targetIds.isEmpty()) return
        val cli = auth.client()
        val tasksById = try {
            cli.getTasks(targetIds).associateBy { it.id }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
        val retriedOldIds = mutableListOf<String>()
        var missingUrlCount = 0
        var lastError: String? = null
        for (oldId in targetIds) {
            val task = tasksById[oldId]
            val local = submittedTargets[oldId]
            val url = task?.let { extractPikPakRetryUrl(it.params) } ?: local?.first
            if (url.isNullOrBlank()) {
                missingUrlCount++
                continue
            }
            val parentId = task?.params?.get("parent_id")?.takeIf { it.isNotBlank() } ?: local?.second.orEmpty()
            try {
                when (val res = cli.createUrlFile(PikPakConfig.toApiParentId(parentId), url)) {
                    is CreateUrlResult.Queued -> {
                        if (res.task.id.isNotBlank()) {
                            submittedTargets[res.task.id] = url to PikPakConfig.toApiParentId(parentId)
                        }
                    }
                    is CreateUrlResult.InstantComplete -> Unit
                }
                submittedTargets.remove(oldId)
                retriedOldIds += oldId
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                lastError = PikPakMappers.friendlyError(error)
            }
        }
        if (retriedOldIds.isNotEmpty()) {
            // 仅在新任务提交成功后再清理旧的失败记录，避免重试失败时丢失原任务。
            runCatching { cli.deleteOfflineTasks(retriedOldIds, deleteFiles = false) }
        }
        if (retriedOldIds.size < targetIds.size) {
            val reason = when {
                lastError != null -> lastError
                missingUrlCount > 0 -> "该离线任务未保留原始链接，请重新添加"
                else -> "离线任务重试失败"
            }
            throw ApiException(
                if (retriedOldIds.isNotEmpty()) {
                    "已重试 ${retriedOldIds.size} 条，另有 ${targetIds.size - retriedOldIds.size} 条失败：$reason"
                } else {
                    reason
                },
            )
        }
    }

    override suspend fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        try {
            auth.client().deleteOfflineTasks(ids, deleteFiles = false)
            ids.forEach { submittedTargets.remove(it) }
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
