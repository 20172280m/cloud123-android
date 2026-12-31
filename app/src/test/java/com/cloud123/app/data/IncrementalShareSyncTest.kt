package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.baidu.BaiduSharedLinkBackend
import com.cloud123.app.data.guangya.GuangyaSharedLinkBackend
import com.cloud123.app.data.pikpak.PikPakSharedLinkBackend
import com.cloud123.app.data.quark.QuarkSharedLinkBackend
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.QuarkHttpClient
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class IncrementalShareSyncTest {

    private fun shareFile(
        id: String,
        name: String,
        isFolder: Boolean = false,
        size: Long = 1024L,
        etag: String = "",
    ) = SharedLinkFile(id = id, name = name, isFolder = isFolder, size = size, etag = etag)

    private fun panFile(
        id: String,
        name: String,
        isFolder: Boolean = false,
        size: Long = 1024L,
        etag: String = "",
    ) = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = size,
        downloadSize = size,
        modifiedAt = 0L,
        createdAt = 0L,
        isSystem = false,
        parentId = "0",
        etag = etag,
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )

    private class FakeSharedLinkBackend(
        private val infoResult: SharedLinkInfo = SharedLinkInfo("测试合集", "分享者", "", false, false, ""),
        private val dirs: Map<String, List<SharedLinkFile>>,
        private val saveHandler: (List<SharedLinkFile>, String) -> String = { _, _ -> "" },
        private val awaitHandler: (String) -> Unit = {},
    ) : CloudSharedLinkBackend {
        val listedDirs = mutableListOf<String>()
        val savedCalls = mutableListOf<Pair<String, List<String>>>()
        val clearedKeys = mutableListOf<String>()

        override fun isSavePending(shareKey: String, account: String): Boolean = false
        override fun clearSavePending(shareKey: String, account: String): Boolean {
            clearedKeys += shareKey
            return true
        }
        override suspend fun info(ref: SharedLinkRef): SharedLinkInfo = infoResult
        override suspend fun list(ref: SharedLinkRef, parentFileId: String, page: Int, limit: Int): SharedLinkPage =
            SharedLinkPage(listAll(ref, parentFileId), 0)
        override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
            listedDirs += parentFileId
            return dirs[parentFileId].orEmpty()
        }
        override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> = emptyList()
        override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> = items
        override suspend fun save(ref: SharedLinkRef, items: List<SharedLinkFile>, targetParentId: String, account: String): String {
            savedCalls += targetParentId to items.map { it.name }
            return saveHandler(items, targetParentId)
        }
        override suspend fun awaitSave(taskId: String) = awaitHandler(taskId)
    }

    private class FakeFileBackend(
        private val dirs: Map<String, List<PanFile>>,
    ) : CloudFileBackend {
        override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int): List<PanFile> =
            dirs[parentId].orEmpty()
        override suspend fun livePhotoLink(fileId: String) = ""
        override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String) =
            FilePage(emptyList(), false, 1)
        override suspend fun browseFolders(parentId: String, page: Int) = FolderBrowser.Page(emptyList(), false, 0, 0, null, null)
        override suspend fun mkdir(parentId: String, name: String) = ""
        override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = Unit
        override suspend fun rename(fileId: String, name: String) = Unit
        override suspend fun trash(fileIds: List<String>) = Unit
        override suspend fun move(fileIds: List<String>, targetParentId: String) = Unit
        override suspend fun trashList(page: Int) = FilePage(emptyList(), false, 1)
        override suspend fun restore(fileIds: List<String>) = Unit
        override suspend fun deleteForever(fileIds: List<String>, vCode: String) = Unit
        override suspend fun clearTrash(vCode: String) = Unit
        override suspend fun info(fileId: String): PanFile? = null
        override suspend fun filesByIds(fileIds: List<String>): List<PanFile> = emptyList()
        override suspend fun enableDirectLink(fileId: String) = Unit
        override suspend fun disableDirectLink(fileId: String) = Unit
        override suspend fun shortDirectLink(fileId: String) = ""
        override suspend fun folderStats(fileId: String) = FolderStats(0L, 0L, 0L)
        override suspend fun directDownloadUrls(file: PanFile): List<String> = emptyList()
    }

    @Test
    fun supportsOnlyQuarkGuangyaPikPakAndBaidu() {
        assertTrue(CloudProvider.QUARK.supportsIncrementalShareSave())
        assertTrue(CloudProvider.GUANGYA.supportsIncrementalShareSave())
        assertTrue(CloudProvider.PIKPAK.supportsIncrementalShareSave())
        assertTrue(CloudProvider.BAIDU.supportsIncrementalShareSave())
        assertFalse(CloudProvider.CLOUD123.supportsIncrementalShareSave())
        assertFalse(CloudProvider.PAN115.supportsIncrementalShareSave())
    }

    @Test
    fun savedShareLinkJsonRoundTripAndBaiduKeyNormalization() {
        val raw = listOf(
            SavedShareLink(
                id = "id-1",
                provider = CloudProvider.BAIDU,
                shareKey = "abcDEF",
                sharePwd = "1234",
                title = "连载合集",
                sourceDirId = "sub_1",
                sourcePathIds = listOf("root_a", "sub_1"),
                sourcePathLabel = "分享根目录 / 合集 / 第一季",
                trackedItemNames = listOf("剧A"),
                targetFolderId = "/追剧",
                targetFolderLabel = "全部文件 / 追剧",
                createdAt = 1000L,
                lastSyncAt = 2000L,
                lastAddedCount = 3,
                lastSkippedCount = 10,
                lastStatus = SavedShareSyncStatus.OK,
                lastMessage = "已增量转存 3 项",
            ),
            SavedShareLink(
                id = "id-2",
                provider = CloudProvider.QUARK,
                shareKey = "qk123456",
                title = "夸克番剧",
                targetFolderId = "fid_target",
                targetFolderLabel = "全部文件 / 番剧",
                createdAt = 500L,
            ),
        )
        val json = SavedShareLinkStore.toJson(raw)
        val parsed = SavedShareLinkStore.parseJson(json)
        assertEquals(2, parsed.size)
        assertEquals("1abcDEF", parsed[0].shareKey)
        assertEquals("https://pan.baidu.com/s/1abcDEF", parsed[0].canonicalUrl)
        assertEquals(listOf("root_a", "sub_1"), parsed[0].sourcePathIds)
        assertEquals(listOf("剧A"), parsed[0].trackedItemNames)
        assertEquals(SavedShareSyncStatus.OK, parsed[0].lastStatus)
        assertEquals("https://pan.quark.cn/s/qk123456", parsed[1].canonicalUrl)
    }

    @Test
    fun recursiveDiffTransfersNewSubfolderWholeAndOnlyMissingFilesInExistingSubfolder() = runBlocking {
        val shareBackend = FakeSharedLinkBackend(
            dirs = mapOf(
                "0" to listOf(
                    shareFile("sf_s1", "Season 1", isFolder = true),
                    shareFile("sf_s2", "Season 2", isFolder = true),
                    shareFile("sf_readme", "说明.txt", size = 100),
                ),
                "sf_s1" to listOf(
                    shareFile("sf_e1", "E01.mkv", size = 1000, etag = "0123456789abcdef0123456789abcdef"),
                    shareFile("sf_e2", "E02.mkv", size = 2000, etag = "abcdef0123456789abcdef0123456789"),
                    shareFile("sf_e3", "E03.mkv", size = 3000, etag = "fedcba9876543210fedcba9876543210"),
                ),
                "sf_s2" to listOf(
                    shareFile("sf_s2_e1", "S2E01.mkv", size = 4000),
                ),
            ),
        )
        val fileBackend = FakeFileBackend(
            dirs = mapOf(
                "target_root" to listOf(
                    panFile("tf_s1", "Season 1", isFolder = true),
                    panFile("tf_readme", "说明.txt", size = 100),
                ),
                "tf_s1" to listOf(
                    panFile("tf_e1", "E01.mkv", size = 1000, etag = "0123456789abcdef0123456789abcdef"),
                    // 本地已重命名但哈希与大小一致，应识别为已存在并跳过
                    panFile("tf_e2_renamed", "第二集.mkv", size = 2000, etag = "abcdef0123456789abcdef0123456789"),
                ),
            ),
        )
        val engine = IncrementalShareSync(
            sharedLinksFor = { shareBackend },
            filesFor = { fileBackend },
        )
        val link = SavedShareLink(
            id = "l1",
            provider = CloudProvider.GUANGYA,
            shareKey = "gy_share",
            title = "测试剧集",
            targetFolderId = "target_root",
            targetFolderLabel = "全部文件 / 追剧",
        )

        val result = engine.sync(link, account = "acc")
        assertFalse(result.hasFailure)
        assertEquals(2, result.savedCount)
        assertEquals(3, result.skippedCount)
        // 新目录 Season 2 直接整目录转存，不会浪费请求列 Season 2 的子文件
        assertFalse("sf_s2" in shareBackend.listedDirs)
        assertEquals(
            listOf(
                "target_root" to listOf("Season 2"),
                "tf_s1" to listOf("E03.mkv"),
            ),
            shareBackend.savedCalls,
        )
    }

    @Test
    fun tracksOnlySelectedRootFoldersAndWarmsUpAncestorChain() = runBlocking {
        val shareBackend = FakeSharedLinkBackend(
            dirs = mapOf(
                "0" to listOf(shareFile("parent_a", "合集", isFolder = true)),
                "parent_a" to listOf(
                    shareFile("drama_a", "剧A", isFolder = true),
                    shareFile("drama_b", "剧B", isFolder = true),
                ),
                "drama_a" to listOf(
                    shareFile("ep1", "E01.mp4"),
                    shareFile("ep2", "E02.mp4"),
                ),
                "drama_b" to listOf(shareFile("other", "Other.mp4")),
            ),
        )
        val fileBackend = FakeFileBackend(
            dirs = mapOf(
                "target" to listOf(panFile("t_a", "剧A", isFolder = true)),
                "t_a" to listOf(panFile("t_ep1", "E01.mp4")),
            ),
        )
        val engine = IncrementalShareSync({ shareBackend }, { fileBackend })
        val link = SavedShareLink(
            id = "l2",
            provider = CloudProvider.PIKPAK,
            shareKey = "pp_share",
            title = "剧A",
            sourceDirId = "parent_a",
            sourcePathIds = listOf("parent_a"),
            trackedItemNames = listOf("剧A"),
            targetFolderId = "target",
            targetFolderLabel = "全部文件 / 追剧",
        )

        val result = engine.sync(link, account = "acc")
        assertEquals(1, result.savedCount)
        assertEquals(1, result.skippedCount)
        // 先预热 "0"，再进入 "parent_a"，再下钻 "drama_a"，且完全不碰 "drama_b"
        assertEquals(listOf("0", "parent_a", "drama_a"), shareBackend.listedDirs)
        assertEquals(listOf("t_a" to listOf("E02.mp4")), shareBackend.savedCalls)
    }

    @Test
    fun chunksLargeBatchesRecoversQuarkTokenAndHandlesBaiduAsyncTask() = runBlocking {
        // 1) 夸克：65 项分 50 + 15 两批，且首次因令牌淘汰报错后自动重拉目录并重试成功
        val manyFiles = (1..65).map { shareFile("f$it", "EP$it.mkv") }
        var firstAttemptFailed = false
        val quarkShare = FakeSharedLinkBackend(
            dirs = mapOf("0" to manyFiles),
            saveHandler = { items, _ ->
                if (!firstAttemptFailed) {
                    firstAttemptFailed = true
                    throw ApiException("缺少「${items.first().name}」的转存令牌，请刷新该分享目录后重试")
                }
                "qk_task"
            },
        )
        val quarkEngine = IncrementalShareSync({ quarkShare }, { FakeFileBackend(mapOf("t" to emptyList())) })
        val quarkResult = quarkEngine.sync(
            SavedShareLink(id = "q", provider = CloudProvider.QUARK, shareKey = "qk", title = "夸克", targetFolderId = "t"),
            account = "acc",
        )
        assertFalse(quarkResult.hasFailure)
        assertEquals(65, quarkResult.savedCount)
        // 首次失败(50) + 重试成功(50) + 第二批(15)
        assertEquals(listOf(50, 50, 15), quarkShare.savedCalls.map { it.second.size })

        // 2) 百度：异步返回 task_id 计入 asyncSubmittedCount，不触发 awaitSave 异常
        var awaitCalled = false
        val baiduShare = FakeSharedLinkBackend(
            dirs = mapOf("0" to listOf(shareFile("b1", "new.mkv"))),
            saveHandler = { _, _ -> "bd_task_888" },
            awaitHandler = { awaitCalled = true; throw ApiException("不应调用阻塞 awaitSave") },
        )
        val baiduEngine = IncrementalShareSync({ baiduShare }, { FakeFileBackend(mapOf("/dst" to emptyList())) })
        val baiduResult = baiduEngine.sync(
            SavedShareLink(id = "b", provider = CloudProvider.BAIDU, shareKey = "1bdkey", title = "百度", targetFolderId = "/dst"),
            account = "acc",
        )
        assertFalse(awaitCalled)
        assertFalse(baiduResult.hasFailure)
        assertEquals(0, baiduResult.savedCount)
        assertEquals(1, baiduResult.asyncSubmittedCount)
        assertEquals(1, baiduResult.totalAcceptedCount)
    }

    @Test
    fun throwsExpiredExceptionWhenShareExpired() = runBlocking {
        val expiredShare = FakeSharedLinkBackend(
            infoResult = SharedLinkInfo("过期分享", "", "", false, true, "已失效"),
            dirs = emptyMap(),
        )
        val engine = IncrementalShareSync({ expiredShare }, { FakeFileBackend(emptyMap()) })
        try {
            engine.plan(SavedShareLink(id = "e", provider = CloudProvider.QUARK, shareKey = "dead", title = "过期"))
            fail("预期应抛出 IncrementalShareExpiredException")
        } catch (_: IncrementalShareExpiredException) {
            // expected
        }
    }

    @Test
    fun singleItemSaveAndUpdateCacheAndTransferredJsonRoundTrip() = runBlocking {
        val shareBackend = FakeSharedLinkBackend(
            dirs = mapOf(
                "0" to listOf(
                    shareFile("ep9", "第9集.mp4", size = 900L),
                    shareFile("ep8", "第8集.mp4", size = 800L),
                ),
            ),
        )
        val fileBackend = FakeFileBackend(dirs = mapOf("dst" to emptyList()))
        val engine = IncrementalShareSync({ shareBackend }, { fileBackend })
        val link = SavedShareLink(
            id = "link-1",
            provider = CloudProvider.GUANGYA,
            shareKey = "gy_99",
            title = "旧剧合集",
            sharerName = "影**客",
            expiration = "永久有效",
            targetFolderId = "dst",
            targetFolderLabel = "全部文件 / 旧剧",
        )
        val plan = engine.plan(link)
        engine.updateCache.putPlan(plan)
        assertEquals(2, engine.updateCache.get(link.id)?.remainingCount)

        val firstPending = engine.updateCache.get(link.id)!!.pendingItems.first()
        val single = engine.saveSingleItem(link, firstPending.batch, firstPending.file, account = "acc")
        assertFalse(single.asyncSubmitted)
        engine.updateCache.markItemSaved(link.id, firstPending.key)
        assertEquals(1, engine.updateCache.get(link.id)?.remainingCount)
        assertEquals(listOf("dst" to listOf("第9集.mp4")), shareBackend.savedCalls)

        val transferred = listOf(
            SavedTransferItem(
                id = "t1",
                provider = CloudProvider.QUARK,
                name = "第9集.mp4",
                isFolder = false,
                size = 974_400_000L,
                savedAt = 123456L,
                targetFolderId = "dst",
                targetFolderLabel = "全部文件 / 旧剧",
                sourceLinkId = link.id,
                sourceTitle = link.title,
            ),
        )
        val parsed = SavedShareLinkStore.parseTransferredJson(SavedShareLinkStore.toTransferredJson(transferred))
        assertEquals(1, parsed.size)
        assertEquals("第9集.mp4", parsed[0].name)
        assertEquals("dst", parsed[0].targetFolderId)
    }

    @Test
    fun parsesQuarkAndGuangyaCloudShareUpdatePayloads() {
        val json = Json { ignoreUnknownKeys = true }
        val quarkBackend = QuarkSharedLinkBackend(QuarkHttpClient())
        val quarkRow = json.parseToJsonElement(
            """
            {
              "share_id": "sh_1001",
              "share_url": "https://pan.quark.cn/s/abc123def456",
              "passcode": "8899",
              "title": "旧剧高清修复合集",
              "file_update_at": 1735560000,
              "update_file_cnt": 2,
              "pdir_fid": "dir_9",
              "pdir_name": "追剧目录",
              "expired_type": 1,
              "author": { "nick_name": "影客" },
              "update_files": [
                {
                  "fid": "f_ep9",
                  "file_name": "第9集.mp4",
                  "file_type": 1,
                  "size": 974400000,
                  "share_fid_token": "tok_ep9",
                  "pdir_fid": "0",
                  "preview_url": "https://img.example/ep9.jpg"
                }
              ]
            }
            """.trimIndent(),
        ) as JsonObject
        val qParsed = quarkBackend.parseQuarkShareUpdateRow(quarkRow)
        assertNotNull(qParsed)
        assertEquals("sh_1001", qParsed!!.cloudRecordId)
        assertEquals("abc123def456", qParsed.shareKey)
        assertEquals("8899", qParsed.sharePwd)
        assertEquals("影客", qParsed.sharerName)
        assertEquals("dir_9", qParsed.targetFolderId)
        assertEquals("追剧目录", qParsed.targetFolderLabel)
        assertEquals("永久有效", qParsed.expiration)
        assertEquals(1, qParsed.updateFiles.size)
        assertEquals("https://img.example/ep9.jpg", qParsed.updateFiles[0].thumbnail)

        val guangyaBackend = GuangyaSharedLinkBackend(GuangyaHttpClient { "dev-1" })
        val gyRow = json.parseToJsonElement(
            """
            {
              "subscriptionId": "sub_77",
              "shareUrl": "https://www.guangyapan.com/s/gyShare88",
              "code": "4321",
              "title": "名侦探柯南",
              "sharerName": "唐*鸭",
              "updateTime": 1735560500,
              "parentId": "folder_conan",
              "parentName": "动画",
              "updateFiles": [
                {
                  "fileId": "gy_f1",
                  "fileName": "Conan.01.mp4",
                  "resType": 1,
                  "fileSize": 391900000,
                  "thumbnail": "https://img.example/conan.jpg"
                }
              ]
            }
            """.trimIndent(),
        ) as JsonObject
        val gParsed = guangyaBackend.parseSubscriptionRow(gyRow)
        assertNotNull(gParsed)
        assertEquals("sub_77", gParsed!!.cloudRecordId)
        assertEquals("gyShare88", gParsed.shareKey)
        assertEquals("4321", gParsed.sharePwd)
        assertEquals("唐*鸭", gParsed.sharerName)
        assertEquals("folder_conan", gParsed.targetFolderId)
        assertEquals(1, gParsed.updateFiles.size)
        assertEquals("Conan.01.mp4", gParsed.updateFiles[0].name)
        assertEquals("https://img.example/conan.jpg", gParsed.updateFiles[0].thumbnail)
    }

    @Test
    fun mergesLocalAndCloudTransferredItemsAndSeedsCloudUpdateCache() {
        val local = listOf(
            SavedTransferItem(
                id = "local_1",
                provider = CloudProvider.GUANGYA,
                name = "Movie.iso",
                isFolder = false,
                size = 500L,
                savedAt = 1000L,
                targetFolderId = "dir_1",
                targetFolderLabel = "全部文件 / 原盘",
                sourceTitle = "原盘合集",
            ),
        )
        val cloud = listOf(
            SavedTransferItem(
                id = "cloud_guangya_1",
                provider = CloudProvider.GUANGYA,
                name = "Movie.iso",
                isFolder = false,
                size = 500L,
                savedAt = 2000L,
                targetFolderId = "dir_1",
                targetFolderLabel = "网盘目录",
                thumbnail = "https://img.example/movie.jpg",
                fromCloud = true,
            ),
            SavedTransferItem(
                id = "cloud_guangya_2",
                provider = CloudProvider.GUANGYA,
                name = "OldMovie.mkv",
                isFolder = false,
                size = 800L,
                savedAt = 1500L,
                targetFolderId = "0",
                targetFolderLabel = "全部文件",
                thumbnail = "https://img.example/old.jpg",
                fromCloud = true,
            ),
        )
        val merged = mergeTransferredItems(local, cloud)
        assertEquals(2, merged.size)
        // 去重后保留本地精准目录名与来源标题，同时补充云端缩略图和更新时间戳
        assertEquals("Movie.iso", merged[0].name)
        assertEquals("全部文件 / 原盘", merged[0].targetFolderLabel)
        assertEquals("https://img.example/movie.jpg", merged[0].thumbnail)
        assertEquals(2000L, merged[0].savedAt)
        assertEquals("OldMovie.mkv", merged[1].name)
        assertTrue(merged[1].fromCloud)

        // 云端更新文件可直接预填充 SavedShareUpdateCache，且不覆盖已扫描的本地递归比对计划
        val cache = SavedShareUpdateCache()
        val link = SavedShareLink(
            id = "link_qk",
            provider = CloudProvider.QUARK,
            shareKey = "abc123",
            title = "测试合集",
            targetFolderId = "dir_9",
        )
        val cloudRec = CloudShareUpdateRecord(
            cloudRecordId = "sh_1",
            provider = CloudProvider.QUARK,
            shareKey = "abc123",
            title = "测试合集",
            updateFiles = listOf(shareFile("f1", "EP10.mp4", size = 100L)),
        )
        cache.seedFromCloudUpdate(link, cloudRec)
        assertEquals(1, cache.get(link.id)?.remainingCount)

        // 本地递归比对扫描完成后（scannedDirs > 0），普通 seed 不会覆盖它
        val localPlan = IncrementalSharePlan(
            link = link,
            info = SharedLinkInfo("测试合集", "", "", false, false, ""),
            batches = listOf(
                IncrementalDiffBatch("0", "dir_9", "", listOf(shareFile("f1", "EP10.mp4"), shareFile("f2", "EP11.mp4"))),
            ),
            skippedCount = 9,
            scannedDirs = 2,
        )
        cache.putPlan(localPlan)
        cache.seedFromCloudUpdate(link, cloudRec, force = false)
        assertEquals(2, cache.get(link.id)?.remainingCount)
    }

    @Test
    fun parsesBaiduTransferListAndSubscribeListPayloads() {
        val json = Json { ignoreUnknownKeys = true }
        val baiduBackend = BaiduSharedLinkBackend(BaiduHttpClient())
        val transferResp = json.parseToJsonElement(
            """
            {
              "errno": 0,
              "data": {
                "transfer_list": [
                  {
                    "fs_id": 884221001,
                    "server_filename": "测试剧集合集",
                    "isdir": 1,
                    "size": 0,
                    "parent_path": "/同步/追剧/",
                    "path": "/同步/追剧/测试剧集合集",
                    "transfer_time": 1735560000,
                    "md5": "",
                    "thumbs": { "url1": "https://img.example/bd1.jpg" }
                  },
                  {
                    "fs_id": 884221002,
                    "server_filename": "番外篇.mp4",
                    "isdir": 0,
                    "size": 524288000,
                    "parent_path": "/",
                    "path": "/番外篇.mp4",
                    "transfer_time": 1735550000,
                    "md5": "0123456789abcdef0123456789abcdef",
                    "thumbs": { "url3": "https://img.example/bd2.jpg" }
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject
        val transferred = baiduBackend.parseBaiduTransferList(transferResp)
        assertEquals(2, transferred.size)
        assertEquals("测试剧集合集", transferred[0].name)
        assertTrue(transferred[0].isFolder)
        assertEquals("/同步/追剧", transferred[0].targetFolderId)
        assertEquals("追剧", transferred[0].targetFolderLabel)
        assertEquals(1735560000_000L, transferred[0].savedAt)
        assertEquals("番外篇.mp4", transferred[1].name)
        assertEquals("/", transferred[1].targetFolderId)
        assertEquals("全部文件", transferred[1].targetFolderLabel)

        val subscribeResp = json.parseToJsonElement(
            """
            {
              "errno": 0,
              "data": {
                "count": 2,
                "list": [
                  {
                    "share_id": "109928374",
                    "ctime": 1735560000,
                    "mtime": 1735561000,
                    "has_update": true,
                    "last_update_time": 1735562000,
                    "share_link_info": {
                      "short_url": "abcDEF123",
                      "short_link": "https://pan.baidu.com/s/1abcDEF123",
                      "sharelink_command": "通过网盘分享的文件：测试剧集合集\n链接: https://pan.baidu.com/s/1abcDEF123?pwd=xy9z 提取码: xy9z",
                      "typical_path": "/合集/测试剧集合集",
                      "status": 0,
                      "status_tips": "",
                      "expired_type": 1
                    },
                    "share_user_info": {
                      "uname": "资源君"
                    }
                  },
                  {
                    "share_id": "109928375",
                    "ctime": 1735500000,
                    "mtime": 1735500000,
                    "has_update": false,
                    "share_link_info": {
                      "short_url": "1deadLink",
                      "short_link": "https://pan.baidu.com/s/1deadLink",
                      "sharelink_command": "",
                      "typical_path": "分享已过期",
                      "status": -7,
                      "status_tips": "分享已过期",
                      "expired_type": 0,
                      "share_file_list": [
                        { "PathName": "/旧资源/绝版文档.pdf" }
                      ]
                    },
                    "share_user_info": {
                      "uname": "旧分享者"
                    }
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject
        val updates = baiduBackend.parseBaiduSubscribeList(
            resp = subscribeResp,
            parentBySec = mapOf(1735560000L to "/同步/追剧"),
            parentByName = emptyMap(),
        )
        assertEquals(2, updates.size)
        assertEquals("1abcDEF123", updates[0].shareKey)
        assertEquals("xy9z", updates[0].sharePwd)
        assertEquals("测试剧集合集", updates[0].title)
        assertEquals("资源君", updates[0].sharerName)
        assertEquals("/同步/追剧", updates[0].targetFolderId)
        assertEquals("追剧", updates[0].targetFolderLabel)
        assertEquals("永久有效", updates[0].expiration)
        assertEquals(1, updates[0].updateCount)
        assertFalse(updates[0].expired)

        assertEquals("1deadLink", updates[1].shareKey)
        assertEquals("绝版文档.pdf", updates[1].title)
        assertTrue(updates[1].expired)
        assertEquals("分享已过期", updates[1].expiration)
    }

    @Test
    fun parsesPikPakEventsAndShareUpdatesPayloads() {
        val json = Json { ignoreUnknownKeys = true }
        val eventsResp = json.parseToJsonElement(
            """
            {
              "events": [
                {
                  "id": "ev_play",
                  "type": "TYPE_PLAY",
                  "created_time": "2026-12-30T10:00:00.000+08:00",
                  "reference_resource": {
                    "id": "f_play",
                    "name": "playing.mp4",
                    "kind": "drive#file",
                    "size": "1024"
                  }
                },
                {
                  "id": "ev_restore_1",
                  "type": "TYPE_RESTORE",
                  "folder_id": "dir_pp_target",
                  "created_time": "2026-12-30T11:00:00.000+08:00",
                  "reference_resource": {
                    "id": "f_restored_1",
                    "parent_id": "dir_pp_target",
                    "name": "动漫合集",
                    "kind": "drive#folder",
                    "size": "0",
                    "thumbnail_link": "https://img.example/pp1.jpg",
                    "params": {
                      "original_share_id": "VO_Share_1",
                      "url": "https://mypikpak.com/s/VO_Share_1"
                    }
                  }
                }
              ]
            }
            """.trimIndent(),
        ) as JsonObject
        val parsedEvents = PikPakSharedLinkBackend.parseEventsPayload(eventsResp)
        val transferred = parsedEvents.items
        assertEquals(1, transferred.size)
        assertEquals("动漫合集", transferred[0].name)
        assertTrue(transferred[0].isFolder)
        assertEquals("dir_pp_target", transferred[0].targetFolderId)
        assertEquals("https://img.example/pp1.jpg", transferred[0].thumbnail)
        assertEquals("dir_pp_target", parsedEvents.shareTargets["VO_Share_1"])

        val followResp = json.parseToJsonElement(
            """
            {
              "follow_record": [
                {
                  "share_id": "VO_Share_1",
                  "share_name": "/动漫合集",
                  "share_user_name": "分享达人",
                  "share_status": "OK",
                  "share_status_text": "",
                  "expiration_at": "-1",
                  "follow_time": "2026-12-28T08:00:00.000+08:00",
                  "share_update_time": "2026-12-30T12:00:00.000+08:00"
                },
                {
                  "share_id": "VO_Share_Dead",
                  "share_name": "已删合集",
                  "share_user_name": "路人",
                  "share_status": "DELETED",
                  "share_status_text": "文件已被删除",
                  "expiration_at": "-1",
                  "follow_time": "2026-12-20T08:00:00.000+08:00"
                }
              ]
            }
            """.trimIndent(),
        ) as JsonObject
        val reviewResp = json.parseToJsonElement(
            """
            {
              "update_records": [
                {
                  "record_type": "update",
                  "share_id": "VO_Share_1",
                  "share_title": "动漫合集",
                  "user_name": "分享达人",
                  "updated_at": "2026-12-30T12:30:00.000+08:00",
                  "file_count": 1,
                  "file_ids": "fid_ep12",
                  "file_total_size": 734003200,
                  "folder_name": "动漫合集 > 第12集.mp4",
                  "thumbnail": "https://img.example/ep12.jpg"
                }
              ]
            }
            """.trimIndent(),
        ) as JsonObject
        val updates = PikPakSharedLinkBackend.parsePikPakShareUpdates(
            followRoot = followResp,
            reviewRoot = reviewResp,
            eventFallback = parsedEvents.shareUpdates,
            targetFolderByShareId = parsedEvents.shareTargets,
        )
        assertEquals(2, updates.size)
        assertEquals("VO_Share_1", updates[0].shareKey)
        assertEquals("动漫合集", updates[0].title)
        assertEquals("分享达人", updates[0].sharerName)
        assertEquals("dir_pp_target", updates[0].targetFolderId)
        assertEquals("永久有效", updates[0].expiration)
        assertEquals(1, updates[0].updateFiles.size)
        assertEquals("fid_ep12", updates[0].updateFiles[0].id)
        assertEquals("第12集.mp4", updates[0].updateFiles[0].name)
        assertEquals(734003200L, updates[0].updateFiles[0].size)
        assertEquals("https://img.example/ep12.jpg", updates[0].updateFiles[0].thumbnail)

        assertEquals("VO_Share_Dead", updates[1].shareKey)
        assertTrue(updates[1].expired)
        assertEquals("文件已被删除", updates[1].expiration)
    }
}
