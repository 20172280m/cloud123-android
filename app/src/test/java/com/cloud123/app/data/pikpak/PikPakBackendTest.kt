package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.parseTokenImportPayload
import com.cloud123.app.core.AccountStorageKeys
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.core.PlayerCacheLevel
import com.cloud123.app.core.Session
import com.cloud123.app.core.VerifiedAccountBinding
import com.cloud123.app.core.validCloudFileId
import com.cloud123.app.data.OnlineSubtitleSource
import com.cloud123.app.data.ShareExport
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.parseSharedLinkForProvider
import kotlinx.coroutines.runBlocking
import io.github.nihildigit.pikpak.ArchiveEntry
import io.github.nihildigit.pikpak.CloudSubtitle
import io.github.nihildigit.pikpak.CloudSubtitleSource
import io.github.nihildigit.pikpak.DownloadLink
import io.github.nihildigit.pikpak.DriveTask
import io.github.nihildigit.pikpak.FileDetail
import io.github.nihildigit.pikpak.FileKind
import io.github.nihildigit.pikpak.FileStat
import io.github.nihildigit.pikpak.MediaVariant
import io.github.nihildigit.pikpak.QuotaInfo
import io.github.nihildigit.pikpak.QuotaResponse
import io.github.nihildigit.pikpak.ShareStatus
import io.github.nihildigit.pikpak.ShareSummary
import io.github.nihildigit.pikpak.TaskPhase
import io.github.nihildigit.pikpak.UserProfile as SdkUserProfile
import io.github.nihildigit.pikpak.VideoInfo
import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PikPakBackendTest {

    @Test
    fun providerMetadataAndFileIdValidation() {
        assertEquals(CloudProvider.PIKPAK, CloudProvider.fromId("pikpak"))
        assertEquals(CloudProvider.PIKPAK, CloudProvider.fromId("PIKPAK"))
        assertEquals("pikpak_my_shares.csv", ShareExport.fileNameFor(CloudProvider.PIKPAK))

        assertTrue(validCloudFileId("0", CloudProvider.PIKPAK, rootAllowed = true))
        assertTrue(validCloudFileId("", CloudProvider.PIKPAK, rootAllowed = true))
        assertFalse(validCloudFileId("", CloudProvider.PIKPAK, rootAllowed = false))
        assertTrue(validCloudFileId("VN_abc123XYZ", CloudProvider.PIKPAK))
        assertFalse(validCloudFileId("a/b", CloudProvider.PIKPAK))
        assertFalse(validCloudFileId("*", CloudProvider.PIKPAK))
        assertFalse(validCloudFileId("..", CloudProvider.PIKPAK))
    }

    @Test
    fun storageNamespaceAndBindingAreIsolated() {
        val ppNs = AccountStorageKeys.namespace(CloudProvider.PIKPAK, "sub-123")
        val gyNs = AccountStorageKeys.namespace(CloudProvider.GUANGYA, "sub-123")
        assertNotEquals(ppNs, gyNs)
        assertTrue(ppNs.matches(Regex("[a-f0-9]{64}")))

        val session = Session(token = "rt_token_value", expiresAt = PikPakConfig.SENTINEL_EXPIRES_AT_MS, loginUuid = "u1")
        val binding = VerifiedAccountBinding.verified(CloudProvider.PIKPAK, session, "sub-123", now = 1000L)
        assertTrue(binding.matches(session, now = 2000L))
        assertFalse(binding.matches(session.copy(loginUuid = "u2"), now = 2000L))
    }

    @Test
    fun sharedLinkDetectionAndParsing() {
        val text = "资源在这里 https://mypikpak.com/s/VOM123_abc 提取码：a1b2"
        assertEquals(CloudProvider.PIKPAK, detectSharedLinkProvider(text))
        val parsed = parseSharedLinkForProvider(text, CloudProvider.PIKPAK)
        assertNotNull(parsed)
        assertEquals("VOM123_abc", parsed?.shareKey)
        assertEquals("a1b2", parsed?.sharePwd)

        val queryUrl = "https://mypikpak.net/s/XYZ999?pass_code=9876"
        assertEquals(CloudProvider.PIKPAK, detectSharedLinkProvider(queryUrl))
        val parsedQuery = parseSharedLinkForProvider(queryUrl, CloudProvider.PIKPAK)
        assertEquals("XYZ999", parsedQuery?.shareKey)
        assertEquals("9876", parsedQuery?.sharePwd)

        // 查询参数覆盖 password / code / &amp; 转义与中文句号尾边界
        assertEquals("abcd", PikPakConfig.parseShareLinkMatch("https://mypikpak.com/s/ABC1?password=abcd。")?.third)
        assertEquals("7788", PikPakConfig.parseShareLinkMatch("https://mypikpak.com/s/ABC2?foo=1&amp;code=7788")?.third)
        // shareId 本身含 pwd/code 或英文单词粘连不得误识别为提取码
        assertEquals("", PikPakConfig.parseShareLinkMatch("https://mypikpak.com/s/VO_pwd1234")?.third)
        assertEquals("", PikPakConfig.parseShareLinkMatch("https://mypikpak.com/s/VO_abc mycode1234")?.third)
        assertEquals("9k2m", PikPakConfig.parseShareLinkMatch("https://mypikpak.com/s/VO_abc pwd=9k2m")?.third)
    }

    @Test
    fun tokenImportRecognizesPikPakProvider() {
        val json = """{"provider":"pikpak","access_token":"at_12345678","refresh_token":"rt_87654321","user_id":"u42"}"""
        val parsed = parseTokenImportPayload(json)
        assertEquals(CloudProvider.PIKPAK, parsed.providerHint)
        assertEquals("at_12345678", parsed.accessToken)
        assertEquals("rt_87654321", parsed.refreshToken)
        assertEquals("u42", parsed.userId)
    }

    @Test
    fun mappersConvertSdkModelsCorrectly() {
        val fileStat = FileStat(
            kind = FileKind.FILE,
            id = "f1",
            parentId = "",
            name = "movie.mkv",
            size = "1024",
            mimeType = "video/x-matroska",
            createdTime = "2026-12-01T10:00:00Z",
            modifiedTime = "2026-12-02T10:00:00Z",
            hash = "ABCDEF",
        )
        val mapped = PikPakMappers.toPanFile(fileStat)
        assertEquals("0", mapped.parentId)
        assertEquals(1024L, mapped.size)
        assertEquals("ABCDEF", mapped.etag)
        assertFalse(mapped.isFolder)
        assertTrue(mapped.modifiedAt > mapped.createdAt)

        val profile = PikPakMappers.toUserProfile(
            profile = SdkUserProfile(sub = "u_pp", name = "测试账号", email = "a@b.com"),
            quota = QuotaResponse(
                quota = QuotaInfo(limit = "10000", usage = "2500"),
                userType = 1,
                expiresAt = "2027-01-01T00:00:00Z",
            ),
        )
        assertEquals(CloudProvider.PIKPAK, profile.provider)
        assertEquals("u_pp", profile.stableUid)
        assertTrue(profile.isVip)
        assertEquals(2500L, profile.spaceUsed)
        assertEquals(10000L, profile.spaceTotal)

        val share = PikPakMappers.toShareRecord(
            ShareSummary(
                shareId = "sh1",
                shareUrl = "https://mypikpak.com/s/sh1",
                shareStatus = ShareStatus.OK,
                title = "动画合集",
                fileNum = "3",
                fileKind = FileKind.FOLDER,
                expirationAt = "-1",
            ),
        )
        assertEquals(true, share.isFolder)
        assertFalse(share.expired)
        assertEquals("", share.expiration)

        val task = PikPakMappers.toOfflineTask(
            DriveTask(
                id = "t1",
                name = "sample.iso",
                phase = TaskPhase.RUNNING,
                progress = 50,
                fileSize = "2000",
                params = mapOf("parent_id" to "dirA"),
            ),
        )
        assertEquals(0, task.status)
        assertEquals(1000L, task.downloaded)
        assertEquals("dirA", task.parentFileId)

        val detail = FileDetail(
            id = "f1",
            name = "movie.mkv",
            links = mapOf(
                "application/octet-stream" to DownloadLink(url = "https://dl-z.mypikpak.com/raw"),
                "application/x-mpegURL" to DownloadLink(url = "https://dl-z.mypikpak.com/transcoded.m3u8"),
            ),
            medias = listOf(
                MediaVariant(mediaId = "m1", isOrigin = false, video = VideoInfo(height = 720), link = DownloadLink(url = "https://dl-z.mypikpak.com/720p")),
                MediaVariant(mediaId = "m2", isOrigin = false, video = VideoInfo(height = 1080), link = DownloadLink(url = "https://dl-z.mypikpak.com/1080p")),
            ),
        )
        val urls = PikPakMappers.extractDownloadUrls(detail)
        assertEquals("https://dl-z.mypikpak.com/raw", urls.first())
        assertTrue(urls.indexOf("https://dl-z.mypikpak.com/1080p") < urls.indexOf("https://dl-z.mypikpak.com/720p"))
        assertTrue("https://dl-z.mypikpak.com/transcoded.m3u8" in urls)

        val originalOnly = PikPakMappers.extractDownloadUrls(detail, includeTranscoded = false)
        assertEquals(listOf("https://dl-z.mypikpak.com/raw"), originalOnly)
    }

    @Test
    fun multiConnStreamUriAndRangeCalculations() {
        val uri = PikPakConfig.streamUri("VN_file 1", "动画 第01集.mkv")
        assertTrue(PikPakConfig.isStreamUri(uri))
        assertTrue(uri.endsWith(".mkv"))
        assertFalse(uri.contains(" "))
        assertFalse(PikPakConfig.isStreamUri("https://dl-z.mypikpak.com/video.mkv"))

        assertEquals(8L * 1024 * 1024, pikpakReadAheadBytes(PlayerCacheLevel.DISABLED))
        assertEquals(16L * 1024 * 1024, pikpakReadAheadBytes(PlayerCacheLevel.MB300))
        assertEquals(24L * 1024 * 1024, pikpakReadAheadBytes(PlayerCacheLevel.MB500))
        assertEquals(32L * 1024 * 1024, pikpakReadAheadBytes(PlayerCacheLevel.GB1))
        assertEquals(48L * 1024 * 1024, pikpakReadAheadBytes(PlayerCacheLevel.GB2))
        assertEquals(48L * 1024 * 1024, pikpakReadAheadBytes(PlayerCacheLevel.GB20))
        assertTrue(pikpakReadAheadBytes(PlayerCacheLevel.GB20) <= 64L * 1024 * 1024)

        assertEquals(1000L, resolvePikPakByteRange(0L, C.LENGTH_UNSET.toLong(), 1000L))
        assertEquals(600L, resolvePikPakByteRange(400L, C.LENGTH_UNSET.toLong(), 1000L))
        assertEquals(200L, resolvePikPakByteRange(400L, 200L, 1000L))
        assertEquals(300L, resolvePikPakByteRange(700L, 900L, 1000L))
        assertEquals(0L, resolvePikPakByteRange(1000L, C.LENGTH_UNSET.toLong(), 1000L))
        assertNull(resolvePikPakByteRange(1001L, C.LENGTH_UNSET.toLong(), 1000L))
        assertNull(resolvePikPakByteRange(-1L, 100L, 1000L))
    }

    @Test
    fun shareRecursiveSearchTraversesNestedFoldersAndHandlesErrors() = runBlocking {
        val tree = mapOf(
            "0" to listOf(
                SharedLinkFile(id = "d1", name = "Season 1", isFolder = true, size = 0L, etag = ""),
                SharedLinkFile(id = "d_bad", name = "Broken", isFolder = true, size = 0L, etag = ""),
                SharedLinkFile(id = "f_root", name = "OP.mp4", isFolder = false, size = 100L, etag = ""),
            ),
            "d1" to listOf(
                SharedLinkFile(id = "d2", name = "OVA", isFolder = true, size = 0L, etag = ""),
                SharedLinkFile(id = "f1", name = "EP01.mkv", isFolder = false, size = 200L, etag = ""),
                // 循环引用不应导致死循环
                SharedLinkFile(id = "0", name = "LoopRoot", isFolder = true, size = 0L, etag = ""),
            ),
            "d2" to listOf(
                SharedLinkFile(id = "f2", name = "OVA EP02.mkv", isFolder = false, size = 300L, etag = ""),
                SharedLinkFile(id = "d_match", name = "EP_Extras", isFolder = true, size = 0L, etag = ""),
            ),
            "d_match" to emptyList(),
        )
        val results = searchShareTreeBfs(rootParentId = "0", keyword = "ep") { dirId ->
            if (dirId == "d_bad") throw IllegalStateException("folder unavailable")
            tree[dirId].orEmpty()
        }
        assertEquals(listOf("d_match", "f1", "f2"), results.map { it.id })

        val limited = searchShareTreeBfs(rootParentId = "0", keyword = "ep", maxResults = 2) { dirId ->
            if (dirId == "d_bad") emptyList() else tree[dirId].orEmpty()
        }
        assertEquals(2, limited.size)
    }

    @Test
    fun offlineRetryUrlExtractionSupportsKnownKeysAndRejectsInvalid() {
        assertEquals(
            "magnet:?xt=urn:btih:0123456789abcdef",
            extractPikPakRetryUrl(mapOf("url" to "magnet:?xt=urn:btih:0123456789abcdef", "parent_id" to "d1")),
        )
        assertEquals(
            "https://example.com/a.iso",
            extractPikPakRetryUrl(mapOf("source_url" to "https://example.com/a.iso")),
        )
        assertEquals(
            "http://example.com/b.zip",
            extractPikPakRetryUrl(mapOf("custom" to "http://example.com/b.zip")),
        )
        assertNull(extractPikPakRetryUrl(mapOf("parent_id" to "d1", "other" to "ftp://example.com/x")))
        assertNull(extractPikPakRetryUrl(emptyMap()))
    }

    @Test
    fun instantTransferPathSplittingAndArchiveMapping() {
        assertEquals("specials" to "S00E01.mkv", splitPikPakRelativeDirAndName("specials/S00E01.mkv"))
        assertEquals("" to "movie.mp4", splitPikPakRelativeDirAndName("/movie.mp4"))
        assertEquals("a/b" to "sub.srt", splitPikPakRelativeDirAndName("a\\..\\b/./sub.srt"))
        assertEquals("" to "file", splitPikPakRelativeDirAndName("/.././"))

        val preview = PikPakInstantPreview(
            name = "pack",
            files = listOf(
                PikPakInstantItem("a.mkv", "a.mkv", 100L, "GCID123"),
                PikPakInstantItem("b.mkv", "b.mkv", 200L, null),
            ),
            truncated = false,
        )
        assertEquals(1, preview.instantCount)

        val folderNode = mapPikPakArchiveEntry(
            ArchiveEntry(name = "Extras", path = "Season1/Extras", kind = FileKind.FOLDER, gcid = ""),
            parentPath = "Season1",
        )
        assertTrue(folderNode.isFolder)
        assertEquals("Season1/Extras", folderNode.key)
        assertEquals(0L, folderNode.size)

        val fileNode = mapPikPakArchiveEntry(
            ArchiveEntry(name = "ep01.mkv", path = "Season1/ep01.mkv", size = "2048", kind = FileKind.FILE, gcid = "G1"),
            parentPath = "Season1",
        )
        assertFalse(fileNode.isFolder)
        assertEquals("Season1/ep01.mkv", fileNode.key)
        assertEquals(2048L, fileNode.size)
        assertEquals("Season1/ep01.mkv", fileNode.payload["path"].toString().trim('"'))
    }

    @Test
    fun cloudSubtitleMappingFiltersFormatsDedupesAndRanks() {
        val raw = listOf(
            CloudSubtitle(
                gcid = "G1",
                url = "https://cdn.example.com/en.srt",
                ext = ".srt",
                name = "English",
                languages = listOf("en-US"),
                source = CloudSubtitleSource.UPLOADED,
                score = 999L,
            ),
            CloudSubtitle(
                gcid = "G1",
                url = "https://cdn.example.com/en.srt",
                ext = "srt",
                name = "English Dup",
                languages = listOf("en"),
                source = CloudSubtitleSource.UPLOADED,
                score = 1000L,
            ),
            CloudSubtitle(
                gcid = "G1",
                url = "https://cdn.example.com/bitmap.sup",
                ext = "sup",
                name = "Bitmap",
                languages = listOf("zh-CN"),
                source = CloudSubtitleSource.EXTRACTED,
                score = 1000L,
            ),
            CloudSubtitle(
                gcid = "G1",
                url = "ftp://cdn.example.com/bad.srt",
                ext = "srt",
                name = "BadScheme",
                languages = listOf("zh-CN"),
                source = CloudSubtitleSource.UPLOADED,
                score = 1000L,
            ),
            CloudSubtitle(
                gcid = "G1",
                url = "https://cdn.example.com/chs_speech.vtt",
                ext = "vtt",
                name = "Speech CHS",
                languages = listOf("zh-CN"),
                source = CloudSubtitleSource.SPEECH,
                score = 100L,
            ),
            CloudSubtitle(
                gcid = "G1",
                url = "https://cdn.example.com/chs_upload.ass",
                ext = "ass",
                name = "",
                languages = listOf("zh-Hans"),
                source = CloudSubtitleSource.UPLOADED,
                score = 100L,
            ),
            CloudSubtitle(
                gcid = "G1",
                url = "https://cdn.example.com/cht.srt",
                ext = "srt",
                name = "CHT Sub",
                languages = listOf("zh-TW"),
                source = CloudSubtitleSource.EXTRACTED,
                score = 500L,
            ),
        )
        val mapped = PikPakMappers.toOnlineSubtitleCandidates(raw)
        assertEquals(4, mapped.size)
        // Simplified Chinese tie on score=100 prefers UPLOADED over SPEECH
        assertEquals(OnlineSubtitleSource.PIKPAK, mapped[0].source)
        assertEquals("ass", mapped[0].format)
        assertEquals("简体", mapped[0].language)
        assertEquals("用户上传", mapped[0].detailText)
        assertTrue(mapped[0].isHashMatch)
        assertTrue(mapped[0].title.startsWith("PikPak 云端字幕"))
        assertEquals("Speech CHS", mapped[1].title)
        assertEquals("语音识别", mapped[1].detailText)
        // Traditional Chinese ranks ahead of English
        assertEquals("CHT Sub", mapped[2].title)
        assertEquals("繁体", mapped[2].language)
        assertEquals("视频提取", mapped[2].detailText)
        assertEquals("English", mapped[3].title)
        assertEquals("英文", mapped[3].language)
    }

    @Test
    fun normalizeGcidAndCloudSubtitleEligibilityOnlyExtendToGuangya() {
        val validLower = "0123456789abcdef0123456789abcdef01234567"
        val validUpper = validLower.uppercase()
        val md5 = "d41d8cd98f00b204e9800998ecf8427e"
        val nonHex40 = "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"

        assertEquals(validUpper, PikPakFileBackend.normalizeGcid("  $validLower  "))
        assertEquals(null, PikPakFileBackend.normalizeGcid(""))
        assertEquals(null, PikPakFileBackend.normalizeGcid(md5))
        assertEquals(null, PikPakFileBackend.normalizeGcid(nonHex40))

        // PikPak always enabled
        assertTrue(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.PIKPAK, pikpakLoggedIn = false, etag = ""))
        assertTrue(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.PIKPAK, pikpakLoggedIn = true, etag = validLower))

        // Guangya enabled only when PikPak is logged in and GCID or detail fileId is available
        assertTrue(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.GUANGYA, pikpakLoggedIn = true, etag = validLower))
        assertTrue(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.GUANGYA, pikpakLoggedIn = true, etag = "", fileId = "gy-1"))
        assertFalse(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.GUANGYA, pikpakLoggedIn = true, etag = "", fileId = ""))
        assertFalse(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.GUANGYA, pikpakLoggedIn = true, etag = md5, fileId = "0"))
        assertFalse(PikPakFileBackend.canQueryCloudSubtitles(CloudProvider.GUANGYA, pikpakLoggedIn = false, etag = validLower, fileId = "gy-1"))

        // Other providers remain disabled even when PikPak is logged in and etag happens to be 40 hex chars
        for (other in listOf(CloudProvider.CLOUD123, CloudProvider.PAN115, CloudProvider.BAIDU)) {
            assertFalse(PikPakFileBackend.canQueryCloudSubtitles(other, pikpakLoggedIn = true, etag = validLower, fileId = "f1"))
        }
    }
}
