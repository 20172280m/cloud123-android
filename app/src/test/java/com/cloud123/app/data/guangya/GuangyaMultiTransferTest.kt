package com.cloud123.app.data.guangya

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuangyaMultiTransferTest {

    private fun fakeFile(id: String, name: String, isFolder: Boolean = false, parentId: String = "0") = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = if (isFolder) 0L else 1024L,
        downloadSize = 0L,
        modifiedAt = 1798180000L,
        createdAt = 1798180000L,
        isSystem = false,
        parentId = parentId,
        etag = "",
        s3KeyFlag = "",
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )

    private fun memoryStore(initialRaw: String? = null): Pair<GuangyaMultiTransferStore, () -> String?> {
        var box = initialRaw
        val store = GuangyaMultiTransferStore(
            readRaw = { box },
            writeRaw = { text -> box = text; true },
        )
        return store to { box }
    }

    private fun dummyUploadTokenBackend() = GuangyaUploadTokenBackend(GuangyaHttpClient { "test_device_id" })

    @Test
    fun signatureMatchesMd5RawBytesThenSha512HexVector() {
        val sign = GuangyaDeveloperClient.buildSignature(
            clientId = "dvlp_demo_001",
            clientSecret = "sec_demo_999",
            nonce = "0123456789abcdef",
            timestampSec = 1700000000L,
        )
        assertEquals(128, sign.length)
        assertEquals(
            "091e66dca124be0dcacba5020a67ff29b89c071ee9d87aafaa9cef9897b819a1eb8b2239d507f4e852905ee3ccfd4b3b7b138a250fcc76c23f994137c5148c44",
            sign,
        )

        val headers = GuangyaDeveloperClient.buildHeaders(
            clientId = "dvlp_demo_001",
            clientSecret = "sec_demo_999",
            nonce = "0123456789abcdef",
            timestampSec = 1700000000L,
        )
        assertEquals("dvlp_demo_001", headers["client_id"])
        assertEquals("0123456789abcdef", headers["nonce"])
        assertEquals("1700000000", headers["timestamp"])
        assertEquals(sign, headers["sign"])
    }

    @Test
    fun mapsBusinessCodesAndValidatesAsciiCredentials() {
        assertEquals("文件尚未通过预审，暂时不能秒传", GuangyaDeveloperClient.mapErrorMessage(18011))
        assertEquals("这些文件已经传给该小号，不能重复传输", GuangyaDeveloperClient.mapErrorMessage(18014))
        assertEquals("发送账号与接收账号相同，不能互传", GuangyaDeveloperClient.mapErrorMessage(18003))
        assertEquals("开发者凭据无效或已删除", GuangyaDeveloperClient.mapErrorMessage(18020))
        assertEquals("自定义提示", GuangyaDeveloperClient.mapErrorMessage(99999, "自定义提示"))

        val badWhitespace = runCatching {
            GuangyaDeveloperClient.normalizeAsciiSetting("cid with space", "client_id")
        }.isFailure
        assertTrue(badWhitespace)
        val badShortNonce = runCatching {
            GuangyaDeveloperClient.buildSignature("cid_1", "sec_1", "short_nonce", 1700000000L)
        }.isFailure
        assertTrue(badShortNonce)
    }

    @Test
    fun storeResetsVerificationOnCredentialChangeAndProtectsCorruptJson() {
        val (store, _) = memoryStore()
        store.saveCredentials("cid_alpha", "sec_alpha")
        assertTrue(store.current.configured)
        assertFalse(store.current.isVerifiedFor("uid_1"))

        store.markVerified(accountId = "uid_1", clientId = "cid_alpha", autoEnable = true, nowSec = 1798180000L)
        assertTrue(store.current.isVerifiedFor("uid_1"))
        assertTrue(store.current.isEnabledFor("uid_1"))
        // 切换不同账号后校验自动失效，防止串号
        assertFalse(store.current.isVerifiedFor("uid_2"))
        assertFalse(store.current.isEnabledFor("uid_2"))

        // 修改凭证后清除验证与启用状态
        store.saveCredentials("cid_beta", null)
        assertEquals("cid_beta", store.current.clientId)
        assertEquals("sec_alpha", store.current.clientSecret)
        assertFalse(store.current.isVerifiedFor("uid_1"))
        assertFalse(store.current.enabled)

        // 小号 TOKEN 增改删与脱敏显示
        store.upsertTarget(null, "备用号 1", "TOKEN20261225demo99", nowSec = 1798180100L)
        assertEquals(1, store.current.targets.size)
        val target = store.current.targets.first()
        assertEquals("TOKE••••mo99", target.maskedToken)
        store.upsertTarget(target.id, "备用号 A", null, nowSec = 1798180200L)
        assertEquals("备用号 A", store.current.targets.first().name)
        assertEquals("TOKEN20261225demo99", store.current.targets.first().tokenId)
        store.deleteTarget(target.id)
        assertTrue(store.current.targets.isEmpty())

        // 损坏 JSON 不可覆盖原始持久化数据
        val rawCorrupt = "{corrupt-json"
        val (corruptStore, rawReader) = memoryStore(rawCorrupt)
        assertTrue(corruptStore.storageError.isNotBlank())
        corruptStore.setObfuscatePreAuditNames(true)
        assertEquals(rawCorrupt, rawReader())
    }

    @Test
    fun verifyCurrentAccountAndDirectUploadSuccessAndAlreadyTransferredSkip() = runBlocking {
        val (store, _) = memoryStore()
        store.saveCredentials("cid_test", "sec_test")
        store.upsertTarget(null, "小号1", "TOKEN_TARGET_001")
        val targetId = store.current.targets.first().id

        var detailProbeCount = 0
        var uploadSubmitCount = 0
        var returnAlreadyTransferred = false
        val fakeClient = object : GuangyaDeveloperClient() {
            override suspend fun post(
                clientId: String,
                clientSecret: String,
                endpoint: String,
                body: JsonObject,
            ): JsonObject = when (endpoint) {
                PATH_FILE_DETAIL -> {
                    detailProbeCount++
                    assertEquals("root_file_1", body["fileId"]?.jsonPrimitive?.contentOrNull)
                    buildJsonObject { put("code", 0); putJsonObject("data") { put("fileId", "root_file_1") } }
                }
                PATH_UPLOAD_BY_FILEID -> {
                    uploadSubmitCount++
                    if (returnAlreadyTransferred) {
                        throw GuangyaDeveloperApiException(
                            message = mapErrorMessage(CODE_ALREADY_TRANSFERRED),
                            apiCode = CODE_ALREADY_TRANSFERRED,
                        )
                    }
                    buildJsonObject { put("code", 0); putJsonObject("data") { put("task_id", "up_task_1") } }
                }
                PATH_UPLOAD_STATUS -> buildJsonObject {
                    put("code", 0)
                    putJsonObject("data") {
                        put("status", "success")
                        put("total_count", 1)
                        put("success_count", 1)
                        put("skipped_count", 0)
                    }
                }
                else -> error("unexpected endpoint $endpoint")
            }
        }

        val controller = GuangyaMultiTransferController(
            storeProvider = { store },
            developerClient = fakeClient,
            uploadTokenBackend = dummyUploadTokenBackend(),
            profileLoader = { UserProfile(rawUid = "gy_uid_demo", isVip = true, provider = CloudProvider.GUANGYA) },
            listRootFirstItem = { fakeFile("root_file_1", "示例视频.mkv") },
            listFolderAll = { emptyList() },
            fileInfoLoader = { fakeFile(it, "示例视频.mkv") },
            renameFile = { _, _ -> },
        )

        val verifiedUid = controller.verifyCurrentAccount()
        assertEquals("gy_uid_demo", verifiedUid)
        assertEquals(1, detailProbeCount)
        assertTrue(store.current.isEnabledFor("gy_uid_demo"))

        // 直传成功路径
        val directJob = GuangyaMultiTransferJob(
            targetId = targetId,
            targetName = "小号1",
            fileIds = listOf("f_100"),
            fileNames = listOf("Movie.mkv"),
        )
        store.upsertJob(directJob)
        controller.executeJob(store, directJob.id)
        val finishedDirect = store.current.jobs.first { it.id == directJob.id }
        assertEquals(GuangyaMultiTransferJob.STATUS_SUCCESS, finishedDirect.status)
        assertEquals(GuangyaMultiTransferJob.PHASE_COMPLETED, finishedDirect.phase)
        assertEquals(1, finishedDirect.successCount)
        assertEquals(1, uploadSubmitCount)

        // 18014 已传过优雅跳过
        returnAlreadyTransferred = true
        val skipJob = GuangyaMultiTransferJob(
            targetId = targetId,
            targetName = "小号1",
            fileIds = listOf("f_100"),
            fileNames = listOf("Movie.mkv"),
        )
        store.upsertJob(skipJob)
        controller.executeJob(store, skipJob.id)
        val finishedSkip = store.current.jobs.first { it.id == skipJob.id }
        assertEquals(GuangyaMultiTransferJob.STATUS_SUCCESS, finishedSkip.status)
        assertEquals(1, finishedSkip.skippedCount)
        assertTrue(finishedSkip.message.contains("无需重复传输"))
    }

    @Test
    fun triggers20ItemBatchedPreAuditOn18011AndRestoresTemporaryNamesOnSuccessAndFailure() = runBlocking {
        val (store, _) = memoryStore()
        store.saveCredentials("cid_test", "sec_test")
        store.markVerified("gy_uid_demo", "cid_test", autoEnable = true)
        store.setObfuscatePreAuditNames(true)
        store.upsertTarget(null, "小号2", "TOKEN_TARGET_002")
        val targetId = store.current.targets.first().id

        // 25 个子文件，验证递归展开后拆成 20 + 5 两批预审，且每项都会先临时改名再恢复原名
        val children = (1..25).map { idx -> fakeFile("leaf_$idx", "剧集_E%02d.mkv".format(idx), parentId = "dir_1") }
        val liveNames = children.associate { it.id to it.name }.toMutableMap()
        val renameHistory = mutableListOf<Pair<String, String>>()
        val preAuditBatchSizes = mutableListOf<Int>()
        var uploadAttempt = 0
        var rejectAllPreAudit = false

        val fakeClient = object : GuangyaDeveloperClient() {
            override suspend fun post(
                clientId: String,
                clientSecret: String,
                endpoint: String,
                body: JsonObject,
            ): JsonObject = when (endpoint) {
                PATH_UPLOAD_BY_FILEID -> {
                    uploadAttempt++
                    if (uploadAttempt == 1) {
                        throw GuangyaDeveloperApiException(
                            message = mapErrorMessage(CODE_NEEDS_PRE_AUDIT),
                            apiCode = CODE_NEEDS_PRE_AUDIT,
                        )
                    }
                    // 第二次提交时必须携带原始选中的文件夹 ID
                    val ids = body["file_ids"]!!.jsonArray.map { it.jsonPrimitive.content }
                    assertEquals(listOf("dir_1"), ids)
                    buildJsonObject { put("code", 0); putJsonObject("data") { put("task_id", "up_after_pre") } }
                }
                PATH_PRE_UPLOAD -> {
                    val ids = body["file_ids"]!!.jsonArray.map { it.jsonPrimitive.content }
                    preAuditBatchSizes += ids.size
                    // 预审提交瞬间，所有文件必须已落盘为临时名
                    ids.forEach { fid ->
                        assertTrue("expected temp name for $fid", liveNames[fid]!!.startsWith("gy_tmp_"))
                        assertTrue("expected .mkv ext preserved", liveNames[fid]!!.endsWith(".mkv"))
                    }
                    buildJsonObject { put("code", 0); putJsonObject("data") { put("task_id", "pre_${preAuditBatchSizes.size}") } }
                }
                PATH_PRE_UPLOAD_STATUS -> {
                    val tid = body["task_id"]!!.jsonPrimitive.content
                    val batchSize = if (tid == "pre_1") 20 else 5
                    buildJsonObject {
                        put("code", 0)
                        putJsonObject("data") {
                            put("status", if (rejectAllPreAudit) 4 else 3)
                            put("total_count", batchSize)
                            put("passed_count", if (rejectAllPreAudit) 0 else batchSize)
                            put("rejected_count", if (rejectAllPreAudit) batchSize else 0)
                        }
                    }
                }
                PATH_UPLOAD_STATUS -> buildJsonObject {
                    put("code", 0)
                    putJsonObject("data") {
                        put("status", "success")
                        put("total_count", 25)
                        put("success_count", 25)
                        put("skipped_count", 0)
                    }
                }
                else -> error("unexpected endpoint $endpoint")
            }
        }

        val controller = GuangyaMultiTransferController(
            storeProvider = { store },
            developerClient = fakeClient,
            uploadTokenBackend = dummyUploadTokenBackend(),
            profileLoader = { UserProfile(rawUid = "gy_uid_demo", isVip = true, provider = CloudProvider.GUANGYA) },
            listRootFirstItem = { fakeFile("dir_1", "我的剧集", isFolder = true) },
            listFolderAll = { folderId -> if (folderId == "dir_1") children else emptyList() },
            fileInfoLoader = { fid ->
                if (fid == "dir_1") fakeFile("dir_1", "我的剧集", isFolder = true)
                else liveNames[fid]?.let { fakeFile(fid, it, parentId = "dir_1") }
            },
            renameFile = { fid, newName ->
                // 校验落盘先于远端改名：临时改名时，持久化里一定已有原名记录
                if (newName.startsWith("gy_tmp_")) {
                    val rec = store.current.nameRestores.firstOrNull { it.fileId == fid && it.status == GuangyaPendingNameRestore.STATUS_ACTIVE }
                    assertTrue("restore WAL must exist before remote rename", rec != null && rec.originalName == liveNames[fid])
                }
                liveNames[fid] = newName
                renameHistory += fid to newName
            },
        )

        // 1) 成功路径：20 + 5 预审通过后完成秒传，并恢复全部 25 个原文件名
        val job1 = GuangyaMultiTransferJob(
            targetId = targetId,
            targetName = "小号2",
            fileIds = listOf("dir_1"),
            fileNames = listOf("我的剧集"),
        )
        store.upsertJob(job1)
        controller.executeJob(store, job1.id)

        val done1 = store.current.jobs.first { it.id == job1.id }
        assertEquals(GuangyaMultiTransferJob.STATUS_SUCCESS, done1.status)
        assertEquals(listOf(20, 5), preAuditBatchSizes)
        assertEquals(25, done1.passedCount)
        assertEquals(0, store.current.pendingRestoreCount)
        children.forEach { child ->
            assertEquals("original name must be restored", child.name, liveNames[child.id])
        }
        assertEquals(50, renameHistory.size)

        // 2) 失败路径：预审全部拒绝，任务失败，但临时改名依然全部恢复原名
        uploadAttempt = 0
        rejectAllPreAudit = true
        val job2 = GuangyaMultiTransferJob(
            targetId = targetId,
            targetName = "小号2",
            fileIds = listOf("dir_1"),
            fileNames = listOf("我的剧集"),
        )
        store.upsertJob(job2)
        controller.executeJob(store, job2.id)

        val done2 = store.current.jobs.first { it.id == job2.id }
        assertEquals(GuangyaMultiTransferJob.STATUS_FAILED, done2.status)
        assertTrue(done2.message.contains("预审未通过"))
        assertEquals(0, store.current.pendingRestoreCount)
        children.forEach { child ->
            assertEquals("original name must be restored even on failure", child.name, liveNames[child.id])
        }
    }

    @Test
    fun defersNameRestoreWhileAnotherJobIsStillActiveOnSameFile() = runBlocking {
        val (store, _) = memoryStore()
        var currentRemoteName = "gy_tmp_abc123.mkv"
        val renames = mutableListOf<String>()

        store.recordNameRestore(
            GuangyaPendingNameRestore(
                jobId = "job_a",
                fileId = "f_shared",
                originalName = "原始片名.mkv",
                temporaryName = "gy_tmp_abc123.mkv",
                status = GuangyaPendingNameRestore.STATUS_ACTIVE,
            ),
        )
        store.recordNameRestore(
            GuangyaPendingNameRestore(
                jobId = "job_b",
                fileId = "f_shared",
                originalName = "原始片名.mkv",
                temporaryName = "gy_tmp_abc123.mkv",
                status = GuangyaPendingNameRestore.STATUS_ACTIVE,
            ),
        )

        val controller = GuangyaMultiTransferController(
            storeProvider = { store },
            developerClient = GuangyaDeveloperClient(),
            uploadTokenBackend = dummyUploadTokenBackend(),
            profileLoader = { UserProfile(rawUid = "gy_uid_demo", isVip = true, provider = CloudProvider.GUANGYA) },
            listRootFirstItem = { null },
            listFolderAll = { emptyList() },
            fileInfoLoader = { fakeFile(it, currentRemoteName) },
            renameFile = { _, name ->
                currentRemoteName = name
                renames += name
            },
        )

        // job_a 结束时 job_b 仍处于 active，应暂缓恢复
        val (r1, d1, f1) = controller.releaseAndRestoreNames(store, "job_a")
        assertEquals(0, r1)
        assertEquals(1, d1)
        assertEquals(0, f1)
        assertNotEquals("原始片名.mkv", currentRemoteName)
        assertTrue(renames.isEmpty())

        // job_b 结束后不再有并发 active 任务，立即恢复原名
        val (r2, d2, f2) = controller.releaseAndRestoreNames(store, "job_b")
        assertEquals(1, r2)
        assertEquals(0, d2)
        assertEquals(0, f2)
        assertEquals("原始片名.mkv", currentRemoteName)
        assertEquals(listOf("原始片名.mkv"), renames)
    }
}
