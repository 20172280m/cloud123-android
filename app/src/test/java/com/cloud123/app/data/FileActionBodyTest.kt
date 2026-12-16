package com.cloud123.app.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文件写操作的请求体固定口径：字段名 / 大小写 / 数字类型与鸿蒙端逐字对齐，
 * 避免「fileId 传字符串」「etag 缺失」这类服务端会直接拒绝的回归。
 */
class FileActionBodyTest {

    @Test
    fun `创建文件夹 body 带空 etag 与 NotReuse`() {
        val body = FileApi.mkdirBody("123456", "新建文件夹")
        assertEquals("新建文件夹", body["fileName"]!!.jsonPrimitive.content)
        assertEquals(123456L, body["parentFileId"]!!.jsonPrimitive.long)
        assertEquals("", body["etag"]!!.jsonPrimitive.content)
        assertEquals(1, body["type"]!!.jsonPrimitive.int)
        assertEquals(1, body["duplicate"]!!.jsonPrimitive.int)
        assertTrue(body["NotReuse"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test
    fun `重命名 body 的 fileId 是数字`() {
        val body = FileApi.renameBody("987654321", "新名字.pdf")
        assertEquals(987654321L, body["fileId"]!!.jsonPrimitive.long)
        assertEquals("新名字.pdf", body["fileName"]!!.jsonPrimitive.content)
    }

    @Test
    fun `入回收站 body 用 fileTrashInfoList 且 event 为 intoRecycle`() {
        val body = FileApi.trashBody(listOf("42"))
        assertEquals("intoRecycle", body["event"]!!.jsonPrimitive.content)
        assertTrue(body["operation"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(JsonNull, body["RequestSource"])
        val list = body["fileTrashInfoList"] as JsonArray
        assertEquals(1, list.size)
        assertEquals(42L, list[0].jsonObject["fileId"]!!.jsonPrimitive.long)
    }

    @Test
    fun `移动 body 的 FileId 大写 且 parentFileId 按鸿蒙口径传字符串`() {
        val body = FileApi.moveBody(listOf("7", "8"), "99")
        assertEquals("99", body["parentFileId"]!!.jsonPrimitive.content)
        assertEquals("fileMove", body["event"]!!.jsonPrimitive.content)
        val list = body["fileIdList"] as JsonArray
        assertEquals(2, list.size)
        assertEquals(7L, list[0].jsonObject["FileId"]!!.jsonPrimitive.long)
        assertEquals(8L, list[1].jsonObject["FileId"]!!.jsonPrimitive.long)
    }

    @Test
    fun `还原 body 事件为 recycleRestore 且 operation=false`() {
        val body = FileApi.restoreBody(listOf("11", "12"))
        assertEquals("recycleRestore", body["event"]!!.jsonPrimitive.content)
        assertEquals(false, body["operation"]!!.jsonPrimitive.content.toBoolean())
        val list = body["fileTrashInfoList"] as JsonArray
        assertEquals(2, list.size)
        assertEquals(12L, list[1].jsonObject["fileId"]!!.jsonPrimitive.long)
    }

    @Test
    fun `彻底删除 body 用小写 fileId 且事件为 recycleDelete`() {
        val body = FileApi.deleteForeverBody(listOf("31"))
        assertEquals("recycleDelete", body["event"]!!.jsonPrimitive.content)
        assertEquals(1, body["operatePlace"]!!.jsonPrimitive.int)
        val list = body["fileIdList"] as JsonArray
        assertEquals(31L, list[0].jsonObject["fileId"]!!.jsonPrimitive.long)
    }

    @Test
    fun `彻底删除带 vCode 时写入大写 vCode`() {
        val body = FileApi.deleteForeverBody(listOf("31"), "123456")
        assertEquals("123456", body["vCode"]!!.jsonPrimitive.content)
        val list = body["fileIdList"] as JsonArray
        assertEquals(31L, list[0].jsonObject["fileId"]!!.jsonPrimitive.long)
    }

    @Test
    fun `详情 body 用小写 fileId 并支持批量`() {
        val body = FileApi.infoBody(listOf("555", "556"))
        val list = body["fileIdList"] as JsonArray
        assertEquals(2, list.size)
        assertEquals(555L, list[0].jsonObject["fileId"]!!.jsonPrimitive.long)
        assertEquals(556L, list[1].jsonObject["fileId"]!!.jsonPrimitive.long)
    }
    @Test fun invalidIdsNeverSilentlyBecomeRootOrFileZero() {
        val actions: List<() -> Unit> = listOf(
            { FileApi.mkdirBody("bad", "folder") }, { FileApi.renameBody("0", "file") },
            { FileApi.moveBody(listOf("1"), "bad") }, { FileApi.trashBody(listOf("1", "1")) },
            { FileApi.restoreBody(listOf("bad")) }, { FileApi.deleteForeverBody(listOf("0")) },
            { FileApi.infoBody((1..34).map(Int::toString)) }, { FileApi.directLinkBody("-1") },
            { FileApi.mkdirBody("0", "../folder") }, { FileApi.renameBody("1", "") },
            { FileApi.renameBody("01", "file") }, { FileApi.moveBody(listOf("1", "+1"), "0") },
            { FileApi.infoBody(listOf("0")) })
        for (action in actions) {
            try { action(); org.junit.Assert.fail("must reject") } catch (_: IllegalArgumentException) { }
        }
        assertEquals(0L,FileApi.mkdirBody("0","valid")["parentFileId"]!!.jsonPrimitive.long)
    }

}
