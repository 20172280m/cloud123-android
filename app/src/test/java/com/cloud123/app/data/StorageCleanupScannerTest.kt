package com.cloud123.app.data

import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.ui.files.normalizeTargetCrumbs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageCleanupScannerTest {

    private fun file(
        id: String,
        name: String,
        parentId: String,
        size: Long = 100L,
        etag: String = "",
        createdAt: Long = 1000L,
        modifiedAt: Long = 1000L,
        isFolder: Boolean = false,
        isSystem: Boolean = false,
    ) = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = if (isFolder) 0L else size,
        downloadSize = 0L,
        modifiedAt = modifiedAt,
        createdAt = createdAt,
        isSystem = isSystem,
        parentId = parentId,
        etag = etag,
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )

    @Test
    fun findsExactAndSuspectedDuplicatesAndIgnoresZeroByteFiles() {
        val f1 = file("f1", "movie.mkv", "d1", size = 5000L, etag = "AABBCC", createdAt = 100, modifiedAt = 200)
        val f2 = file("f2", "movie_copy.mkv", "d2", size = 5000L, etag = "aabbcc", createdAt = 300, modifiedAt = 400)
        val f3 = file("f3", "zero1.txt", "0", size = 0L, etag = "d41d8cd9")
        val f4 = file("f4", "zero2.txt", "0", size = 0L, etag = "d41d8cd9")
        val s1 = file("s1", "notes.pdf", "d1", size = 2000L, etag = "")
        val s2 = file("s2", "NOTES.pdf", "d2", size = 2000L, etag = "")
        val d1 = file("d1", "Movies", "0", isFolder = true)
        val d2 = file("d2", "Backup", "0", isFolder = true)

        val result = StorageCleanupScanner.analyzeTree(
            rootId = "0",
            rootName = "根目录",
            childrenByParent = mapOf(
                "0" to listOf(d1, d2, f3, f4),
                "d1" to listOf(f1, s1),
                "d2" to listOf(f2, s2),
            ),
            folderMeta = mapOf("d1" to d1, "d2" to d2),
            incompleteFolderIds = emptySet(),
            providerLabel = "123 云盘",
            fingerprintLabel = "MD5",
        )

        assertEquals(1, result.exactDuplicates.size)
        assertEquals(5000L, result.exactDuplicates[0].reclaimableBytes)
        assertEquals(1, result.suspectedDuplicates.size)
        assertFalse(result.suspectedDuplicates[0].exactHashMatch)
        assertTrue(result.emptyFolders.isEmpty())
    }

    @Test
    fun smartSelectAlwaysKeepsExactlyOneFilePerGroup() {
        val oldest = IndexedCloudFile(file("a", "long/path/movie.mkv", "0", size = 1000, etag = "h1", createdAt = 10, modifiedAt = 100), "long/path/movie.mkv")
        val newest = IndexedCloudFile(file("b", "x/m.mkv", "0", size = 1000, etag = "h1", createdAt = 50, modifiedAt = 900), "x/m.mkv")
        val middle = IndexedCloudFile(file("c", "mid/movie.mkv", "0", size = 1000, etag = "h1", createdAt = 30, modifiedAt = 300), "mid/movie.mkv")
        val group = DuplicateGroup("k1", exactHashMatch = true, sizeBytes = 1000L, items = listOf(oldest, newest, middle))

        assertEquals(setOf("b", "c"), StorageCleanupScanner.smartSelectDuplicates(listOf(group), KeepStrategy.OLDEST_CREATED))
        assertEquals(setOf("a", "c"), StorageCleanupScanner.smartSelectDuplicates(listOf(group), KeepStrategy.NEWEST_MODIFIED))
        assertEquals(setOf("a", "c"), StorageCleanupScanner.smartSelectDuplicates(listOf(group), KeepStrategy.SHORTEST_PATH))
    }

    @Test
    fun detectsNestedEmptyFoldersAndProtectsSystemAndIncompleteSubtrees() {
        val emptyParent = file("ep", "EmptyParent", "0", isFolder = true)
        val emptyLeaf = file("el", "EmptyLeaf", "ep", isFolder = true)
        val sysParent = file("sp", "SysParent", "0", isFolder = true)
        val sysChild = file("sc", "保险箱", "sp", isFolder = true, isSystem = true)
        val brokenParent = file("bp", "BrokenParent", "0", isFolder = true)
        val brokenChild = file("bc", "BrokenChild", "bp", isFolder = true)

        val result = StorageCleanupScanner.analyzeTree(
            rootId = "0",
            rootName = "根目录",
            childrenByParent = mapOf(
                "0" to listOf(emptyParent, sysParent, brokenParent),
                "ep" to listOf(emptyLeaf),
                "el" to emptyList(),
                "sp" to listOf(sysChild),
                "bp" to listOf(brokenChild),
            ),
            folderMeta = listOf(emptyParent, emptyLeaf, sysParent, sysChild, brokenParent, brokenChild).associateBy { it.id },
            incompleteFolderIds = setOf("bc"),
            incompleteDisplayPaths = listOf("BrokenParent/BrokenChild"),
            skippedSystemFolders = 1,
        )

        assertEquals(listOf("el", "ep"), result.emptyFolders.map { it.file.id })
        assertFalse(result.emptyFolders[0].hasEmptySubfolders)
        assertTrue(result.emptyFolders[1].hasEmptySubfolders)

        val merged = StorageCleanupScanner.effectiveFoldersToTrash(result.emptyFolders, setOf("el", "ep"))
        assertEquals(listOf("ep"), merged.map { it.file.id })

        val leafOnly = StorageCleanupScanner.effectiveFoldersToTrash(result.emptyFolders, setOf("el"))
        assertEquals(listOf("el"), leafOnly.map { it.file.id })
    }

    @Test
    fun scanHandlesBackendFailureAndBatchTrashChunks() = runBlocking {
        val emptyDir = file("empty", "OldEmpty", "0", isFolder = true)
        val failingDir = file("fail", "RateLimited", "0", isFolder = true)
        val sysDir = file("sys", "System", "0", isFolder = true, isSystem = true)
        val dup1 = file("d1", "a.zip", "0", size = 900L, etag = "GCID1")
        val dup2 = file("d2", "b.zip", "empty", size = 900L, etag = "gcid1")
        val empty2 = file("empty2", "RealEmpty", "0", isFolder = true)

        val trashedBatches = mutableListOf<List<String>>()
        val fakeBackend = object : CloudFileBackend {
            override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> = when (parentId) {
                "0" -> listOf(emptyDir, failingDir, sysDir, empty2, dup1)
                "empty" -> listOf(dup2)
                "empty2" -> emptyList()
                "fail" -> throw IllegalStateException("HTTP 429")
                else -> emptyList()
            }
            override suspend fun trash(fileIds: List<String>) {
                trashedBatches += fileIds
            }
            override suspend fun livePhotoLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String): FilePage = throw UnsupportedOperationException()
            override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page = throw UnsupportedOperationException()
            override suspend fun mkdir(parentId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun rename(fileId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun move(fileIds: List<String>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun trashList(page: Int): FilePage = throw UnsupportedOperationException()
            override suspend fun restore(fileIds: List<String>) = throw UnsupportedOperationException()
            override suspend fun deleteForever(fileIds: List<String>, vCode: String) = throw UnsupportedOperationException()
            override suspend fun clearTrash(vCode: String) = throw UnsupportedOperationException()
            override suspend fun info(fileId: String): PanFile? = null
            override suspend fun filesByIds(fileIds: List<String>): List<PanFile> = emptyList()
            override suspend fun enableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun disableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun shortDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun folderStats(fileId: String): FolderStats = throw UnsupportedOperationException()
            override suspend fun directDownloadUrls(file: PanFile): List<String> = emptyList()
        }

        val scanResult = StorageCleanupScanner.scan(
            backend = fakeBackend,
            rootId = "0",
            rootName = "根目录",
            providerLabel = "光鸭云盘",
            fingerprintLabel = "GCID",
        )
        assertEquals(1, scanResult.skippedSystemFolders)
        assertEquals(listOf("RateLimited"), scanResult.incompleteFolders)
        assertEquals(1, scanResult.exactDuplicates.size)
        assertEquals(listOf("empty2"), scanResult.emptyFolders.map { it.file.id })

        val trashOutcome = StorageCleanupScanner.trashInBatches(fakeBackend, listOf("1", "2", "3", "4", "5"), batchSize = 2)
        assertEquals(5, trashOutcome.trashedCount)
        assertEquals(0, trashOutcome.failedCount)
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4"), listOf("5")), trashedBatches)
    }

    @Test
    fun buildsDuplicateKeywordsAndMatchesSingleFileAcrossSiblingsAndSearch() = runBlocking {
        val keywords = StorageCleanupScanner.buildDuplicateSearchKeywords("Poirot.S09E03.2003.Repack.1080i.BluRay.mkv")
        assertTrue(keywords.isNotEmpty())
        assertTrue(keywords.any { it.contains("Poirot") })

        val target = file("t1", "Poirot.S09E03.2003.mkv", "dirA", size = 5000L, etag = "HASH_SAME")
        val exactSibling = file("c1", "renamed_copy.mkv", "dirA", size = 5000L, etag = "hash_same")
        val exactOther = file("c2", "Poirot.S09E03.backup.mkv", "dirB", size = 5000L, etag = "HASH_SAME")
        val diffHash = file("c3", "Poirot.S09E03.2003.mkv", "dirB", size = 5000L, etag = "HASH_DIFF")
        val suspectedMissingHash = file("c4", "Poirot.S09E03.2003.mkv", "dirC", size = 5000L, etag = "")
        val wrongSize = file("c5", "Poirot.S09E03.2003.mkv", "dirC", size = 9999L, etag = "HASH_SAME")
        val folderB = file("dirB", "Backup", "0", isFolder = true)
        val folderC = file("dirC", "Archive", "0", isFolder = true)

        val backend = object : CloudFileBackend {
            override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> =
                if (parentId == "dirA") listOf(target, exactSibling) else emptyList()

            override suspend fun list(
                parentId: String,
                page: Int,
                sortKey: SortKey,
                ascending: Boolean,
                filter: FileTypeFilter?,
                keyword: String,
            ): FilePage = FilePage(
                files = if (page == 1) listOf(target, exactOther, diffHash, suspectedMissingHash, wrongSize) else emptyList(),
                hasMore = false,
                nextPage = 2,
            )

            override suspend fun info(fileId: String): PanFile? = when (fileId) {
                "dirB" -> folderB
                "dirC" -> folderC
                else -> null
            }

            override suspend fun livePhotoLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page = throw UnsupportedOperationException()
            override suspend fun mkdir(parentId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun rename(fileId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun trash(fileIds: List<String>) = throw UnsupportedOperationException()
            override suspend fun move(fileIds: List<String>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun trashList(page: Int): FilePage = throw UnsupportedOperationException()
            override suspend fun restore(fileIds: List<String>) = throw UnsupportedOperationException()
            override suspend fun deleteForever(fileIds: List<String>, vCode: String) = throw UnsupportedOperationException()
            override suspend fun clearTrash(vCode: String) = throw UnsupportedOperationException()
            override suspend fun filesByIds(fileIds: List<String>): List<PanFile> = emptyList()
            override suspend fun enableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun disableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun shortDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun folderStats(fileId: String): FolderStats = throw UnsupportedOperationException()
            override suspend fun directDownloadUrls(file: PanFile): List<String> = emptyList()
        }

        val result = StorageCleanupScanner.findDuplicatesForFile(
            backend = backend,
            target = target,
            currentLocation = "Season 9",
            providerLabel = "123 云盘",
            fingerprintLabel = "MD5",
        )
        assertEquals(listOf("c2", "c1"), result.exactMatches.map { it.file.id })
        assertEquals("Backup/Poirot.S09E03.backup.mkv", result.exactMatches[0].path)
        assertEquals("Season 9/renamed_copy.mkv", result.exactMatches[1].path)
        assertEquals(listOf("c4"), result.suspectedMatches.map { it.file.id })
        assertEquals("Archive/Poirot.S09E03.2003.mkv", result.suspectedMatches[0].path)
    }

    @Test
    fun memoizesDagEmptyFoldersAndTracksPartialTrashedIds() = runBlocking {
        val sharedLeaf = file("leaf", "SharedLeaf", "p1", isFolder = true)
        val p1 = file("p1", "Parent1", "0", isFolder = true)
        val p2 = file("p2", "Parent2", "0", isFolder = true)

        val result = StorageCleanupScanner.analyzeTree(
            rootId = "0",
            rootName = "根目录",
            childrenByParent = mapOf(
                "0" to listOf(p1, p2),
                "p1" to listOf(sharedLeaf),
                "p2" to listOf(sharedLeaf),
                "leaf" to emptyList(),
            ),
            folderMeta = mapOf("p1" to p1, "p2" to p2, "leaf" to sharedLeaf),
            incompleteFolderIds = emptySet(),
        )
        assertEquals(1, result.emptyFolders.count { it.file.id == "leaf" })
        assertEquals(setOf("leaf", "p1", "p2"), result.emptyFolders.map { it.file.id }.toSet())

        val calls = mutableListOf<List<String>>()
        val backend = object : CloudFileBackend {
            override suspend fun trash(fileIds: List<String>) {
                calls += fileIds
                if (calls.size == 2) throw IllegalStateException("batch 2 failed")
            }
            override suspend fun livePhotoLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String): FilePage = throw UnsupportedOperationException()
            override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> = emptyList()
            override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page = throw UnsupportedOperationException()
            override suspend fun mkdir(parentId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun rename(fileId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun move(fileIds: List<String>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun trashList(page: Int): FilePage = throw UnsupportedOperationException()
            override suspend fun restore(fileIds: List<String>) = throw UnsupportedOperationException()
            override suspend fun deleteForever(fileIds: List<String>, vCode: String) = throw UnsupportedOperationException()
            override suspend fun clearTrash(vCode: String) = throw UnsupportedOperationException()
            override suspend fun info(fileId: String): PanFile? = null
            override suspend fun filesByIds(fileIds: List<String>): List<PanFile> = emptyList()
            override suspend fun enableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun disableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun shortDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun folderStats(fileId: String): FolderStats = throw UnsupportedOperationException()
            override suspend fun directDownloadUrls(file: PanFile): List<String> = emptyList()
        }
        val partial = StorageCleanupScanner.trashInBatches(backend, listOf("1", "2", "3", "4"), batchSize = 2)
        assertEquals(2, partial.trashedCount)
        assertEquals(2, partial.failedCount)
        assertEquals(setOf("1", "2"), partial.trashedIds)
    }

    @Test
    fun resolvesFullAncestorCrumbsWithCycleGuardAndFormatsDisplayAndDetailPaths() = runBlocking {
        val rootChild = file("d1", "新刮削整理", "0", isFolder = true)
        val midDir = file("d2", "港台电影", "d1", isFolder = true)
        val leafDir = file("d3", "灵气逼人-1984-[tmdb=64309]", "d2", isFolder = true)
        val loopA = file("loopA", "LoopA", "loopB", isFolder = true)
        val loopB = file("loopB", "LoopB", "loopA", isFolder = true)

        val backend = object : CloudFileBackend {
            override suspend fun info(fileId: String): PanFile? = when (fileId) {
                "d1" -> rootChild
                "d2" -> midDir
                "d3" -> leafDir
                "loopA" -> loopA
                "loopB" -> loopB
                else -> null
            }
            override suspend fun livePhotoLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String): FilePage = throw UnsupportedOperationException()
            override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> = emptyList()
            override suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page = throw UnsupportedOperationException()
            override suspend fun mkdir(parentId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun rename(fileId: String, name: String) = throw UnsupportedOperationException()
            override suspend fun trash(fileIds: List<String>) = throw UnsupportedOperationException()
            override suspend fun move(fileIds: List<String>, targetParentId: String) = throw UnsupportedOperationException()
            override suspend fun trashList(page: Int): FilePage = throw UnsupportedOperationException()
            override suspend fun restore(fileIds: List<String>) = throw UnsupportedOperationException()
            override suspend fun deleteForever(fileIds: List<String>, vCode: String) = throw UnsupportedOperationException()
            override suspend fun clearTrash(vCode: String) = throw UnsupportedOperationException()
            override suspend fun filesByIds(fileIds: List<String>): List<PanFile> = emptyList()
            override suspend fun enableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun disableDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun shortDirectLink(fileId: String) = throw UnsupportedOperationException()
            override suspend fun folderStats(fileId: String): FolderStats = throw UnsupportedOperationException()
            override suspend fun directDownloadUrls(file: PanFile): List<String> = emptyList()
        }

        val crumbs = StorageCleanupScanner.resolveFolderCrumbs(backend, "d3")
        assertEquals(listOf("0", "d1", "d2", "d3"), crumbs.map { it.id })
        assertEquals(listOf("根目录", "新刮削整理", "港台电影", "灵气逼人-1984-[tmdb=64309]"), crumbs.map { it.name })

        val entry = IndexedCloudFile(
            file = file("v1", "The.Occupant.1984.mkv", "d3", size = 1000L, etag = "h1"),
            path = "新刮削整理/港台电影/灵气逼人-1984-[tmdb=64309]/The.Occupant.1984.mkv",
            parentLocation = crumbs.joinToString(" > ") { it.name },
            parentCrumbs = crumbs,
        )
        assertEquals("/新刮削整理/港台电影/灵气逼人-1984-[tmdb=64309]", entry.displayFolderPath())
        assertEquals("根目录 > 新刮削整理 > 港台电影 > 灵气逼人-1984-[tmdb=64309]", entry.detailLocation())
        assertEquals("d3", entry.toFolderTarget().folderId)
        assertEquals(crumbs, entry.toFolderTarget().crumbs)

        // 环形父引用不会死循环
        val cyclic = StorageCleanupScanner.resolveFolderCrumbs(backend, "loopA")
        assertEquals(listOf("0", "loopB", "loopA"), cyclic.map { it.id })

        // 缺失 info 时优雅回落到 fallbackName
        val missing = StorageCleanupScanner.resolveFolderCrumbs(backend, "unknown99", fallbackName = "老目录")
        assertEquals(listOf("0", "unknown99"), missing.map { it.id })
        assertEquals(listOf("根目录", "老目录"), missing.map { it.name })

        // 面包屑规范化：始终以根目录开头并去重
        val normalized = normalizeTargetCrumbs(
            listOf(Crumb("d1", "电影"), Crumb("0", "根目录"), Crumb("d1", "重复"), Crumb("d2", "港台")),
        )
        assertEquals(listOf("0", "d1", "d2"), normalized.map { it.id })
        assertEquals(listOf("根目录", "电影", "港台"), normalized.map { it.name })
    }
}
