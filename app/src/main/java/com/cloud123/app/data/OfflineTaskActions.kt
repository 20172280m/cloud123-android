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
    ): OfflineFileResolution = resolveFilesWithPage(
        tasks = tasks,
        listFolderPage = { parentId, keyword -> listFolder(parentId, keyword) to false },
        fileInfo = fileInfo,
    )

    private suspend fun resolveFilesWithPage(
        tasks: List<OfflineTask>,
        listFolderPage: suspend (parentId: String, keyword: String) -> Pair<List<PanFile>, Boolean>,
        fileInfo: (suspend (fileId: String) -> PanFile?)? = null,
    ): OfflineFileResolution {
        val resolved = linkedMapOf<String, String>()
        val unresolved = mutableListOf<OfflineTask>()
        val ambiguous = mutableListOf<OfflineTask>()
        val queryCache = mutableMapOf<Pair<String, String>, Pair<List<PanFile>, Boolean>>()

        for (task in tasks.distinctBy { it.id }) {
            val explicitId = task.fileId.trim().takeIf { it.isNotEmpty() && it != "0" }
            if (explicitId != null) {
                if (fileInfo != null) {
                    val existing = try {
                        fileInfo(explicitId)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        // Never fall back to name+size deletion when explicit fileInfo lookup fails.
                        unresolved += task
                        continue
                    }
                    if (existing != null && !existing.trashed && existing.trashedAt == 0L) {
                        resolved[task.id] = existing.id
                    } else {
                        // Missing or already trashed explicit fileId must not fall back to a different file.
                        unresolved += task
                    }
                } else {
                    resolved[task.id] = explicitId
                }
                continue
            }

            tryFallbackMatch(task, listFolderPage, queryCache, resolved, unresolved, ambiguous)
        }

        return OfflineFileResolution(resolved, unresolved, ambiguous)
    }

    private suspend fun tryFallbackMatch(
        task: OfflineTask,
        listFolderPage: suspend (parentId: String, keyword: String) -> Pair<List<PanFile>, Boolean>,
        queryCache: MutableMap<Pair<String, String>, Pair<List<PanFile>, Boolean>>,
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
        val (candidates, pageHasMore) = queryCache[key] ?: try {
            listFolderPage(searchParent, cleanName).also { queryCache[key] = it }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            unresolved += task
            return false
        }
        val exact = candidates.filter { file ->
            val sizeMatches = if (task.size <= 0L) {
                true
            } else if (file.isFolder) {
                file.folderSize != null && file.folderSize == task.size
            } else {
                file.size == task.size
            }
            !file.trashed &&
                file.trashedAt == 0L &&
                file.name == cleanName &&
                (task.parentFileId.isBlank() || file.parentId == task.parentFileId) &&
                sizeMatches
        }
        return when (exact.size) {
            1 -> {
                if (pageHasMore) {
                    ambiguous += task
                    false
                } else {
                    val single = exact.first()
                    if (task.parentFileId.isBlank() && single.parentId.isNotBlank() && single.parentId != "0") {
                        // Avoid cross-drive deletion when the task has no explicit save directory.
                        unresolved += task
                        false
                    } else {
                        resolved[task.id] = single.id
                        true
                    }
                }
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
            resolveFilesWithPage(
                tasks = distinct,
                listFolderPage = { parentId, keyword ->
                    val page = files.list(parentId = parentId, page = 1, keyword = keyword)
                    page.files to page.hasMore
                },
                fileInfo = files::info,
            )
        } else null

        val activeIds = distinct.filter { it.active }.map { it.id }
        // 115 implements abort by deleting the record. Only send task_del once.
        if (activeIds.isNotEmpty() && offline !is com.cloud123.app.data.pan115.Pan115OfflineBackend) {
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
        var failedCount = 0
        var lastError = ""
        if (deleteFiles && matchedFileIds.isNotEmpty()) {
            for (chunk in matchedFileIds.chunked(TRASH_BATCH_SIZE)) {
                try {
                    files.trash(chunk)
                    trashedCount += chunk.size
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    failedCount += chunk.size
                    lastError = error.message?.takeIf { it.isNotBlank() } ?: lastError
                }
            }
            if (failedCount > 0) {
                val reason = lastError.ifBlank { "请稍后手动清理" }
                val message = if (trashedCount > 0) {
                    "已删除 ${distinct.size} 条任务，已移入回收站 $trashedCount 个文件，另有 $failedCount 个失败：$reason"
                } else {
                    "已删除 ${distinct.size} 条任务，但将对应云盘文件移入回收站失败（$failedCount 个）：$reason"
                }
                throw ApiException(message)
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

    private const val TRASH_BATCH_SIZE = 50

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
        val resolution = resolveFilesWithPage(
            tasks = completed,
            listFolderPage = { parentId, keyword ->
                val page = files.list(parentId = parentId, page = 1, keyword = keyword)
                page.files to page.hasMore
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
