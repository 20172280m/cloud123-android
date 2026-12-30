package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.FilePagination
import com.cloud123.app.model.FileTypeFilter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class Pan115CategoriesTest {
    private fun item(id: Int, type: String, starred: Boolean = false) = buildJsonObject {
        put("fid", id.toString()); put("cid", "4"); put("n", "file$id"); put("class", type)
        put("m", if (starred) "1" else "0")
    }
    private fun response(total: Int, vararg rows: JsonObject) = buildJsonObject {
        put("data", JsonArray(rows.toList())); put("count", total)
    }
    @Test fun flagsComeFromServerAndDoNotDependOnFavorites() {
        val folder = Pan115Mappers.toPanFile(buildJsonObject {
            put("cid", "71"); put("pid", "0"); put("n", "Folder"); put("m", "1"); put("is_top", 1)
        })!!
        assertTrue(folder.isFolder && folder.cloudStarred && folder.cloudPinned)
        val ordinary = Pan115Mappers.toPanFile(item(1, "DOC"))!!
        assertFalse(ordinary.cloudStarred || ordinary.cloudPinned)
        assertTrue(pan115Flag(buildJsonObject { put("is_mark", true) }, "m", "is_mark"))
        assertFalse(pan115Flag(buildJsonObject { put("is_mark", 0) }, "m", "is_mark"))
    }
    @Test fun explicitActionsCanBeReversed() {
        assertEquals("https://webapi.115.com/files/top", Pan115Mark.PIN.url)
        assertEquals("https://webapi.115.com/files/star", Pan115Mark.STAR.url)
        for ((action, param) in listOf(Pan115Mark.PIN to "top", Pan115Mark.STAR to "star")) {
            assertEquals(listOf("file_id" to "25", param to "1"), action.form(listOf("25"), true))
            assertEquals(listOf("file_id" to "25", param to "0"), action.form(listOf("25"), false))
            listOf("0", "", "5,6", "-1").forEach { id ->
                assertThrows(IllegalArgumentException::class.java) { action.form(listOf(id), true) }
            }
        }
    }
    @Test fun exactCategoriesForSearchAndList() {
        assertEquals(listOf("音频", "书籍", "文档", "图片", "视频", "软件", "压缩包", "其他"), Pan115Category.entries.map { it.title })
        for (search in listOf(false, true)) {
            val requests = Pan115Category.entries.map { pan115FilterQuery(it.filter, search) }
            assertEquals(listOf("3", "7", "1", "2", "4", "6", "5", "99"), requests.map { it["type"] })
            assertTrue(requests.all { it["show_dir"] == "0" && it["stdir"] == "0" })
            val stars = pan115FilterQuery(FileTypeFilter.STARRED, search)
            assertEquals("1", stars["star"])
            assertEquals("1", stars["show_dir"])
            assertNull(stars["type"])
        }
        assertTrue(pan115FilterQuery(null, false).isEmpty())
    }
    @Test fun starResultsContainFilesAndFolders() = runBlocking {
        val dir = buildJsonObject { put("cid", "42"); put("pid", "0"); put("n", "Folder"); put("m", 1) }
        val result = pan115ListPage(1, 100, FileTypeFilter.STARRED) {
            response(3, dir, item(2,"MUS",true), item(3,"MUS"))
        }
        assertEquals(listOf("42", "2"), result.files.map { it.id })
        assertTrue(result.files.first().isFolder)
    }
    @Test fun otherSkipsEmptyWindowsAndPreservesRemoteOffset() = runBlocking {
        val offsets = mutableListOf<Int>()
        val result = pan115ListPage(1,2,FileTypeFilter.OTHER) { offset ->
            offsets += offset
            if (offset == 0) response(8, item(1,"JG_DOC"), item(2,"RAR_EXTRACT"))
            else response(8, item(3,"BOOK"), item(4,""))
        }
        assertEquals(listOf(0,2), offsets)
        assertEquals("4", result.files.single().id)
        assertEquals(3,result.nextPage)
        assertTrue(result.hasMore)
    }
    @Test fun otherScanPausesWithAValidContinuation() = runBlocking {
        val result = pan115ListPage(1,1,FileTypeFilter.OTHER) { offset -> response(7,item(offset+1,"AVI")) }
        assertTrue(result.filteredWindowEmpty)
        assertEquals(4,result.nextPage)
        assertEquals(emptyList<Any>(),FilePagination.append(emptyList(),result,1))
        val last = pan115ListPage(result.nextPage,1,FileTypeFilter.OTHER) { offset ->
            assertEquals(3, offset)
            response(4,item(4,"OTHER"))
        }
        assertEquals("4",last.files.single().id)
        assertFalse(last.hasMore)
    }
    @Test fun repeatedOffsetIsRejected() {
        assertThrows(ApiException::class.java) {
            runBlocking { pan115ListPage(1,1,FileTypeFilter.OTHER) { response(7,item(1,"JG_AVI")) } }
        }
    }
    @Test fun providerSummaryUnderstandsLargeValuesAndMissingGroups() {
        val raw = Json.parseToJsonElement("""{"type_summury":{"AVI":{"size":"63000000000000","count":251},"MUS":{"size":0},"DOC":{"size":-1}},"rt_space_info":{"all_use":{"size":73000000000000},"all_total":{"size":"82000000000000"}}}""").jsonObject
        val summary = parsePan115Summary(raw)
        assertEquals(Pan115Usage(63000000000000L,251L),summary.byType[Pan115Category.VIDEO])
        assertNull(summary.byType[Pan115Category.DOCUMENT])
        assertEquals(Pan115Usage(0L,null),summary.byType[Pan115Category.AUDIO])
        assertEquals(73000000000000L,summary.used)
        assertEquals(82000000000000L,summary.total)
        assertThrows(ApiException::class.java) { parsePan115Summary(buildJsonObject {}) }
    }
}
