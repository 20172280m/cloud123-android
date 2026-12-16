package com.cloud123.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class FileResponseTest {
    private fun json(text: String)=Json.parseToJsonElement(text).jsonObject
    private val file="""{"FileId":12,"Type":0,"ParentFileId":0}"""
    private fun reject(action: () -> Unit) { try { action(); fail("must reject") } catch (_: IllegalArgumentException) { } catch (_: IllegalStateException) { } }
    @Test fun explicitEmptyListAndTerminalCursorAreRequiredForEmptyDirectory() {
        val data=json("""{"InfoList":[],"Next":-1}""")
        assertTrue(FileResponse.rows(data).isEmpty())
        assertFalse(FileResponse.hasMore(data,0,100))
        reject { FileResponse.rows(json("{}")) }
        reject { FileResponse.rows(json("""{"InfoList":null}""")) }
        reject { FileResponse.hasMore(json("{}"),0,100) }
        reject { FileResponse.hasMore(json("""{"Next":0}"""),0,100) }
    }
    @Test fun rejectsDroppedMalformedEntriesInvalidIdsAndParents() {
        for (entry in listOf("false",file.replace("12","0"),file.replace("12","12.5"),file.replace("\"Type\":0","\"Type\":false"),file.replace(",\"ParentFileId\":0",""))) {
            reject { FileResponse.rows(json("{\"InfoList\":[$entry]}")) }
        }
        reject { FileResponse.rows(json("{\"InfoList\":[$file,$file]}")) }
    }
    @Test fun acceptsIntegerStringsAndValidNonTerminalCursor() {
        assertEquals(1,FileResponse.rows(json("{\"InfoList\":[$file]}")).size)
        assertEquals(1,FileResponse.rows(json("""{"fileList":[{"fileId":"12","type":"1","parentFileId":"0"}]}""")).size)
        assertTrue(FileResponse.hasMore(json("""{"Next":"100"}"""),1,100))
        // 游标缺失/不可解析但本页有内容：按页是否填满继续，不把已读到的目录判死。
        assertFalse(FileResponse.hasMore(json("{}"),1,100))
        assertTrue(FileResponse.hasMore(json("{}"),100,100))
        for (cursor in listOf("null","false","2.5","{}")) {
            assertTrue(FileResponse.hasMore(json("{\"Next\":$cursor}"),100,100))
            assertFalse(FileResponse.hasMore(json("{\"Next\":$cursor}"),1,100))
            reject { FileResponse.hasMore(json("{\"Next\":$cursor}"),0,100) }
        }
        reject { FileResponse.hasMore(json("""{"Next":-2}"""),1,100) }
    }

    @Test fun fileNameMustBeActualStringNotInventedFallback() {
        assertEquals("Show.mkv",FileResponse.name(json("""{"FileName":"Show.mkv"}""")))
        assertEquals("Show.mkv",FileResponse.name(json("""{"fileName":"Show.mkv"}""")))
        for (value in listOf("null","true","12","[]","{}","\"\"")) reject { FileResponse.name(json("{\"FileName\":$value}")) }
        reject { FileResponse.name(json("{}")) }
    }
}
