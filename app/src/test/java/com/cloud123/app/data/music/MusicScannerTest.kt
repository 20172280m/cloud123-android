package com.cloud123.app.data.music

import com.cloud123.app.model.FilePage
import com.cloud123.app.model.PanFile
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicScannerTest {
    private fun file(id: String, name: String, parent: String = "0", folder: Boolean = false) = PanFile(
        id, name, folder, 1, 1, 0, 0, false, parent, "", "", "", "", 0, 0, "",
    )

    private fun page(vararg files: PanFile, more: Boolean = false, next: Int = 1) =
        FilePage(files.toList(), more, next)

    @Test fun recursivelyScansAllPagesAndRecognizesAdditionalAudioFormats() = runBlocking {
        val pages = mapOf(
            "0/1" to page(file("1", "root.mp3"), file("10", "一级", folder = true), more = true, next = 2),
            "0/2" to page(file("2", "root.oga")),
            "10/1" to page(file("11", "二级", "10", true), file("3", "nested.wave", "10")),
            "11/1" to page(file("4", "deep.dff", "11"), file("5", "locked.ncm", "11")),
        )
        val result = MusicScanner(
            listPage = { id, pageNo -> pages[id + "/" + pageNo] ?: error("unexpected page") },
            limits = MusicScanner.Limits(parallelism = 1),
        ).scan("0", "根目录")
        assertEquals(setOf("1", "2", "3", "4"), result.tracks.map { it.id }.toSet())
        assertEquals(3, result.folders)
        assertEquals(5, result.files)
        assertEquals(1, result.encrypted)
        assertFalse(result.truncated)
        assertEquals("WAVE", result.tracks.single { it.id == "3" }.format)
        assertTrue(result.tracks.single { it.id == "4" }.lossless)
    }

    @Test fun keepsSongsFoundBeforeAChildPageFails() = runBlocking {
        val calls = mutableMapOf<String, Int>()
        val scanner = MusicScanner(
            listPage = { id, pageNo ->
                val key = id + "/" + pageNo
                calls[key] = (calls[key] ?: 0) + 1
                when (key) {
                    "0/1" -> page(file("10", "子目录", folder = true), file("1", "root.flac"))
                    "10/1" -> page(file("2", "child.flac", "10"), more = true, next = 2)
                    "10/2" -> throw IOException("temporary network failure")
                    else -> error("unexpected page")
                }
            },
            retryDelay = {},
            limits = MusicScanner.Limits(parallelism = 1),
        )
        val result = scanner.scan("0", "根目录")
        assertEquals(setOf("1", "2"), result.tracks.map { it.id }.toSet())
        assertEquals(1, result.failures)
        assertEquals(2, calls["10/2"])
        assertFalse(result.truncated)
    }

    @Test fun reportsAnEmptyContinuationAsAnIncompleteDirectory() = runBlocking {
        val result = MusicScanner(
            listPage = { _, _ -> FilePage(emptyList(), hasMore = true, nextPage = 2) },
            limits = MusicScanner.Limits(parallelism = 1),
        ).scan("0", "根目录")
        assertTrue(result.tracks.isEmpty())
        assertEquals(1, result.failures)
        assertFalse(result.truncated)
    }

    @Test fun scansPastTheFormerTwentyPageLimit() = runBlocking {
        val result = MusicScanner(
            listPage = { id, pageNo ->
                assertEquals("0", id)
                if (pageNo < 21) {
                    FilePage(listOf(file(pageNo.toString(), "document-" + pageNo + ".txt")), true, pageNo + 1)
                } else {
                    page(file("99", "last-page.mp3"))
                }
            },
            limits = MusicScanner.Limits(parallelism = 1),
        ).scan("0", "根目录")

        assertEquals(listOf("99"), result.tracks.map { it.id })
        assertEquals(21, result.files)
        assertFalse(result.truncated)
    }

    @Test fun scanErrorMessageDoesNotExposeRawServerDetails() {
        assertEquals("网络连接失败，请检查网络后重新扫描", musicScanErrorMessage(IOException("https://secret")))
    }
}
