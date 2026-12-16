package com.cloud123.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderBrowserTest {
    private fun page(body: String) = FolderBrowser.parse("10", Json.parseToJsonElement(body).jsonObject)

    @Test fun showsDirectFoldersEvenWhenUnneededFileFieldsAreMissing() {
        val result = page(
            """{"Next":-1,"InfoList":[
              {"FileId":31,"Type":1,"ParentFileId":10,"FileName":"电影"},
              {"FileId":32,"Type":0},
              {"FileId":33,"Type":1,"ParentFileId":11,"FileName":"其他目录"},
              {"FileId":34,"Type":1,"ParentFileId":10,"FileName":"已删除","Trashed":true}
            ]}"""
        )
        assertEquals(listOf("31" to "电影"), result.folders.map { it.id to it.name })
        assertFalse(result.hasMore)
        assertEquals(1, result.skipped)
    }

    @Test fun handlesNumericStringFieldsAndUsesRawPageForPagination() {
        val result = page(
            """{"Next":"2","InfoList":[
              {"fileId":"42","type":"1","parentFileId":"10","fileName":"下一页目录"},
              {"fileId":"43","type":"0"}
            ]}"""
        )
        assertEquals("42", result.folders.single().id)
        assertTrue(result.hasMore)
    }

    @Test fun permitsSelectingExplicitEmptyRootButRejectsMissingResponse() {
        val empty = FolderBrowser.parse("10", Json.parseToJsonElement("""{"Total":0,"Next":-1}""").jsonObject)
        assertTrue(empty.folders.isEmpty())
        assertFalse(empty.hasMore)
        try {
            page("""{"InfoList":[],"Next":2}""")
            throw AssertionError("an empty page with a nonterminal cursor is invalid")
        } catch (_: IllegalArgumentException) {
        }
        try {
            page("{}")
            throw AssertionError("missing file list must not be reported as empty")
        } catch (_: IllegalStateException) {
        }
    }
}
