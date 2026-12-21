package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTaskActionsTest {

    private fun task(
        id: String,
        name: String = "Show.S01E01.mkv",
        status: Int = 2,
        size: Long = 1000L,
        downloaded: Long = 1000L,
        progress: Int = 100,
        speed: Long = 0L,
        fileId: String = "",
        parentFileId: String = "",
        failReason: String = "",
    ) = OfflineTask(
        id = id,
        name = name,
        size = size,
        downloaded = downloaded,
        progress = progress,
        speed = speed,
        status = status,
        failReason = failReason,
        createdAt = 1000L,
        finishedAt = if (status == 2) 2000L else 0L,
        type = 0,
        fileId = fileId,
        parentFileId = parentFileId,
    )

    private fun panFile(
        id: String,
        name: String,
        size: Long = 1000L,
        parentId: String = "0",
        isFolder: Boolean = false,
        trashedAt: Long = 0L,
    ) = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = size,
        downloadSize = size,
        modifiedAt = 0L,
        createdAt = 0L,
        isSystem = false,
        parentId = parentId,
        etag = "",
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
        trashedAt = trashedAt,
    )

    private class FakeOfflineBackend(
        var failRemove: Boolean = false,
    ) : CloudOfflineBackend {
        val aborted = mutableListOf<List<String>>()
        val removed = mutableListOf<List<String>>()

        override suspend fun listAll(): List<OfflineTask> = emptyList()
        override suspend fun resolve(url: String) = throw UnsupportedOperationException()
        override suspend fun resolveTorrent(fileName: String, bytes: ByteArray) = throw UnsupportedOperationException()
        override suspend fun submit(resourceId: String, fileIds: List<String>) = Unit
        override suspend fun abort(ids: List<String>) { aborted += ids }
        override suspend fun retry(ids: List<String>) = Unit
        override suspend fun remove(ids: List<String>) {
            if (failRemove) throw ApiException("删除接口失败")
            removed += ids
        }
        override suspend fun removeByStatus(statuses: List<Int>) = Unit
        override fun clearPendingSubmit(resourceId: String): Boolean = false
    }

    private class FakeFileBackend(
        val allFiles: List<PanFile> = emptyList(),
        val byId: Map<String, PanFile> = allFiles.associateBy { it.id },
    ) : CloudFileBackend {
        val trashed = mutableListOf<List<String>>()
        val moved = mutableListOf<Pair<List<String>, String>>()

        override suspend fun livePhotoLink(fileId: String) = ""
        override suspend fun list(
            parentId: String,
            page: Int,
            sortKey: SortKey,
            ascending: Boolean,
            filter: FileTypeFilter?,
            keyword: String,
        ): FilePage {
            val matched = allFiles.filter {
                it.trashedAt == 0L && (keyword.isBlank() || it.name.contains(keyword))
            }
            return FilePage(files = matched, hasMore = false, nextPage = 1)
        }
        override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int) = allFiles
        override suspend fun browseFolders(parentId: String, page: Int) = throw UnsupportedOperationException()
        override suspend fun mkdir(parentId: String, name: String) = ""
        override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = Unit
        override suspend fun rename(fileId: String, name: String) = Unit
        override suspend fun trash(fileIds: List<String>) { trashed += fileIds }
        override suspend fun move(fileIds: List<String>, targetParentId: String) { moved += fileIds to targetParentId }
        override suspend fun trashList(page: Int) = FilePage(emptyList(), false, 1)
        override suspend fun restore(fileIds: List<String>) = Unit
        override suspend fun deleteForever(fileIds: List<String>, vCode: String) = Unit
        override suspend fun clearTrash(vCode: String) = Unit
        override suspend fun info(fileId: String): PanFile? = byId[fileId]
        override suspend fun filesByIds(fileIds: List<String>) = fileIds.mapNotNull { byId[it] }
        override suspend fun enableDirectLink(fileId: String) = Unit
        override suspend fun disableDirectLink(fileId: String) = Unit
        override suspend fun shortDirectLink(fileId: String) = ""
        override suspend fun folderStats(fileId: String) = FolderStats(0L, 0L, 0L)
        override suspend fun directDownloadUrls(file: PanFile) = emptyList<String>()
    }

    @Test
    fun resolveFilesPrefersExplicitIdAndRefusesAmbiguousFallback() = runBlocking {
        val explicit = task(id = "t1", name = "A.mkv", fileId = "f1")
        val uniqueFallback = task(id = "t2", name = "B.mkv", size = 2000L)
        val duplicateFallback = task(id = "t3", name = "Dup.mkv", size = 500L)
        val activeNoParent = task(id = "t4", name = "B.mkv", status = 0, size = 2000L, downloaded = 500L, progress = 25)
        val unnamed = task(id = "t5", name = "未命名任务", size = 100L)
        val trashedExplicit = task(id = "t6", name = "Gone.mkv", fileId = "f-trash")

        val files = listOf(
            panFile("f1", "A.mkv", size = 1000L),
            panFile("f2", "B.mkv", size = 2000L),
            panFile("f3a", "Dup.mkv", size = 500L, parentId = "1"),
            panFile("f3b", "Dup.mkv", size = 500L, parentId = "2"),
            panFile("f-trash", "Gone.mkv", size = 1000L, trashedAt = 999L),
        )
        val res = OfflineTaskActions.resolveFiles(
            tasks = listOf(explicit, uniqueFallback, duplicateFallback, activeNoParent, unnamed, trashedExplicit),
            listFolder = { _, kw -> files.filter { it.trashedAt == 0L && it.name.contains(kw) } },
            fileInfo = { id -> files.firstOrNull { it.id == id } },
        )

        assertEquals(mapOf("t1" to "f1", "t2" to "f2"), res.fileIdsByTaskId)
        assertEquals(listOf("t3"), res.ambiguousTasks.map { it.id })
        assertEquals(listOf("t4", "t5", "t6"), res.unresolvedTasks.map { it.id })
    }

    @Test
    fun deleteTasksAbortsActiveAndDoesNotTrashFilesWhenRemoveFails() = runBlocking {
        val active = task(id = "a1", name = "Run.mkv", status = 0, progress = 30, downloaded = 300L, fileId = "fa1")
        val done = task(id = "d1", name = "Done.mkv", status = 2, fileId = "fd1")
        val fakeFiles = FakeFileBackend(
            allFiles = listOf(panFile("fa1", "Run.mkv"), panFile("fd1", "Done.mkv")),
        )

        val failingOffline = FakeOfflineBackend(failRemove = true)
        var failed = false
        try {
            OfflineTaskActions.deleteTasks(listOf(active, done), deleteFiles = true, offline = failingOffline, files = fakeFiles)
        } catch (_: ApiException) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(fakeFiles.trashed.isEmpty())

        val okOffline = FakeOfflineBackend(failRemove = false)
        val outcome = OfflineTaskActions.deleteTasks(listOf(active, done), deleteFiles = true, offline = okOffline, files = fakeFiles)
        assertEquals(listOf(listOf("a1")), okOffline.aborted)
        assertEquals(listOf(listOf("a1", "d1")), okOffline.removed)
        assertEquals(listOf(listOf("fa1", "fd1")), fakeFiles.trashed)
        assertEquals(2, outcome.deletedTaskCount)
        assertEquals(2, outcome.trashedFileCount)
        assertTrue(outcome.summary().contains("回收站"))
    }

    @Test
    fun deleteTasksRecordOnlyNeverCallsFileTrash() = runBlocking {
        val done = task(id = "d1", name = "Done.mkv", status = 2, fileId = "fd1")
        val offline = FakeOfflineBackend()
        val files = FakeFileBackend(allFiles = listOf(panFile("fd1", "Done.mkv")))

        val outcome = OfflineTaskActions.deleteTasks(listOf(done), deleteFiles = false, offline = offline, files = files)
        assertEquals(listOf(listOf("d1")), offline.removed)
        assertTrue(files.trashed.isEmpty())
        assertEquals("已删除 1 条任务记录", outcome.summary())
    }

    @Test
    fun moveTaskFilesSkipsUnfinishedAndReportsMissingHonestly() = runBlocking {
        val active = task(id = "a1", name = "Downloading.mkv", status = 0, progress = 40, downloaded = 400L)
        val doneMatched = task(id = "d1", name = "Movie.mkv", status = 2, size = 3000L)
        val doneMissing = task(id = "d2", name = "Ghost.mkv", status = 2, size = 4000L)
        val files = FakeFileBackend(allFiles = listOf(panFile("fm1", "Movie.mkv", size = 3000L)))

        val outcome = OfflineTaskActions.moveTaskFiles(
            tasks = listOf(active, doneMatched, doneMissing),
            targetParentId = "777",
            targetName = "电影",
            files = files,
        )
        assertEquals(listOf(listOf("fm1") to "777"), files.moved)
        assertEquals(1, outcome.movedFileCount)
        assertEquals(1, outcome.skippedUnfinishedCount)
        assertEquals(1, outcome.skippedMissingCount)
        val summary = outcome.summary()
        assertTrue(summary.contains("电影"))
        assertTrue(summary.contains("1 条未完成"))
        assertTrue(summary.contains("1 条未返回文件 ID"))
    }

    @Test
    fun metaLineFormatsActiveDoneAndFailedCleanly() {
        val active = task(id = "a1", status = 0, progress = 38, downloaded = 3_951_369_912L, size = 10_426_033_766L, speed = 3_145_728L)
        val line = OfflineTaskActions.metaLine(active)
        assertTrue(line.startsWith("下载中 · "))
        assertTrue(line.contains("MB/s"))

        val failed = task(id = "f1", status = 1, failReason = "资源超时")
        assertEquals("资源超时", OfflineTaskActions.metaLine(failed))

        val done = task(id = "d1", status = 2, size = 2048L)
        assertTrue(OfflineTaskActions.metaLine(done).contains("KB"))
    }

    @Test
    fun explicitFileIdErrorsNullOrTrashedNeverFallBackToNameSizeMatch() = runBlocking {
        val errTask = task(id = "t-err", name = "Same.mkv", size = 1000L, fileId = "f-err")
        val nullTask = task(id = "t-null", name = "Same.mkv", size = 1000L, fileId = "f-null")
        val trashedFlagTask = task(id = "t-trashed", name = "Same.mkv", size = 1000L, fileId = "f-trashed")
        val decoy = panFile("f-decoy", "Same.mkv", size = 1000L, parentId = "0")
        val trashedFlag = panFile("f-trashed", "Same.mkv", size = 1000L, parentId = "0").copy(trashed = true)

        val res = OfflineTaskActions.resolveFiles(
            tasks = listOf(errTask, nullTask, trashedFlagTask),
            listFolder = { _, _ -> listOf(decoy) },
            fileInfo = { id ->
                when (id) {
                    "f-err" -> throw ApiException("网络错误", 500)
                    "f-null" -> null
                    "f-trashed" -> trashedFlag
                    else -> null
                }
            },
        )
        assertTrue(res.fileIdsByTaskId.isEmpty())
        assertEquals(listOf("t-err", "t-null", "t-trashed"), res.unresolvedTasks.map { it.id })
    }

    @Test
    fun fallbackRejectsTrashedFolderSizeBypassCrossSubfolderAndTruncatedPage() = runBlocking {
        val folderTask = task(id = "t-folder", name = "Pack", size = 5000L, parentFileId = "10")
        val trashedTask = task(id = "t-trash", name = "Gone.mkv", size = 1000L, parentFileId = "10")
        val crossSubTask = task(id = "t-cross", name = "Sub.mkv", size = 2000L, parentFileId = "")

        val files = listOf(
            panFile("dir1", "Pack", size = 0L, parentId = "10", isFolder = true),
            panFile("f-trash", "Gone.mkv", size = 1000L, parentId = "10").copy(trashed = true),
            panFile("f-sub", "Sub.mkv", size = 2000L, parentId = "99"),
        )
        val res = OfflineTaskActions.resolveFiles(
            tasks = listOf(folderTask, trashedTask, crossSubTask),
            listFolder = { _, kw -> files.filter { it.name.contains(kw) } },
            fileInfo = { null },
        )
        assertTrue(res.fileIdsByTaskId.isEmpty())
        assertEquals(listOf("t-folder", "t-trash", "t-cross"), res.unresolvedTasks.map { it.id })

        val truncatedTask = task(id = "t-trunc", name = "Page1.mkv", size = 3000L, parentFileId = "10")
        val offline = FakeOfflineBackend()
        val truncatedFiles = object : CloudFileBackend {
            val trashed = mutableListOf<List<String>>()
            override suspend fun livePhotoLink(fileId: String) = ""
            override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String) =
                FilePage(listOf(panFile("fp1", "Page1.mkv", size = 3000L, parentId = "10")), hasMore = true, nextPage = 2)
            override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int) = emptyList<PanFile>()
            override suspend fun browseFolders(parentId: String, page: Int) = throw UnsupportedOperationException()
            override suspend fun mkdir(parentId: String, name: String) = ""
            override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = Unit
            override suspend fun rename(fileId: String, name: String) = Unit
            override suspend fun trash(fileIds: List<String>) { trashed += fileIds }
            override suspend fun move(fileIds: List<String>, targetParentId: String) = Unit
            override suspend fun trashList(page: Int) = FilePage(emptyList(), false, 1)
            override suspend fun restore(fileIds: List<String>) = Unit
            override suspend fun deleteForever(fileIds: List<String>, vCode: String) = Unit
            override suspend fun clearTrash(vCode: String) = Unit
            override suspend fun info(fileId: String): PanFile? = null
            override suspend fun filesByIds(fileIds: List<String>) = emptyList<PanFile>()
            override suspend fun enableDirectLink(fileId: String) = Unit
            override suspend fun disableDirectLink(fileId: String) = Unit
            override suspend fun shortDirectLink(fileId: String) = ""
            override suspend fun folderStats(fileId: String) = FolderStats(0L, 0L, 0L)
            override suspend fun directDownloadUrls(file: PanFile) = emptyList<String>()
        }
        val outcome = OfflineTaskActions.deleteTasks(listOf(truncatedTask), deleteFiles = true, offline = offline, files = truncatedFiles)
        assertTrue(truncatedFiles.trashed.isEmpty())
        assertEquals(1, outcome.skippedAmbiguousCount)
    }

    @Test
    fun deleteTasksChunksTrashAndReportsPartialFailureCounts() = runBlocking {
        val tasks = (1..55).map { task(id = "t$it", name = "f$it.mkv", fileId = "f$it") }
        val fileMap = (1..55).associate { "f$it" to panFile("f$it", "f$it.mkv") }
        val offline = FakeOfflineBackend()
        val trashedBatches = mutableListOf<List<String>>()
        val files = object : CloudFileBackend {
            override suspend fun livePhotoLink(fileId: String) = ""
            override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String) =
                FilePage(emptyList(), false, 1)
            override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int) = emptyList<PanFile>()
            override suspend fun browseFolders(parentId: String, page: Int) = throw UnsupportedOperationException()
            override suspend fun mkdir(parentId: String, name: String) = ""
            override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = Unit
            override suspend fun rename(fileId: String, name: String) = Unit
            override suspend fun trash(fileIds: List<String>) {
                trashedBatches += fileIds
                if (trashedBatches.size == 2) throw ApiException("第二批失败")
            }
            override suspend fun move(fileIds: List<String>, targetParentId: String) = Unit
            override suspend fun trashList(page: Int) = FilePage(emptyList(), false, 1)
            override suspend fun restore(fileIds: List<String>) = Unit
            override suspend fun deleteForever(fileIds: List<String>, vCode: String) = Unit
            override suspend fun clearTrash(vCode: String) = Unit
            override suspend fun info(fileId: String): PanFile? = fileMap[fileId]
            override suspend fun filesByIds(fileIds: List<String>) = emptyList<PanFile>()
            override suspend fun enableDirectLink(fileId: String) = Unit
            override suspend fun disableDirectLink(fileId: String) = Unit
            override suspend fun shortDirectLink(fileId: String) = ""
            override suspend fun folderStats(fileId: String) = FolderStats(0L, 0L, 0L)
            override suspend fun directDownloadUrls(file: PanFile) = emptyList<String>()
        }

        var errorMsg = ""
        try {
            OfflineTaskActions.deleteTasks(tasks, deleteFiles = true, offline = offline, files = files)
        } catch (err: ApiException) {
            errorMsg = err.message.orEmpty()
        }
        assertEquals(listOf(50, 5), trashedBatches.map { it.size })
        assertTrue(errorMsg.contains("50 个文件"))
        assertTrue(errorMsg.contains("5 个失败"))
        assertTrue(errorMsg.contains("第二批失败"))
    }
}
