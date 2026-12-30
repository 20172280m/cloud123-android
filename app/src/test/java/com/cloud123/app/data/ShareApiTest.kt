package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ShareApiTest {

    private fun record(
        name: String = "电影.mkv",
        shareId: String = "1",
        key: String = "abcd",
        pwd: String = "K9X2",
        expiration: String = "2099-12-12T08:00:00+08:00",
        expired: Boolean = false,
    ) = ShareRecord(
        shareId = shareId,
        shareName = name,
        shareKey = key,
        sharePwd = pwd,
        fileCount = 1,
        createdAt = 0,
        expiration = expiration,
        expired = expired,
        previewCount = 2,
        downloadCount = 3,
        saveCount = 4,
        fileIds = listOf("42"),
    )

    @Test
    fun paginationRejectsMissingRowsAndFullPageWithoutCursor() {
        try {
            sharePageRows(kotlinx.serialization.json.Json.parseToJsonElement("{} ").jsonObject, 1, "测试分享")
            fail("missing list must not be treated as empty")
        } catch (_: ApiException) { }
        try {
            sharePageHasMore("", 1, 1)
            fail("full page without cursor must not be considered complete")
        } catch (_: IllegalArgumentException) { }
        assertTrue(!sharePageHasMore("-1", 1, 1))
    }

    @Test
    fun listRejectsMissingOrRepeatedShareIds() {
        try {
            validateShareRecordIds(listOf(record(shareId = "")))
            fail("missing share id must be rejected")
        } catch (_: IllegalArgumentException) { }
        try {
            validateShareRecordIds(listOf(record(shareId = "1"), record(shareId = "1", key = "other")))
            fail("repeated share id must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun shareUrlUsesCanonicalOriginAndPassword() {
        assertEquals("https://www.123865.com/s/abcd", ShareApi.shareUrl("abcd", ""))
        assertEquals("https://www.123865.com/s/abcd?pwd=K9X2", ShareApi.shareUrl("abcd", "K9X2"))
        assertEquals("https://www.123865.com/s/abcd", ShareApi.shareUrl("https://www.123.com/s/abcd.html", ""))
    }

    @Test
    fun copyTextMatchesHarmonyFormat() {
        assertEquals("🎬：电影.mkv\n🔗：https://www.123865.com/s/abcd?pwd=K9X2",
            ShareApi.copyText("电影.mkv", "https://www.123865.com/s/abcd?pwd=K9X2"))
    }

    @Test
    fun typeLabelDistinguishesPermanentLimitedAndExpired() {
        assertEquals("永久有效", record().typeLabel)
        assertEquals("限时有效", record(expiration = "2026-12-31T23:59:59+08:00").typeLabel)
        assertEquals("已失效", record(expired = true).typeLabel)
    }

    @Test
    fun csvHasBomHeadersAndBothLinks() {
        val csv = ShareApi.buildCsv(listOf(record(name = "a,b.mkv")))
        assertTrue(csv.startsWith("\uFEFF名称,分享链接,提取码,带密码链接"))
        assertTrue(csv.contains("\"a,b.mkv\""))
        assertTrue(csv.contains("https://www.123865.com/s/abcd,K9X2"))
        assertTrue(csv.contains("https://www.123865.com/s/abcd?pwd=K9X2"))
        assertTrue(csv.contains(",2,3,4,"))
        assertEquals("https://www.123865.com/s/abcd?pwd=K9X2", record(name = "x").url)
    }

    @Test
    fun randomPasswordUsesFourAlphanumerics() {
        repeat(20) {
            val password = ShareApi.randomPassword(4)
            assertEquals(4, password.length)
            assertTrue(password.all { it.isUpperCase() || it.isDigit() })
        }
    }

    @Test
    fun shareFolderInferenceHandlesDottedSceneFoldersAndExplicitFlags() {
        // 含点号与压制标签的剧集文件夹（如 .2Audio / .H264 / .HDR）必须识别为文件夹
        assertTrue(isShareRecordFolder(record(name = "[名侦探柯南].Meitantei.Conan.1996.S01.1080p.WEB-DL.H264.2Audio")))
        assertTrue(isShareRecordFolder(record(name = "[名侦探柯南].Meitantei.Conan.1996.S01.1080p.WEB-DL.H264")))
        assertTrue(isShareRecordFolder(record(name = "沙丘2.2024.2160p.WEB-DL.HDR")))
        assertTrue(isShareRecordFolder(record(name = "特别行动：母狮 (2023) {tmdb-113962}")))

        // 真正带常见文件扩展名的单文件仍识别为文件
        assertTrue(!isShareRecordFolder(record(name = "电影.mkv")))
        assertTrue(!isShareRecordFolder(record(name = "沙丘2.2024.2160p.WEB-DL.H265.mkv")))
        assertTrue(!isShareRecordFolder(record(name = "说明书.pdf")))
        assertTrue(!isShareRecordFolder(record(name = "photo.hdr")))
        assertTrue(!isShareRecordFolder(record(name = "bgm.aac")))

        // 多文件分享一律按文件夹图标展示
        assertTrue(isShareRecordFolder(record(name = "电影.mkv").copy(fileCount = 3)))
        assertTrue(isShareRecordFolder(record(name = "电影.mkv").copy(fileIds = listOf("1", "2"))))

        // 后端或 /file/info 显式给出的 isFolder 具有最高优先级
        assertTrue(isShareRecordFolder(record(name = "folder.mkv").copy(isFolder = true)))
        assertTrue(!isShareRecordFolder(record(name = "README").copy(isFolder = false)))
    }
}
