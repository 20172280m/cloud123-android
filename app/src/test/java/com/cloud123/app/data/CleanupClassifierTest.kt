package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import org.junit.Assert.assertEquals
import org.junit.Test

class CleanupClassifierTest {
    private fun file(name: String, folder: Boolean = false, size: Long = 10, etag: String = "") = PanFile(
        id = name.hashCode().toString(), name = name, isFolder = folder, size = size,
        downloadSize = size, modifiedAt = 0, createdAt = 0, isSystem = false,
        parentId = "0", etag = etag, s3KeyFlag = "", downloadUrl = "", thumbnail = "",
        directLink = 0, liveSize = 0, liveLink = "",
    )

    @Test
    fun classifiesEmptyDuplicateAndZero() {
        val report = CleanupClassifier.classify(
            listOf(
                file("空目录", folder = true) to "空目录",
                file("有文件", folder = true) to "有文件",
                file("a.mkv", size = 100, etag = "AA") to "有文件/a.mkv",
                file("a副本.mkv", size = 100, etag = "aa") to "深/更深/a副本.mkv",
                file("zero.txt", size = 0) to "zero.txt",
            ),
        )
        assertEquals(listOf("空目录"), report.emptyFolders.map { it.name })
        assertEquals(listOf("a副本.mkv"), report.duplicateExtras.map { it.name })
        assertEquals(listOf("zero.txt"), report.zeroByteFiles.map { it.name })
        assertEquals(200L, report.totalSize)
    }

    @Test
    fun emptyFoldersOnlyTopmostAndSuppressedWhenTruncated() {
        val entries = listOf(
            file("空", folder = true) to "空",
            file("子空", folder = true) to "空/子空",
            file("孙空", folder = true) to "空/子空/孙空",
            file("另一空", folder = true) to "另一空",
        )
        assertEquals(
            listOf("空", "另一空"),
            CleanupClassifier.classify(entries).emptyFolders.map { it.name },
        )
        assertEquals(
            emptyList<String>(),
            CleanupClassifier.classify(entries, truncated = true).emptyFolders.map { it.name },
        )
    }

    @Test
    fun excludesSystemFoldersAndTheirAncestorsFromEmptyFolders() {
        val sysDir = file("保险箱", folder = true).copy(isSystem = true)
        val sysParent = file("父目录", folder = true)
        val normalEmpty = file("普通空目录", folder = true)
        val report = CleanupClassifier.classify(
            listOf(
                sysParent to "父目录",
                sysDir to "父目录/保险箱",
                normalEmpty to "普通空目录",
            ),
        )
        assertEquals(listOf("普通空目录"), report.emptyFolders.map { it.name })
        assertEquals(2, report.scannedFolders)
    }
}
