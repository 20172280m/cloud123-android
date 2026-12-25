package com.cloud123.app.data.guangya

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuangyaUploadTokenBackendTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesTokenListWithNumericAndStringTimestamps() {
        val raw = json.parseToJsonElement(
            """
            {
              "code": 0,
              "data": {
                "list": [
                  {
                    "token_id": "TOKEN20260927kKu4yOj",
                    "upload_dir_name_path": "来自：TOKEN订阅/TOKEN20260927kKu4yOj",
                    "ctime": 1790469420
                  },
                  {
                    "token_id": "TOKEN20260928abc123",
                    "upload_dir_name_path": "来自：TOKEN订阅/TOKEN20260928abc123",
                    "ctime": "1790555820000"
                  },
                  {
                    "token_id": "",
                    "upload_dir_name_path": "ignored"
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val list = GuangyaUploadTokenBackend.parseTokenList(raw)
        assertEquals(2, list.size)
        assertEquals("TOKEN20260927kKu4yOj", list[0].tokenId)
        assertEquals("来自：TOKEN订阅/TOKEN20260927kKu4yOj", list[0].uploadDirNamePath)
        assertEquals(1790469420L, list[0].createdAtSec)
        assertEquals("2026-09-27 08:37", GuangyaUploadTokenBackend.formatCreatedAt(list[0].createdAtSec))

        // 毫秒时间戳自动折算为秒
        assertEquals(1790555820L, list[1].createdAtSec)
        assertEquals("—", GuangyaUploadTokenBackend.formatCreatedAt(0L))
    }

    @Test
    fun parsesEmptyListAndSingleCreatedToken() {
        val empty = json.parseToJsonElement("""{"code":0,"data":{"list":[]}}""") as JsonObject
        assertTrue(GuangyaUploadTokenBackend.parseTokenList(empty).isEmpty())

        val created = json.parseToJsonElement(
            """{"code":0,"data":{"token_id":"TOKEN20261225new01","upload_dir_name_path":"来自：TOKEN订阅/TOKEN20261225new01","ctime":1798180000}}""",
        ) as JsonObject
        val item = GuangyaUploadTokenBackend.parseSingleToken(created)
        assertNotNull(item)
        assertEquals("TOKEN20261225new01", item!!.tokenId)
        assertEquals(1798180000L, item.createdAtSec)
    }

    @Test
    fun parsesDeveloperCredsFromListAndCreateResponses() {
        val listResp = json.parseToJsonElement(
            """{"code":0,"data":{"list":[{"client_id":"cid_123","client_secret":"sec_456"}]}}""",
        ) as JsonObject
        val fromList = GuangyaUploadTokenBackend.parseDeveloperCreds(listResp)
        assertEquals(GuangyaDeveloperCreds("cid_123", "sec_456"), fromList)

        val createResp = json.parseToJsonElement(
            """{"code":0,"data":{"client_id":"cid_new","client_secret":"sec_new"}}""",
        ) as JsonObject
        val fromCreate = GuangyaUploadTokenBackend.parseDeveloperCreds(createResp)
        assertEquals(GuangyaDeveloperCreds("cid_new", "sec_new"), fromCreate)

        val emptyResp = json.parseToJsonElement("""{"code":0,"data":{"list":[]}}""") as JsonObject
        assertNull(GuangyaUploadTokenBackend.parseDeveloperCreds(emptyResp))
    }
}
