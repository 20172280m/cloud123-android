package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.formatSize
import com.cloud123.app.core.formatSpeed
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException

/**
 * Result of resolving cloud drive files that correspond to offline download tasks.
 * Only unambiguous exact matches (or explicit server-returned fileIds) are placed in [fileIdsByTaskId].
 */
data class OfflineFileResolution(
    val fileIdsByTaskId: Map<String, String>,
    val unresolvedTasks: List<OfflineTask>,
    val ambiguousTasks: List<OfflineTask>,
)

data class OfflineDeleteOutcome(
    val deletedTaskCount: Int,
    val trashedFileCount: Int,
    val skippedMissingCount: Int,
    val skippedAmbiguousCount: Int,
    val deleteFilesRequested: Boolean,
    val isRecordSection: Boolean,
) {
    fun summary(): String {
        val unit = if (isRecordSection) "条任务记录" else "条任务"
        if (!deleteFilesRequested) {
            return "已删除 $deletedTaskCount $unit"
        }
        return buildString {
            append("已删除 $deletedTaskCount $unit")
            if (trashedFileCount > 0) {
                append("，已将 $trashedFileCount 个云盘文件移入回收站")
            }
            if (skippedMissingCount > 0) {
                append("；$skippedMissingCount 条未返回文件 ID 或未找到对应文件，未删除云盘文件")
            }
            if (skippedAmbiguousCount > 0) {
                append("；$skippedAmbiguousCount 条存在同名候选项，为避免误删已跳过文件")
            }
        }
    }
}

data class OfflineMoveOutcome(
    val movedFileCount: Int,
    val skippedUnfinishedCount: Int,
    val skippedMissingCount: Int,
    val skippedAmbiguousCount: Int,
    val targetName: String,
) {
    fun summary(): String = buildString {
        if (movedFileCount > 0) {
            append("已搬运 $movedFileCount 个文件至「$targetName」")
        } else {
            append("未搬运任何文件")
        }
        if (skippedUnfinishedCount > 0) {
            append("；$skippedUnfinishedCount 条未完成任务已跳过")
        }
        if (skippedMissingCount > 0) {
            append("；$skippedMissingCount 条未返回文件 ID 或未找到对应文件")
        }
        if (skippedAmbiguousCount > 0) {
            append("；$skippedAmbiguousCount 条存在同名候选项，已跳过")
        }
    }
}

object OfflineTaskActions {
    private const val UNNAMED_PLACEHOLDER = "未命名任务"

    fun statusLabel(task: OfflineTask): String = when (task.status) {
        0 -> if (task.progress > 0) "下载中" else "寻找资源中"
        3 -> "重试中"
        else -> "等待中"
    }

    /** Single-line metadata string for active/completed/failed offline cards. */
    fun metaLine(task: OfflineTask): String = when {
        task.status == 1 -> task.failReason.ifBlank { "下载失败，请重试" }
        task.success -> formatSize(task.size.takeIf { it > 0 } ?: task.downloaded)
        else -> buildString {
            append(statusLabel(task))
            if (task.status == 0 && task.speed > 0) {
                append(" · ")
                append(formatSpeed(task.speed))
            }
            append(" · ")
            append(formatSize(task.downloaded))
            if (task.size > 0) {
                append(" / ")
                append(formatSize(task.size))
            }
        }
    }

    /** Whether a task belongs to the top section (active/failed) instead of completed records. */
    fun isTopSection(task: OfflineTask): Boolean = !task.success

    /**
     * Resolves cloud file IDs for offline tasks safely without guessing:
     * 1. Explicit [OfflineTask.fileId] returned by the server (validated via [fileInfo] if supplied).
     * 2. For completed tasks (or active tasks with an explicit parent directory), exact name + size
     *    unique match inside [listFolder]. Ambiguous (>1) or missing (0) matches are never guessed.
     */
    suspend fun resolveFiles(
        tasks: List<OfflineTask>,
        listFolder: suspend (parentId: String, keyword: String) -> List<PanFile>,
        fileInfo: (suspend (fileId: String) -> PanFile?)? = null,
    ): OfflineFileResolution {
        val resolved = linkedMapOf<String, String>()
        val unresolved = mutableListOf<OfflineTask>()
        val ambiguous = mutableListOf<OfflineTask>()
        val queryCache = mutableMapOf<Pair<String, String>, List<PanFile>>()

        for (task in tasks.distinctBy { it.id }) {
            val explicitId = task.fileId.trim().takeIf { it.isNotEmpty() && it != "0" }
            if (explicitId != null) {
                if (fileInfo != null) {
                    val existing = try {
                        fileInfo(explicitId)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        null
                    }
                    if (existing != null && existing.trashedAt == 0L) {
                        resolved[task.id] = existing.id
                    } else if (existing == null) {
                        // Fall through to folder search only if task looks complete with a real name.
                        if (!tryFallbackMatch(task, listFolder, queryCache, resolved, unresolved, ambiguous)) {
                            // already recorded
                        }
                    } else {
                        unresolved += task
                    }
                } else {
                    resolved[task.id] = explicitId
                }
                continue
            }

            tryFallbackMatch(task, listFolder, queryCache, resolved, unresolved, ambiguous)
        }

        return OfflineFileResolution(resolved, unresolved, ambiguous)
    }

    private suspend fun tryFallbackMatch(
        task: OfflineTask,
        listFolder: suspend (parentId: String, keyword: String) -> List<PanFile>,
        queryCache: MutableMap<Pair<String, String>, List<PanFile>>,
        resolved: MutableMap<String, String>,
        unresolved: MutableList<OfflineTask>,
        ambiguous: MutableList<OfflineTask>,
    ): Boolean {
        val cleanName = task.name.trim()
        if (cleanName.isEmpty() || cleanName == UNNAMED_PLACEHOLDER) {
            unresolved += task
            return false
        }
        // Only match active tasks if the server explicitly provided a save directory.
        if (!task.success && task.parentFileId.isBlank()) {
            unresolved += task
            return false
        }
        val searchParent = task.parentFileId.ifBlank { "0" }
        val key = searchParent to cleanName
        val candidates = queryCache[key] ?: try {
            listFolder(searchParent, cleanName).also { queryCache[key] = it }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            unresolved += task
            return false
        }
        val exact = candidates.filter { file ->
            file.trashedAt == 0L &&
                file.name == cleanName &&
                (task.parentFileId.isBlank() || file.parentId == task.parentFileId) &&
                (file.isFolder || task.size <= 0L || file.size == task.size)
        }
        return when (exact.size) {
            1 -> {
                resolved[task.id] = exact.first().id
                true
            }
            0 -> {
                unresolved += task
                false
            }
            else -> {
                ambiguous += task
                false
            }
        }
    }

    suspend fun deleteTasks(
        tasks: List<OfflineTask>,
        deleteFiles: Boolean,
        offline: CloudOfflineBackend,
        files: CloudFileBackend,
    ): OfflineDeleteOutcome {
        val distinct = tasks.distinctBy { it.id }
        if (distinct.isEmpty()) {
            return OfflineDeleteOutcome(0, 0, 0, 0, deleteFiles, isRecordSection = true)
        }
        val allRecords = distinct.all { it.success }
        val resolution = if (deleteFiles) {
            resolveFiles(
                tasks = distinct,
                listFolder = { parentId, keyword ->
                    files.list(parentId = parentId, page = 1, keyword = keyword).files
                },
                fileInfo = files::info,
            )
        } else null

        val activeIds = distinct.filter { it.active }.map { it.id }
        if (activeIds.isNotEmpty()) {
            // Stop active downloads before removing them; ignore non-cancellation failures if already stopped.
            try {
                offline.abort(activeIds)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Proceed to remove call; remove() will surface any hard backend failure.
            }
        }

        offline.remove(distinct.map { it.id })

        val matchedFileIds = resolution?.fileIdsByTaskId?.values?.distinct().orEmpty()
        var trashedCount = 0
        if (deleteFiles && matchedFileIds.isNotEmpty()) {
            try {
                files.trash(matchedFileIds)
                trashedCount = matchedFileIds.size
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                throw ApiException(
                    "已删除 ${distinct.size} 条任务，但将对应云盘文件移入回收站失败：${error.message ?: "请稍后手动清理"}",
                )
            }
        }

        return OfflineDeleteOutcome(
            deletedTaskCount = distinct.size,
            trashedFileCount = trashedCount,
            skippedMissingCount = resolution?.unresolvedTasks?.size ?: 0,
            skippedAmbiguousCount = resolution?.ambiguousTasks?.size ?: 0,
            deleteFilesRequested = deleteFiles,
            isRecordSection = allRecords,
        )
    }

    suspend fun moveTaskFiles(
        tasks: List<OfflineTask>,
        targetParentId: String,
        targetName: String,
        files: CloudFileBackend,
    ): OfflineMoveOutcome {
        val distinct = tasks.distinctBy { it.id }
        val (completed, unfinished) = distinct.partition { it.success }
        if (completed.isEmpty()) {
            return OfflineMoveOutcome(
                movedFileCount = 0,
                skippedUnfinishedCount = unfinished.size,
                skippedMissingCount = 0,
                skippedAmbiguousCount = 0,
                targetName = targetName,
            )
        }
        val resolution = resolveFiles(
            tasks = completed,
            listFolder = { parentId, keyword ->
                files.list(parentId = parentId, page = 1, keyword = keyword).files
            },
            fileInfo = files::info,
        )
        val matchedIds = resolution.fileIdsByTaskId.values.distinct()
        if (matchedIds.isNotEmpty()) {
            files.move(matchedIds, targetParentId)
        }
        return OfflineMoveOutcome(
            movedFileCount = matchedIds.size,
            skippedUnfinishedCount = unfinished.size,
            skippedMissingCount = resolution.unresolvedTasks.size,
            skippedAmbiguousCount = resolution.ambiguousTasks.size,
            targetName = targetName,
        )
    }
}
