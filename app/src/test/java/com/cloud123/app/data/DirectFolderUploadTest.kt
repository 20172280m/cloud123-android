package com.cloud123.app.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectFolderUploadTest {
    @Test fun scansDirectoriesAndFilesUsingCanonicalFilePaths() = runBlocking {
        val root = createTempDir(prefix = "cloud123-folder-")
        try {
            val nested = File(root, "nested").apply { mkdir() }
            File(nested, "inside.txt").writeText("content")
            File(root, "root.txt").writeText("content")
            File(root, "empty").mkdir()

            val plan = DirectFolderUpload.scan(root)

            assertEquals(3, plan.folders.size)
            assertEquals(listOf("nested"), plan.files.first { it.second.endsWith("inside.txt") }.first.drop(1))
            assertEquals(File(nested, "inside.txt").canonicalPath, plan.files.first { it.second.endsWith("inside.txt") }.second)
            assertEquals(2, plan.files.size)
        } finally {
            root.deleteRecursively()
        }
    }
}