package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale

data class GuangyaPreAuditSummary(
    val totalCount: Int,
    val passedCount: Int,
    val rejectedCount: Int,
    val pendingCount: Int,
    val failedBatches: Int,
    val done: Boolean,
)

/**
 * 光鸭「多号秒传」任务调度引擎：
 * - 自动拉取当前 VIP 大号开发者凭证（或手动配置）+ 防串号双通道所有权校验；
 * - 提交直传（`upload_by_fileid`），遇到 `18011` 自动递归展开目录、按每批 20 项提交预审并轮询；
 * - 可选开启「预审期间临时改名并自动恢复」（默认关闭），改名前先持久化原名，任务结束/失败/取消及重开均确保还原。
 */
class GuangyaMultiTransferController(
    private val storeProvider: () -> GuangyaMultiTransferStore,
    private val developerClient: GuangyaDeveloperClient,
    private val uploadTokenBackend: GuangyaUploadTokenBackend,
    private val profileLoader: suspend () -> UserProfile,
    private val listRootFirstItem: suspend () -> PanFile?,
    private val listFolderAll: suspend (parentId: String) -> List<PanFile>,
    private val fileInfoLoader: suspend (fileId: String) -> PanFile?,
    private val renameFile: suspend (fileId: String, newName: String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val runningJobIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val nameMutationLock = Mutex()

    val store: GuangyaMultiTransferStore get() = storeProvider()

    /** 一键拉取当前光鸭 VIP 账号自己的 `client_id` / `client_secret` 并写入配置（需随后验证账号）。 */
    suspend fun autoFillDeveloperCreds(): GuangyaDeveloperCreds {
        val profile = profileLoader()
        if (!profile.isVip) {
            throw ApiException("云盘开放能力为会员功能，请先开通光鸭云盘会员")
        }
        val uid = profile.rawUid.ifBlank { profile.stableUid }
        val creds = uploadTokenBackend.getOrCreateDeveloperCreds(uid)
        store.saveCredentials(creds.clientId, creds.clientSecret)
        return creds
    }

    /**
     * 双通道防串号校验：
     * 先用当前 C 端登录态读取一个 `fileId`，再用开发者签名读取同一个 `fileId`；
     * 两次都成功才认定 `client_id` 属于当前登录账号。
     */
    suspend fun verifyCurrentAccount(probeFileId: String? = null): String {
        val st = store.current
        if (!st.configured) throw ApiException("请先填写或一键获取开发者 client_id 和 client_secret")
        val profile = profileLoader()
        val accountId = profile.rawUid.ifBlank { profile.stableUid }
        if (accountId.isBlank()) throw ApiException("无法获取当前光鸭账号标识，请重新登录")

        val probeId = if (!probeFileId.isNullOrBlank()) {
            val clean = probeFileId.trim()
            fileInfoLoader(clean) ?: throw ApiException("当前账号下未找到用于校验的文件")
            clean
        } else {
            val first = listRootFirstItem()
                ?: throw ApiException("当前账号根目录为空，请先创建一个文件夹后再验证")
            first.id
        }

        developerClient.getFileDetail(st.clientId, st.clientSecret, probeId)
        store.markVerified(accountId = accountId, clientId = st.clientId, autoEnable = true)
        return accountId
    }

    /** 发起一次多号秒传任务（最多 20 项）并在后台协程推进状态机。 */
    suspend fun startTransfer(targetId: String, files: List<PanFile>): GuangyaMultiTransferJob {
        require(files.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        require(files.size <= GuangyaDeveloperClient.MAX_ITEMS_PER_TRANSFER) {
            "开发者接口一次最多互传 ${GuangyaDeveloperClient.MAX_ITEMS_PER_TRANSFER} 项"
        }
        val st = store.current
        val profile = profileLoader()
        val currentUid = profile.rawUid.ifBlank { profile.stableUid }
        if (!st.configured) throw ApiException("请先在「多号秒传」配置开发者凭证")
        if (!st.isEnabledFor(currentUid)) throw ApiException("请先在「多号秒传」验证并开启当前账号")
        val target = st.targets.firstOrNull { it.id == targetId }
            ?: throw ApiException("请选择有效的小号接收 TOKEN")

        val sorted = files.distinctBy { it.id }.sortedBy { it.id }
        val fileIds = sorted.map { it.id }
        val fileNames = sorted.map { it.name.take(255) }

        val duplicate = st.jobs.firstOrNull {
            it.isActive && it.targetId == target.id && it.fileIds == fileIds
        }
        if (duplicate != null) {
            throw ApiException("相同的秒传任务正在进行中，请在任务记录中查看进度")
        }

        val job = GuangyaMultiTransferJob(
            targetId = target.id,
            targetName = target.name,
            fileIds = fileIds,
            fileNames = fileNames,
            status = GuangyaMultiTransferJob.STATUS_QUEUED,
            phase = GuangyaMultiTransferJob.PHASE_DIRECT,
            totalCount = fileIds.size,
            workTotalCount = fileIds.size,
            message = "任务已创建，准备秒传",
        )
        store.upsertJob(job)
        spawnJob(job.id, store)
        return job
    }

    /** 重试失败任务（重新创建一次同参数任务或接着恢复）。 */
    suspend fun retryJob(jobId: String): GuangyaMultiTransferJob {
        val old = store.current.jobs.firstOrNull { it.id == jobId }
            ?: throw ApiException("任务记录不存在")
        if (old.isActive) return old
        val st = store.current
        val profile = profileLoader()
        val currentUid = profile.rawUid.ifBlank { profile.stableUid }
        if (!st.isEnabledFor(currentUid)) throw ApiException("请先验证并开启当前账号的多号秒传")
        if (st.targets.none { it.id == old.targetId }) throw ApiException("原接收小号已删除，请重新发起")

        val reset = old.copy(
            status = GuangyaMultiTransferJob.STATUS_QUEUED,
            phase = GuangyaMultiTransferJob.PHASE_DIRECT,
            preAuditBatches = emptyList(),
            uploadTaskId = "",
            totalCount = old.fileIds.size,
            passedCount = 0,
            rejectedCount = 0,
            pendingCount = 0,
            successCount = 0,
            skippedCount = 0,
            workTotalCount = old.fileIds.size,
            processedCount = 0,
            currentPath = "",
            errorCode = null,
            message = "正在重试秒传…",
            updatedAtSec = System.currentTimeMillis() / 1000L,
        )
        store.upsertJob(reset)
        spawnJob(reset.id, store)
        return reset
    }

    /** 应用启动或进入多号秒传页时调用：续跑未完成任务，并自动修复上次中断残留的待恢复文件名。 */
    fun resumePendingJobs() {
        val activeStore = store
        val st = activeStore.current
        if (st.configured && st.enabled) {
            st.jobs.filter { it.isActive }.forEach { job ->
                spawnJob(job.id, activeStore)
            }
        }
        val activeJobIds = st.jobs.filter { it.isActive }.map { it.id }.toSet()
        val orphanedJobIds = st.nameRestores
            .filter { row ->
                row.status == GuangyaPendingNameRestore.STATUS_RELEASED ||
                    row.status == GuangyaPendingNameRestore.STATUS_RESTORE_FAILED ||
                    (row.status == GuangyaPendingNameRestore.STATUS_ACTIVE && row.jobId !in runningJobIds && row.jobId !in activeJobIds)
            }
            .map { it.jobId }
            .distinct()
            .filterNot { it in runningJobIds }
        if (orphanedJobIds.isNotEmpty()) {
            scope.launch {
                orphanedJobIds.forEach { jid ->
                    runCatching { releaseAndRestoreNames(activeStore, jid) }
                }
            }
        }
    }

    /** 手动触发恢复所有待恢复/恢复失败的源文件名。 */
    suspend fun restoreAllPendingNamesNow(): Pair<Int, Int> {
        val activeStore = store
        val jobIds = activeStore.current.nameRestores
            .filter {
                it.status == GuangyaPendingNameRestore.STATUS_RELEASED ||
                    it.status == GuangyaPendingNameRestore.STATUS_RESTORE_FAILED
            }
            .map { it.jobId }
            .distinct()
        var restoredTotal = 0
        var failedTotal = 0
        for (jid in jobIds) {
            val (r, _, f) = releaseAndRestoreNames(activeStore, jid)
            restoredTotal += r
            failedTotal += f
        }
        return restoredTotal to failedTotal
    }

    private fun spawnJob(jobId: String, targetStore: GuangyaMultiTransferStore) {
        if (!runningJobIds.add(jobId)) return
        scope.launch {
            try {
                executeJob(targetStore, jobId)
            } finally {
                runningJobIds.remove(jobId)
            }
        }
    }

    internal suspend fun executeJob(targetStore: GuangyaMultiTransferStore, jobId: String) {
        try {
            val job = targetStore.current.jobs.firstOrNull { it.id == jobId }
                ?: throw GuangyaDeveloperApiException("小号互传任务不存在")
            if (job.status == GuangyaMultiTransferJob.STATUS_SUCCESS ||
                job.status == GuangyaMultiTransferJob.STATUS_FAILED
            ) {
                return
            }
            val st = targetStore.current
            if (!st.configured) throw GuangyaDeveloperApiException("请先填写开发者 client_id 和 client_secret")
            val target = st.targets.firstOrNull { it.id == job.targetId }
                ?: throw GuangyaDeveloperApiException("小号接收 TOKEN 配置已不存在")

            // 断点续传：已有 uploadTaskId 直接查上传状态
            if (job.uploadTaskId.isNotBlank()) {
                pollUploadStatus(targetStore, st.clientId, st.clientSecret, job.id, job.uploadTaskId)
                return
            }
            // 断点续传：已有 preAuditBatches 直接查预审状态
            if (job.preAuditBatches.isNotEmpty()) {
                pollPreAuditAndUpload(targetStore, st.clientId, st.clientSecret, job.id, target.tokenId)
                return
            }

            targetStore.mutateJob(job.id) {
                it.copy(
                    status = GuangyaMultiTransferJob.STATUS_DIRECT,
                    phase = GuangyaMultiTransferJob.PHASE_DIRECT,
                    workTotalCount = it.totalCount,
                    processedCount = 0,
                    currentPath = "",
                    errorCode = null,
                    message = "正在尝试直接秒传",
                )
            }

            try {
                submitAndPollUpload(targetStore, st.clientId, st.clientSecret, job.id, target.tokenId)
            } catch (err: GuangyaDeveloperApiException) {
                when (err.apiCode) {
                    GuangyaDeveloperClient.CODE_ALREADY_TRANSFERRED -> {
                        targetStore.mutateJob(job.id) {
                            it.copy(
                                status = GuangyaMultiTransferJob.STATUS_SUCCESS,
                                phase = GuangyaMultiTransferJob.PHASE_COMPLETED,
                                skippedCount = it.totalCount,
                                workTotalCount = it.totalCount,
                                processedCount = it.totalCount,
                                currentPath = "",
                                errorCode = null,
                                message = "这些文件此前已传给该小号，无需重复传输",
                            )
                        }
                    }
                    GuangyaDeveloperClient.CODE_NEEDS_PRE_AUDIT -> {
                        runPreAuditThenUpload(targetStore, st, job.id, target.tokenId)
                    }
                    else -> throw err
                }
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            val code = (err as? GuangyaDeveloperApiException)?.apiCode
            val msg = err.message?.takeIf { it.isNotBlank() } ?: "小号秒传失败"
            targetStore.mutateJob(jobId) {
                it.copy(
                    status = GuangyaMultiTransferJob.STATUS_FAILED,
                    phase = GuangyaMultiTransferJob.PHASE_FAILED,
                    currentPath = "",
                    errorCode = code,
                    message = msg,
                )
            }
        } finally {
            // 无论成功、失败还是取消，均尝试恢复本任务临时改名的源文件
            withContext(NonCancellable) {
                val hasRestores = targetStore.current.nameRestores.any {
                    it.jobId == jobId && it.status != GuangyaPendingNameRestore.STATUS_COMPLETED
                }
                if (hasRestores) {
                    runCatching { releaseAndRestoreNames(targetStore, jobId) }
                        .onSuccess { (restored, _, failed) ->
                            when {
                                failed > 0 -> targetStore.mutateJob(jobId) {
                                    it.copy(message = "${it.message.ifBlank { "小号互传已结束" }}；$failed 个源文件名恢复失败，请手动重试恢复")
                                }
                                restored > 0 -> targetStore.mutateJob(jobId) {
                                    it.copy(message = "${it.message.ifBlank { "小号互传已结束" }}，已恢复 $restored 个源文件名")
                                }
                            }
                        }
                        .onFailure { err ->
                            targetStore.mutateJob(jobId) {
                                it.copy(message = "${it.message.ifBlank { "小号互传已结束" }}；恢复源文件名失败：${err.message}")
                            }
                        }
                }
            }
        }
    }

    private suspend fun submitAndPollUpload(
        targetStore: GuangyaMultiTransferStore,
        clientId: String,
        clientSecret: String,
        jobId: String,
        targetToken: String,
    ): GuangyaMultiTransferJob {
        val job = targetStore.mutateJob(jobId) {
            it.copy(
                status = GuangyaMultiTransferJob.STATUS_COPYING,
                phase = GuangyaMultiTransferJob.PHASE_UPLOAD,
                workTotalCount = it.totalCount,
                processedCount = 0,
                currentPath = "",
                message = "正在提交小号秒传",
            )
        } ?: throw GuangyaDeveloperApiException("小号互传任务不存在")
        val taskId = developerClient.submitUploadByFileIds(
            clientId = clientId,
            clientSecret = clientSecret,
            tokenId = targetToken,
            fileIds = job.fileIds,
        )
        return pollUploadStatus(targetStore, clientId, clientSecret, jobId, taskId)
    }

    private suspend fun pollUploadStatus(
        targetStore: GuangyaMultiTransferStore,
        clientId: String,
        clientSecret: String,
        jobId: String,
        taskId: String,
    ): GuangyaMultiTransferJob {
        targetStore.mutateJob(jobId) {
            it.copy(
                status = GuangyaMultiTransferJob.STATUS_RUNNING,
                phase = GuangyaMultiTransferJob.PHASE_UPLOAD,
                uploadTaskId = taskId,
                workTotalCount = it.totalCount,
                processedCount = (it.successCount + it.skippedCount).coerceAtMost(it.totalCount),
                currentPath = "",
                message = "小号正在接收文件",
            )
        }
        repeat(MAX_UPLOAD_POLLS) {
            val st = developerClient.queryUploadStatus(clientId, clientSecret, taskId)
            val reportedSuccess = st.successCount ?: 0
            val completed = st.status == "success" || (st.status == "failed" && reportedSuccess > 0)
            val updated = targetStore.mutateJob(jobId) { cur ->
                val nextTotal = maxOf(cur.totalCount, st.totalCount ?: 0)
                val nextSuccess = st.successCount ?: cur.successCount
                val nextSkipped = st.skippedCount ?: cur.skippedCount
                val doneMsg = when {
                    completed && cur.rejectedCount > 0 ->
                        "已秒传 ${maxOf(nextSuccess, cur.passedCount)} 个，${cur.rejectedCount} 个未通过预审"
                    completed -> "文件已秒传到小号授权目录"
                    else -> "小号正在接收文件"
                }
                cur.copy(
                    status = if (completed) GuangyaMultiTransferJob.STATUS_SUCCESS else GuangyaMultiTransferJob.STATUS_RUNNING,
                    phase = if (completed) GuangyaMultiTransferJob.PHASE_COMPLETED else GuangyaMultiTransferJob.PHASE_UPLOAD,
                    totalCount = nextTotal,
                    successCount = nextSuccess,
                    skippedCount = nextSkipped,
                    workTotalCount = nextTotal,
                    processedCount = if (completed) nextTotal else (nextSuccess + nextSkipped).coerceAtMost(nextTotal),
                    currentPath = "",
                    errorCode = null,
                    message = doneMsg,
                )
            } ?: throw GuangyaDeveloperApiException("小号互传任务不存在")

            if (completed) return updated
            if (st.status == "failed") {
                throw GuangyaDeveloperApiException(st.message.ifBlank { "小号秒传任务失败" })
            }
            delay(UPLOAD_POLL_INTERVAL_MS)
        }
        throw GuangyaDeveloperApiException("小号秒传任务长时间未完成，请稍后在任务记录中重试")
    }

    private suspend fun runPreAuditThenUpload(
        targetStore: GuangyaMultiTransferStore,
        config: GuangyaMultiTransferState,
        jobId: String,
        targetToken: String,
    ): GuangyaMultiTransferJob {
        val job = targetStore.current.jobs.firstOrNull { it.id == jobId }
            ?: throw GuangyaDeveloperApiException("小号互传任务不存在")

        val expandedFiles = expandSelectionToFiles(job.fileIds, job.fileNames)
        if (expandedFiles.isEmpty()) {
            throw GuangyaDeveloperApiException("所选内容中没有可预审的文件")
        }

        // 若用户显式开启了「预审期间临时改名并自动恢复」，先落盘原名再改名
        if (config.obfuscatePreAuditNames) {
            obfuscateFilesForPreAudit(targetStore, jobId, expandedFiles)
        }

        val total = expandedFiles.size
        targetStore.mutateJob(jobId) {
            it.copy(
                status = GuangyaMultiTransferJob.STATUS_AUDITING,
                phase = GuangyaMultiTransferJob.PHASE_PRE_UPLOAD,
                totalCount = total,
                passedCount = 0,
                rejectedCount = 0,
                pendingCount = total,
                workTotalCount = total,
                processedCount = 0,
                currentPath = expandedFiles.first().second,
                message = "正在按原文件分批提交预审",
            )
        }

        val batches = mutableListOf<GuangyaPreAuditBatch>()
        val chunks = expandedFiles.chunked(GuangyaDeveloperClient.PRE_AUDIT_BATCH_SIZE)
        var submitted = 0
        for (chunk in chunks) {
            val ids = chunk.map { it.first.id }
            val batch = try {
                val tid = developerClient.submitPreUpload(config.clientId, config.clientSecret, targetToken, ids)
                GuangyaPreAuditBatch(taskId = tid, fileCount = ids.size)
            } catch (err: CancellationException) {
                throw err
            } catch (_: Exception) {
                GuangyaPreAuditBatch(
                    taskId = "",
                    fileCount = ids.size,
                    rejectedCount = ids.size,
                    done = true,
                    failed = true,
                )
            }
            batches += batch
            submitted += ids.size
            val nextPath = expandedFiles.getOrNull(submitted.coerceAtMost(total - 1))?.second.orEmpty()
            targetStore.mutateJob(jobId) {
                it.copy(
                    preAuditBatches = batches.toList(),
                    processedCount = submitted.coerceAtMost(total),
                    currentPath = nextPath,
                    message = "已提交预审 $submitted/$total",
                )
            }
        }
        return pollPreAuditAndUpload(targetStore, config.clientId, config.clientSecret, jobId, targetToken)
    }

    private suspend fun pollPreAuditAndUpload(
        targetStore: GuangyaMultiTransferStore,
        clientId: String,
        clientSecret: String,
        jobId: String,
        targetToken: String,
    ): GuangyaMultiTransferJob {
        val currentJob = targetStore.current.jobs.firstOrNull { it.id == jobId }
            ?: throw GuangyaDeveloperApiException("小号互传任务不存在")
        val batches = currentJob.preAuditBatches.toMutableList()
        if (batches.isEmpty()) {
            throw GuangyaDeveloperApiException("缺少预审批次信息")
        }

        repeat(MAX_PRE_AUDIT_POLLS) {
            for (i in batches.indices) {
                val b = batches[i]
                if (b.done || b.taskId.isBlank()) continue
                batches[i] = try {
                    val st = developerClient.queryPreUploadStatus(clientId, clientSecret, b.taskId)
                    val passed = (st.passedCount ?: b.passedCount).coerceAtLeast(0)
                    val rejected = (st.rejectedCount ?: b.rejectedCount).coerceAtLeast(0)
                    val total = maxOf(b.fileCount, st.totalCount ?: 0, passed + rejected)
                    when (st.status) {
                        4 -> b.copy(
                            fileCount = total,
                            passedCount = passed,
                            rejectedCount = maxOf(rejected, total - passed),
                            done = true,
                            failed = true,
                        )
                        3 -> b.copy(
                            fileCount = total,
                            passedCount = passed,
                            rejectedCount = rejected,
                            done = true,
                        )
                        else -> b.copy(
                            fileCount = total,
                            passedCount = passed,
                            rejectedCount = rejected,
                        )
                    }
                } catch (err: CancellationException) {
                    throw err
                } catch (_: Exception) {
                    b.copy(
                        rejectedCount = maxOf(b.rejectedCount, b.fileCount - b.passedCount),
                        done = true,
                        failed = true,
                    )
                }
            }

            val summary = summarizePreAudit(batches)
            val suffix = if (summary.failedBatches > 0) "；${summary.failedBatches} 个预审批次失败，已跳过" else ""
            targetStore.mutateJob(jobId) {
                it.copy(
                    status = GuangyaMultiTransferJob.STATUS_AUDITING,
                    phase = GuangyaMultiTransferJob.PHASE_PRE_UPLOAD,
                    preAuditBatches = batches.toList(),
                    totalCount = summary.totalCount,
                    passedCount = summary.passedCount,
                    rejectedCount = summary.rejectedCount,
                    pendingCount = summary.pendingCount,
                    workTotalCount = summary.totalCount,
                    processedCount = (summary.passedCount + summary.rejectedCount).coerceAtMost(summary.totalCount),
                    currentPath = "",
                    message = "文件正在预审，通过后会自动秒传$suffix",
                )
            }

            if (summary.done) {
                if (summary.passedCount <= 0 && summary.rejectedCount > 0) {
                    throw GuangyaDeveloperApiException("预审未通过（${summary.rejectedCount} 个文件被拒绝）")
                }
                return try {
                    submitAndPollUpload(targetStore, clientId, clientSecret, jobId, targetToken)
                } catch (err: GuangyaDeveloperApiException) {
                    if (err.apiCode == GuangyaDeveloperClient.CODE_ALREADY_TRANSFERRED) {
                        targetStore.mutateJob(jobId) { cur ->
                            cur.copy(
                                status = GuangyaMultiTransferJob.STATUS_SUCCESS,
                                phase = GuangyaMultiTransferJob.PHASE_COMPLETED,
                                skippedCount = maxOf(cur.skippedCount, cur.passedCount),
                                workTotalCount = cur.totalCount,
                                processedCount = cur.totalCount,
                                currentPath = "",
                                errorCode = null,
                                message = if (cur.rejectedCount > 0) {
                                    "通过的 ${cur.passedCount} 个文件此前已传给该小号；${cur.rejectedCount} 个未通过预审"
                                } else {
                                    "通过的文件此前已传给该小号，无需重复传输"
                                },
                            )
                        } ?: throw err
                    } else {
                        throw err
                    }
                }
            }
            delay(PRE_AUDIT_POLL_INTERVAL_MS)
        }
        throw GuangyaDeveloperApiException("预审长时间未完成，请稍后在任务记录中查看")
    }

    private suspend fun expandSelectionToFiles(
        fileIds: List<String>,
        fileNames: List<String>,
    ): List<Pair<PanFile, String>> {
        val out = mutableListOf<Pair<PanFile, String>>()
        val visitedDirs = mutableSetOf<String>()
        suspend fun walkFolder(folderId: String, prefix: String) {
            if (!visitedDirs.add(folderId)) return
            val children = listFolderAll(folderId)
            for (child in children) {
                val rel = if (prefix.isBlank()) child.name else "$prefix/${child.name}"
                if (child.isFolder) {
                    walkFolder(child.id, rel)
                } else {
                    out += child to rel
                }
            }
        }
        fileIds.forEachIndexed { idx, id ->
            val info = runCatching { fileInfoLoader(id) }.getOrNull()
            val name = info?.name?.ifBlank { fileNames.getOrNull(idx).orEmpty() }
                ?: fileNames.getOrNull(idx).orEmpty().ifBlank { id }
            if (info != null && info.isFolder) {
                walkFolder(info.id, name)
            } else if (info != null) {
                out += info to name
            } else {
                // info 不可用时按单文件兜底
                out += PanFile(
                    id = id,
                    name = name,
                    isFolder = false,
                    size = 0L,
                    downloadSize = 0L,
                    modifiedAt = 0L,
                    createdAt = 0L,
                    isSystem = false,
                    parentId = "",
                    etag = "",
                    s3KeyFlag = "",
                    downloadUrl = "",
                    thumbnail = "",
                    directLink = 0,
                    liveSize = 0L,
                    liveLink = "",
                ) to name
            }
        }
        return out.distinctBy { it.first.id }
    }

    private suspend fun obfuscateFilesForPreAudit(
        targetStore: GuangyaMultiTransferStore,
        jobId: String,
        files: List<Pair<PanFile, String>>,
    ) {
        nameMutationLock.withLock {
            val total = files.size
            targetStore.mutateJob(jobId) {
                it.copy(
                    phase = GuangyaMultiTransferJob.PHASE_OBFUSCATING,
                    workTotalCount = total,
                    processedCount = 0,
                    message = "正在临时改名以提交预审 0/$total",
                )
            }
            files.forEachIndexed { idx, (file, relPath) ->
                val existingActive = targetStore.current.nameRestores.firstOrNull {
                    it.fileId == file.id && it.status == GuangyaPendingNameRestore.STATUS_ACTIVE
                }
                if (existingActive != null) {
                    // 已被并发任务改名，记录同一份 originalName 供本任务追踪
                    targetStore.recordNameRestore(
                        GuangyaPendingNameRestore(
                            jobId = jobId,
                            fileId = file.id,
                            originalName = existingActive.originalName,
                            temporaryName = existingActive.temporaryName,
                            status = GuangyaPendingNameRestore.STATUS_ACTIVE,
                        ),
                    )
                } else {
                    val tempName = buildTemporaryPreAuditName(file.name)
                    // 先持久化原名再改名，确保中途崩溃/杀进程仍可恢复
                    targetStore.recordNameRestore(
                        GuangyaPendingNameRestore(
                            jobId = jobId,
                            fileId = file.id,
                            originalName = file.name,
                            temporaryName = tempName,
                            status = GuangyaPendingNameRestore.STATUS_ACTIVE,
                        ),
                    )
                    try {
                        renameWithRetry(file.id, tempName)
                    } catch (err: CancellationException) {
                        throw err
                    } catch (err: Exception) {
                        // 改名失败则直接把该条记录标为 completed，避免后续误恢复
                        targetStore.recordNameRestore(
                            GuangyaPendingNameRestore(
                                jobId = jobId,
                                fileId = file.id,
                                originalName = file.name,
                                temporaryName = tempName,
                                status = GuangyaPendingNameRestore.STATUS_COMPLETED,
                                lastError = err.message.orEmpty(),
                            ),
                        )
                    }
                }
                targetStore.mutateJob(jobId) {
                    it.copy(
                        processedCount = idx + 1,
                        currentPath = relPath,
                        message = "正在临时改名以提交预审 ${idx + 1}/$total",
                    )
                }
            }
        }
    }

    internal suspend fun releaseAndRestoreNames(
        targetStore: GuangyaMultiTransferStore,
        jobId: String,
    ): Triple<Int, Int, Int> = nameMutationLock.withLock {
        val rows = targetStore.current.nameRestores.filter {
            it.jobId == jobId && it.status != GuangyaPendingNameRestore.STATUS_COMPLETED
        }
        if (rows.isEmpty()) return@withLock Triple(0, 0, 0)

        // 将本任务记录标为 released
        val nowSec = System.currentTimeMillis() / 1000L
        targetStore.update { st ->
            st.copy(
                nameRestores = st.nameRestores.map { row ->
                    if (row.jobId == jobId && row.status == GuangyaPendingNameRestore.STATUS_ACTIVE) {
                        row.copy(status = GuangyaPendingNameRestore.STATUS_RELEASED, updatedAtSec = nowSec)
                    } else row
                },
            )
        }

        val restorable = mutableListOf<GuangyaPendingNameRestore>()
        var deferred = 0
        for (row in rows) {
            val otherActive = targetStore.current.nameRestores.any {
                it.fileId == row.fileId && it.status == GuangyaPendingNameRestore.STATUS_ACTIVE
            }
            if (otherActive) deferred += 1 else restorable += row
        }

        val prevJob = targetStore.current.jobs.firstOrNull { it.id == jobId }
        val prevPhase = prevJob?.phase ?: GuangyaMultiTransferJob.PHASE_COMPLETED
        val prevMessage = prevJob?.message.orEmpty()
        val total = restorable.size + deferred

        if (prevJob != null) {
            targetStore.mutateJob(jobId) {
                it.copy(
                    phase = GuangyaMultiTransferJob.PHASE_RESTORING,
                    workTotalCount = total,
                    processedCount = deferred,
                    currentPath = restorable.firstOrNull()?.originalName.orEmpty(),
                    message = "正在恢复源文件名 $deferred/$total",
                )
            }
        }

        var restored = 0
        var failed = 0
        var doneCount = deferred
        for (row in restorable) {
            val outcome = runCatching {
                val curName = runCatching { fileInfoLoader(row.fileId)?.name }.getOrNull().orEmpty()
                if (curName != row.originalName) {
                    renameWithRetry(row.fileId, row.originalName)
                }
            }
            doneCount += 1
            val ts = System.currentTimeMillis() / 1000L
            if (outcome.isSuccess) {
                restored += 1
                targetStore.update { st ->
                    st.copy(
                        nameRestores = st.nameRestores.map { item ->
                            if (item.fileId == row.fileId && item.status != GuangyaPendingNameRestore.STATUS_ACTIVE) {
                                item.copy(
                                    status = GuangyaPendingNameRestore.STATUS_COMPLETED,
                                    lastError = "",
                                    updatedAtSec = ts,
                                )
                            } else item
                        },
                    )
                }
            } else {
                failed += 1
                val errText = outcome.exceptionOrNull()?.message.orEmpty().take(300)
                targetStore.update { st ->
                    st.copy(
                        nameRestores = st.nameRestores.map { item ->
                            if (item.fileId == row.fileId && item.status != GuangyaPendingNameRestore.STATUS_ACTIVE) {
                                item.copy(
                                    status = GuangyaPendingNameRestore.STATUS_RESTORE_FAILED,
                                    lastError = errText,
                                    updatedAtSec = ts,
                                )
                            } else item
                        },
                    )
                }
            }
            if (prevJob != null) {
                targetStore.mutateJob(jobId) {
                    it.copy(
                        processedCount = doneCount,
                        currentPath = row.originalName,
                        message = "正在恢复源文件名 $doneCount/$total",
                    )
                }
            }
        }

        if (prevJob != null) {
            targetStore.mutateJob(jobId) {
                it.copy(
                    phase = prevPhase,
                    processedCount = it.workTotalCount,
                    currentPath = "",
                    message = prevMessage,
                )
            }
        }
        Triple(restored, deferred, failed)
    }

    private suspend fun renameWithRetry(fileId: String, newName: String) {
        val backoffsMs = longArrayOf(400L, 800L, 1600L, 3000L)
        var lastError: Exception? = null
        for (attempt in 0 until RENAME_ATTEMPTS) {
            try {
                renameFile(fileId, newName)
                return
            } catch (err: CancellationException) {
                throw err
            } catch (err: Exception) {
                lastError = err
                if (attempt < RENAME_ATTEMPTS - 1) {
                    delay(backoffsMs[attempt.coerceAtMost(backoffsMs.lastIndex)])
                }
            }
        }
        throw ApiException("${lastError?.message ?: "重命名失败"}（文件名改写已重试 $RENAME_ATTEMPTS 次）")
    }

    companion object {
        private const val UPLOAD_POLL_INTERVAL_MS = 1_500L
        private const val PRE_AUDIT_POLL_INTERVAL_MS = 2_500L
        private const val MAX_UPLOAD_POLLS = 400
        private const val MAX_PRE_AUDIT_POLLS = 3_600
        private const val RENAME_ATTEMPTS = 4
        private val RANDOM = SecureRandom()

        fun buildTemporaryPreAuditName(originalName: String): String {
            val clean = originalName.trim()
            val dot = clean.lastIndexOf('.')
            val ext = if (dot > 0 && dot < clean.lastIndex) {
                val candidate = clean.substring(dot)
                if (candidate.length <= 16 && candidate.drop(1).all { it.isLetterOrDigit() }) {
                    candidate.lowercase(Locale.ROOT)
                } else ""
            } else ""
            val bytes = ByteArray(6)
            RANDOM.nextBytes(bytes)
            val token = bytes.joinToString("") { "%02x".format(it) }
            return "gy_tmp_${token}$ext"
        }

        fun summarizePreAudit(batches: List<GuangyaPreAuditBatch>): GuangyaPreAuditSummary {
            if (batches.isEmpty()) {
                return GuangyaPreAuditSummary(0, 0, 0, 0, 0, done = false)
            }
            var total = 0
            var passed = 0
            var rejected = 0
            var failedBatches = 0
            var allDone = true
            for (b in batches) {
                val p = b.passedCount.coerceAtLeast(0)
                val r = b.rejectedCount.coerceAtLeast(0)
                val t = maxOf(b.fileCount.coerceAtLeast(0), p + r)
                total += t
                passed += p
                rejected += r
                if (b.failed) failedBatches += 1
                if (!b.done) allDone = false
            }
            val pending = (total - passed - rejected).coerceAtLeast(0)
            return GuangyaPreAuditSummary(
                totalCount = total,
                passedCount = passed,
                rejectedCount = rejected,
                pendingCount = pending,
                failedBatches = failedBatches,
                done = allDone,
            )
        }
    }
}
