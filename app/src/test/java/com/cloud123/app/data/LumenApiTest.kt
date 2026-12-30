package com.cloud123.app.data

import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.core.LumenTransferMode
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LumenApiTest {
    @Test
    fun resolvesPosterBackdropAndFallbackUrls() {
        assertEquals(
            "https://img.wg4k.com/img/w342/abc123.webp",
            LumenUrls.cardPoster("p:abc123.jpg"),
        )
        assertEquals(
            "https://img.wg4k.com/img/w500/abc123.jpg",
            LumenUrls.detailPoster("p:abc123.jpg"),
        )
        assertEquals(
            "https://img.wg4k.com/img/w1280/bg999.jpg",
            LumenUrls.backdrop("b:bg999.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc123.jpg",
            LumenUrls.fallback("p:abc123.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/bg999.jpg",
            LumenUrls.fallback("b:bg999.jpg"),
        )
        assertEquals(
            "https://lumen.wg4k.com",
            LumenCredentialStore.normalizeBaseUrl("lumen.wg4k.com/"),
        )
    }

    @Test
    fun parsesCookiesVersionCatalogDetailAndTransfer() {
        val cookie = LumenApi.parseSetCookies(
            listOf("__Host-pw_auth=token_xyz; Path=/; HttpOnly; Secure; SameSite=Lax"),
        )
        assertEquals("__Host-pw_auth=token_xyz", cookie)
        assertEquals("abc123", LumenApi.parseVersion("""{"v":"abc123"}"""))

        val catalogRaw = """
            [
              {
                "id":"tmdb-movie-1",
                "tmdbId":"1",
                "imdbId":"tt0077405",
                "titleZh":"天堂之日",
                "titleEn":"Days of Heaven",
                "py":"ttzr",
                "year":1978,
                "mediaType":"movie",
                "cat":"movie",
                "genres":["剧情","爱情"],
                "addedAt":"2026-12-18",
                "addedAtTs":1700000200,
                "posterUrl":"p:a.jpg",
                "backdropUrl":"b:b.jpg",
                "ratings":{"douban":{"score":7.8},"imdb":{"score":7.7}},
                "share":{"fileCount":1,"totalBytes":59643596493,"totalSize":"55.55 GiB","quality":"2160p BluRay Remux"}
              },
              {
                "id":"tmdb-tv-2",
                "titleZh":"测试番剧",
                "py":"csfj",
                "year":2025,
                "mediaType":"tv",
                "cat":"anime",
                "episodes":12,
                "addedAt":"2026-12-19",
                "addedAtTs":1700000500,
                "ratings":{"douban":{"score":8.5}},
                "share":{"fileCount":12,"totalSize":"20 GiB","quality":"1080p"}
              }
            ]
        """.trimIndent()
        val items = LumenApi.parseCatalogJson(catalogRaw)
        assertEquals(2, items.size)
        assertEquals("天堂之日", items[0].displayTitle)
        assertEquals("1", items[0].tmdbId)
        assertEquals("tt0077405", items[0].imdbId)
        assertEquals("2", items[1].tmdbId)
        assertEquals("豆瓣 7.8", items[0].ratings.primaryLabel)
        assertEquals("2160p BluRay Remux", items[0].share.quality)

        // 拼音搜索与分类过滤
        val byPinyin = LumenApi.filterAndSort(items, LumenCategory.ALL, "ttzr", LumenSort.NEWEST)
        assertEquals(1, byPinyin.size)
        assertEquals("tmdb-movie-1", byPinyin.first().id)

        val animeOnly = LumenApi.filterAndSort(items, LumenCategory.ANIME, "", LumenSort.RATING)
        assertEquals(1, animeOnly.size)
        assertEquals("tmdb-tv-2", animeOnly.first().id)

        val byRating = LumenApi.filterAndSort(items, LumenCategory.ALL, "", LumenSort.RATING)
        assertEquals("tmdb-tv-2", byRating.first().id)

        val detail = LumenApi.parseDetailJson(
            """{"overview":"简介","originCountryLabel":"美国","mediaInfo":{"fileName":"a.mkv","note":"代表文件实测","rows":[["容器","MKV"],["总码率","84.58 Mbps"]]}}""",
        )
        assertEquals("简介", detail.overview)
        assertEquals(2, detail.mediaInfo?.rows?.size)
        assertEquals("容器" to "MKV", detail.mediaInfo?.rows?.first())

        val transfer = LumenApi.parseTransferJson("""{"url":"https://www.123865.com/s/demo?pwd=ABCD","reused":false}""")
        assertEquals("https://www.123865.com/s/demo?pwd=ABCD", transfer.url)
        assertFalse(transfer.reused)

        val reused = LumenApi.parseTransferJson("""{"url":"https://www.123865.com/s/demo?pwd=ABCD","reused":true}""")
        assertTrue(reused.reused)
    }

    @Test(expected = IllegalStateException::class)
    fun parseTransferThrowsOnErrorPayload() {
        LumenApi.parseTransferJson("""{"error":"分享已失效"}""")
    }

    @Test
    fun resolvesDefaultTargetFolderLabel() {
        assertEquals("全部文件", resolveLumenTargetLabel("0", ""))
        assertEquals("全部文件", resolveLumenTargetLabel("0", "  "))
        assertEquals("光影阁", resolveLumenTargetLabel("12345", " 光影阁 "))
        assertEquals("目录 999", resolveLumenTargetLabel("999", ""))
    }

    @Test
    fun extractsReleaseGroupFromFileNamesAndFiltersNonGroups() {
        assertEquals(
            "CHD",
            LumenApi.extractReleaseGroup("The Big Heat.1988.2160p.BluRay.Remux DoVi HDR10.DTS-HD MA 2.0-CHD.mkv"),
        )
        assertEquals(
            "7³ACG@OurBits",
            LumenApi.extractReleaseGroup("Heroines Run the Show.2022.S01E01.1080p.BluRay.Remux.AVC.FLAC.2.0-7³ACG@OurBits.mkv"),
        )
        assertEquals(
            "UBWEB",
            LumenApi.extractReleaseGroup("Rising Turbulence.2026.S01E01.2160p.WEB-DL.MAXPLUS.60fps.10bit.H265.AAC-UBWEB.mkv"),
        )
        assertEquals(
            "WF",
            LumenApi.extractReleaseGroup("FEAR and DREAMS： NOW is the only reality.2025.2160p.Ultra HD BluRay.Remux.DV.HDR.H.265.DTS-HD MA 5.1-WF.mkv"),
        )
        assertEquals(
            "CHD",
            LumenApi.extractReleaseGroup("300. Rise of an Empire.2014.1080p.BluRay.REMUX.AVC.DTS-HD-CHD.ts"),
        )
        assertEquals(
            "CHDWEB",
            LumenApi.extractReleaseGroup("China Before China.2023.S01E01.2160p.WEB-DL.10-bit.H.265.Dolby Digital.2.0-CHDWEB.mkv"),
        )
        assertEquals(
            "M-Team",
            LumenApi.extractReleaseGroup("Movie.2024.2160p.BluRay.REMUX.TrueHD.7.1-M-Team.mkv"),
        )
        assertEquals(
            "D-Z0N3",
            LumenApi.extractReleaseGroup("Movie.2024.1080p.BluRay.x264-D-Z0N3.mkv"),
        )
        assertEquals(
            "CHD",
            LumenApi.extractReleaseGroup("Movie.2024.2160p.BluRay.Remux-CHD[国粤双语].mkv"),
        )

        // 过滤技术参数与剧名/集数，避免误识别
        assertEquals("", LumenApi.extractReleaseGroup("Movie.2024.2160p.WEB-DL.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Movie.2024.1080p.Blu-Ray.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Movie.2024.1080p.DTS-HD.MA.5.1.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Movie.2024.1080p.10-bit.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Movie.2024.S01E01-E02.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Nagi-Asu： A Lull in the Sea.2013.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Matrix - Reloaded.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("阿凡达 (2009) 2160p.DTSHD-MA.加长版.{tmdbid-19995}.mkv"))
        assertEquals("", LumenApi.extractReleaseGroup("Movie.2024.2160p.WEB-DL.{imdb-tt1234567}.strm"))

        // 当 fileName 为空时从 MediaInfo fullText 的 Complete name 回退提取
        val mi = LumenMediaInfo(
            fileName = "",
            fullText = "General\nComplete name : /movies/The.Big.Heat.2160p.Remux-WiKi.mkv\nFormat : Matroska",
        )
        assertEquals("WiKi", mi.releaseGroup)
    }

    @Test
    fun matchesNewlySavedItemsAndIgnoresPreExistingFiles() {
        assertTrue(namesMatchWithDedup("The Big Heat.mkv", "The Big Heat.mkv", isFolder = false))
        assertTrue(namesMatchWithDedup("The Big Heat.mkv", "The Big Heat(1).mkv", isFolder = false))
        assertTrue(namesMatchWithDedup("The Big Heat.mkv", "The Big Heat (2).mkv", isFolder = false))
        assertTrue(namesMatchWithDedup("夜鹿 2024", "夜鹿 2024(1)", isFolder = true))
        assertFalse(namesMatchWithDedup("The Big Heat.mkv", "Other Movie.mkv", isFolder = false))

        fun fakeFile(id: String, name: String, isFolder: Boolean, size: Long, etag: String, createdAt: Long) =
            PanFile(
                id = id, name = name, isFolder = isFolder, size = size, downloadSize = size,
                modifiedAt = createdAt, createdAt = createdAt, isSystem = false, parentId = "0",
                etag = etag, s3KeyFlag = "", downloadUrl = "", thumbnail = "",
                directLink = 0, liveSize = 0, liveLink = "",
            )

        val expected = listOf(SharedLinkFile("1", "The Big Heat.mkv", false, 60_000L, "md5_abc"))
        val oldCopy = fakeFile("100", "The Big Heat.mkv", false, 60_000L, "md5_abc", 1000L)
        // 旧同名文件已在转存前快照中，不得误判为转存完成
        assertNull(matchSavedItemsInFolder(expected, listOf(oldCopy), setOf("100"), 50_000L))

        val newDedupCopy = fakeFile("101", "The Big Heat(1).mkv", false, 60_000L, "md5_abc", 50_100L)
        val matched = matchSavedItemsInFolder(expected, listOf(newDedupCopy, oldCopy), setOf("100"), 50_000L)
        assertNotNull(matched)
        assertEquals(listOf("101"), matched?.map { it.id })
    }

    @Test
    fun awaitLumenSaveCompletionDetectsLandingRecoveringFromPollDelayAndPending() = runBlocking {
        // 1) 状态接口延迟返回 InProgress，但文件已在目标目录落地 -> 快速阶段直接确认完成
        var enteredPending = false
        var pollCount = 0
        val fastRes = awaitLumenSaveCompletion(
            taskId = "task-1",
            pollOnce = {
                pollCount += 1
                SharedLinkApi.SavePollResult.InProgress
            },
            verifyInTargetFolder = { true },
            onEnterPending = { enteredPending = true },
            pause = {},
            fastDelaysMs = listOf(10L, 10L, 10L),
            backgroundDelaysMs = listOf(10L),
        )
        assertEquals(LumenSaveResolution.COMPLETED, fastRes)
        assertFalse(enteredPending)
        assertEquals(2, pollCount)

        // 2) taskId 缺失（"未知"）时直接走目录核验，不再永久卡死在转存中
        val unknownRes = awaitLumenSaveCompletion(
            taskId = "未知",
            pollOnce = { error("should not poll unknown taskId") },
            verifyInTargetFolder = { true },
            onEnterPending = { enteredPending = true },
            pause = {},
            fastDelaysMs = listOf(10L),
            backgroundDelaysMs = listOf(10L),
        )
        assertEquals(LumenSaveResolution.COMPLETED, unknownRes)

        // 3) 瞬时网络抖动 + 超出快速阶段转入 Pending 后，后台自动跟进并在完成时翻转
        var bgEntered = false
        var calls = 0
        val bgRes = awaitLumenSaveCompletion(
            taskId = "task-2",
            pollOnce = {
                calls += 1
                when {
                    calls == 1 -> SharedLinkApi.SavePollResult.TransientError(RuntimeException("429"))
                    calls < 4 -> SharedLinkApi.SavePollResult.InProgress
                    else -> SharedLinkApi.SavePollResult.Completed
                }
            },
            verifyInTargetFolder = { false },
            onEnterPending = { bgEntered = true },
            pause = {},
            fastDelaysMs = listOf(10L, 10L),
            backgroundDelaysMs = listOf(10L, 10L, 10L),
        )
        assertTrue(bgEntered)
        assertEquals(LumenSaveResolution.COMPLETED, bgRes)
        assertEquals(4, calls)
    }

    @Test
    fun parsesSubtitleAndAudioTracksCleanlyForReadableLayout() {
        val clayfaceSubs =
            "Chinese (Simplified) 「SDR简体特效」（默认） PGS / " +
                "Chinese (Simplified) 「SDR简英特效」（默认强制） PGS / " +
                "Chinese (Traditional) 「HDR繁英特效」（默认） PGS"
        val parsed = LumenApi.parseSubtitleTracks(clayfaceSubs)
        assertEquals(3, parsed.size)
        assertEquals(LumenSubtitleTrack("SDR简体特效", "默认", "PGS"), parsed[0])
        assertEquals(LumenSubtitleTrack("SDR简英特效", "默认强制", "PGS"), parsed[1])
        assertEquals(LumenSubtitleTrack("HDR繁英特效", "默认", "PGS"), parsed[2])

        // 保留 `ASS / SRT` 组合格式不被拆成孤立行
        val dualFmt = LumenApi.parseSubtitleTracks("Chinese (Simplified) ASS / SRT / Chinese (Traditional) ASS / SRT")
        assertEquals(
            listOf(
                LumenSubtitleTrack("简中", "", "ASS/SRT"),
                LumenSubtitleTrack("繁中", "", "ASS/SRT"),
            ),
            dualFmt,
        )

        // 地区变体与冗余语言名去重
        val regional = LumenApi.parseSubtitleTracks(
            "Chinese (Simplified)「Simplified Chinese(Singapore)」（默认） SRT / " +
                "Chinese (Traditional)「Traditional Chinese(Hong Kong)」 SRT / " +
                "Chinese (Simplified)「Chinese Simplified」（默认） SRT",
        )
        assertEquals(
            listOf(
                LumenSubtitleTrack("简中 · 新加坡", "默认", "SRT"),
                LumenSubtitleTrack("繁中 · 香港", "", "SRT"),
                LumenSubtitleTrack("简中", "默认", "SRT"),
            ),
            regional,
        )

        // 简短代号保留语言前缀
        val shortCode = LumenApi.parseSubtitleTracks("zh 「CHS」 PGS / zh 「CHT」 PGS")
        assertEquals(
            listOf(
                LumenSubtitleTrack("中文 · CHS", "", "PGS"),
                LumenSubtitleTrack("中文 · CHT", "", "PGS"),
            ),
            shortCode,
        )

        // 多轨音频按中英文分号拆分
        val audio = LumenApi.parseAudioTracks(
            "English EAC3 5.1ch「English」 @ 0.26 Mb/s · 48 kHz；Chinese EAC3 2.0ch「Cantonese」 @ 0.13 Mb/s · 48 kHz",
        )
        assertEquals(2, audio.size)
        assertTrue(audio[0].startsWith("English"))
        assertTrue(audio[1].startsWith("Chinese"))
    }

    @Test
    fun extractsDurationBitrateAndHighlightTagsForHeroHeader() {
        val mi = LumenMediaInfo(
            fileName = "Clayface.2026.2160p.WEB-DL.DV.HDR.H265.DDP.5.1.Atmos-KKYY@CHDBits.mkv",
            rows = listOf(
                "代表文件大小" to "19.14 GiB · 时长 1 h 48 min",
                "总码率" to "25.26 Mbps",
                "视频" to "HEVC · Main 10 · 3840×2160 (16:9) · 23.976 FPS · 10 bits · Dolby Vision",
                "音频" to "English EAC3 Atmos 5.1ch @ 0.77 Mb/s · 48 kHz",
            ),
        )
        assertEquals("1h 48m", mi.durationLabel)
        assertEquals("25.26 Mbps", mi.bitrateLabel)
        assertEquals(listOf("杜比视界", "HDR", "全景声"), mi.highlightTags("2160p WEB-DL"))

        val hybridRemux = LumenMediaInfo(
            fileName = "The Big Heat.1988.2160p.BluRay.Remux DoVi HDR10.DTS-HD MA 2.0-CHD.mkv",
            rows = listOf(
                "代表文件大小" to "60.90 GiB · 时长 1 h 37 min",
                "视频" to "HEVC · Main 10@L5.1@High · 3840×2160 · Dolby Vision",
                "音频" to "zh DTS-HD MA 2.0ch · 48 kHz",
            ),
        )
        assertEquals(listOf("杜比视界", "HDR10", "DTS-HD MA"), hybridRemux.highlightTags("2160p BluRay Remux"))

        val remux = LumenMediaInfo(
            fileName = "Movie.2024.1080p.BluRay.Remux.AVC.DTS-HD.MA.5.1-ADE.mkv",
            rows = listOf(
                "代表文件大小" to "32.10 GiB · 时长 52 min",
                "视频" to "AVC · 1920×1080 · 23.976 FPS",
                "音频" to "English DTS-HD MA 5.1ch · 48 kHz · 24-bit",
            ),
        )
        assertEquals("52m", remux.durationLabel)
        assertEquals(listOf("DTS-HD MA"), remux.highlightTags("1080p BluRay Remux"))
    }

    @Test
    fun resolvesSingleAndDualTransferTargetsWithValidation() {
        val single = resolveLumenTransferTargets(
            mode = LumenTransferMode.SINGLE,
            primary = "100" to "电影库",
            secondary = null,
        )
        assertEquals(listOf(LumenTransferTarget(100L, "电影库")), single)

        val dual = resolveLumenTransferTargets(
            mode = LumenTransferMode.DUAL,
            primary = "100" to "电影库",
            secondary = "200" to "备用归档",
        )
        assertEquals(
            listOf(LumenTransferTarget(100L, "电影库"), LumenTransferTarget(200L, "备用归档")),
            dual,
        )

        // 双目录未选目录 2 必须报错
        val missingErr = runCatching {
            resolveLumenTransferTargets(LumenTransferMode.DUAL, "100" to "电影库", null)
        }.exceptionOrNull()
        assertNotNull(missingErr)
        assertTrue(missingErr!!.message!!.contains("第二个保存目录"))

        // 双目录选择同一目录必须报错
        val sameErr = runCatching {
            resolveLumenTransferTargets(LumenTransferMode.DUAL, "100" to "电影库", "100" to "电影库")
        }.exceptionOrNull()
        assertNotNull(sameErr)
        assertTrue(sameErr!!.message!!.contains("不能与目录"))

        // 3 个以上多目录槽位解析与跨槽位查重
        val triple = resolveLumenTransferTargets(
            listOf("100" to "电影库", "200" to "备用归档", "300" to "家人共享"),
        )
        assertEquals(
            listOf(
                LumenTransferTarget(100L, "电影库"),
                LumenTransferTarget(200L, "备用归档"),
                LumenTransferTarget(300L, "家人共享"),
            ),
            triple,
        )
        val tripleMissing = runCatching {
            resolveLumenTransferTargets(listOf("100" to "电影库", "200" to "备用归档", null))
        }.exceptionOrNull()
        assertNotNull(tripleMissing)
        assertTrue(tripleMissing!!.message!!.contains("保存目录 3"))

        val tripleDup = runCatching {
            resolveLumenTransferTargets(listOf("100" to "电影库", "200" to "备用归档", "200" to "备用归档"))
        }.exceptionOrNull()
        assertNotNull(tripleDup)
        assertTrue(tripleDup!!.message!!.contains("目录 3 不能与目录 2 相同"))
    }

    @Test
    fun executesDualTargetSaveSequentiallyClearsLockAndTracksPartialFailure() = runBlocking {
        val targets = listOf(
            LumenTransferTarget(100L, "电影库"),
            LumenTransferTarget(200L, "备用归档"),
        )

        // 1. 两个目录顺序执行，每次完成立即释放 pending 锁并各自拍快照
        val trace = mutableListOf<String>()
        val okRes = executeLumenMultiTargetSave(
            targets = targets,
            snapshotFolder = { fid -> trace += "snap:$fid"; setOf("old_$fid") },
            saveToFolder = { target -> trace += "save:${target.folderId}"; "task_${target.folderId}" },
            awaitCompletion = { target, taskId, beforeIds, _, _ ->
                trace += "await:$taskId:${beforeIds?.firstOrNull()}"
                LumenSaveResolution.COMPLETED
            },
            clearPendingLock = { trace += "clear_lock" },
        )
        assertTrue(okRes is LumenMultiTargetResult.AllCompleted)
        assertEquals(listOf("电影库", "备用归档"), (okRes as LumenMultiTargetResult.AllCompleted).completedFolderNames)
        assertEquals(
            listOf(
                "snap:100", "save:100", "await:task_100:old_100", "clear_lock",
                "snap:200", "save:200", "await:task_200:old_200", "clear_lock",
            ),
            trace,
        )

        // 2. 目录 1 成功、目录 2 失败时保留已成功目录与待重试目标列表
        val partialRes = executeLumenMultiTargetSave(
            targets = targets,
            snapshotFolder = { emptySet() },
            saveToFolder = { target ->
                if (target.folderId == 200L) throw IllegalStateException("空间不足")
                ""
            },
            awaitCompletion = { _, _, _, _, _ -> LumenSaveResolution.COMPLETED },
            clearPendingLock = {},
        )
        assertTrue(partialRes is LumenMultiTargetResult.Failed)
        val failed = partialRes as LumenMultiTargetResult.Failed
        assertEquals(listOf("电影库"), failed.completedFolderNames)
        assertEquals(listOf(LumenTransferTarget(200L, "备用归档")), failed.remainingTargets)
        assertTrue(failed.message.contains("「电影库」已存"))
        assertTrue(failed.message.contains("「备用归档」失败：空间不足"))

        // 3. 目录 1 挂起 Pending 时附带剩余目录 2，后续完成后可自动续传目录 2
        val pendingRes = executeLumenMultiTargetSave(
            targets = targets,
            snapshotFolder = { setOf("s1") },
            saveToFolder = { "task_pending" },
            awaitCompletion = { _, _, _, _, onEnterPending ->
                onEnterPending()
                LumenSaveResolution.STILL_PENDING
            },
            clearPendingLock = {},
        )
        assertTrue(pendingRes is LumenMultiTargetResult.StillPending)
        val pending = pendingRes as LumenMultiTargetResult.StillPending
        assertEquals(100L, pending.pendingTarget.folderId)
        assertEquals(listOf(LumenTransferTarget(200L, "备用归档")), pending.remainingTargets)
    }

    @Test
    fun parsesGuestQuotaExpiryNestedDetailAndShareKeyFallback() {
        val quotaJson = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"ok":true,"guestToken":"g1.abc","expiresIn":7200,"quota":{"remaining":3,"poolRemaining":128,"day":"2026-12-30"}}""",
        ) as kotlinx.serialization.json.JsonObject
        val quota = LumenApi.parseGuestQuota(quotaJson)
        assertEquals(LumenGuestQuota(3, 128, "2026-12-30"), quota)
        assertEquals(1_007_200L, LumenApi.parseExpirySeconds(quotaJson, nowSeconds = 1_000_000L))

        val transfer = LumenApi.parseTransferJson(
            """{"ok":true,"share":{"shareKey":"abcd-1234","pwd":"xy12"},"quota":{"remaining":2,"poolRemaining":127,"day":"2026-12-30"}}""",
        )
        assertEquals("https://www.123pan.com/s/abcd-1234?pwd=xy12", transfer.url)
        assertEquals(SharedLinkRef("abcd-1234", "xy12"), transfer.shareRef)

        val detail = LumenApi.parseDetailJson("""{"id":"tmdb-tv-1","detail":{"overview":"测试简介","cast":"演员甲"}}""")
        assertEquals("测试简介", detail.overview)
        assertEquals("演员甲", detail.cast)

        assertEquals(2 to 5, LumenDirectPlayback.episodeNumbers("Show.S02E05.2160p.mkv", emptyList()))
        assertEquals(3 to 12, LumenDirectPlayback.episodeNumbers("第12集.mp4", listOf("Season 3")))
    }
}
