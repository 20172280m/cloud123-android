package com.cloud123.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** 光影阁影片后台自动转存状态（按影片 id 追踪，离开详情页仍继续执行）。 */
sealed interface LumenTransferState {
    data object Idle : LumenTransferState
    data class Running(val stage: String, val folderName: String = "", val url: String = "") : LumenTransferState
    data class Succeeded(val count: Int, val folderName: String, val url: String) : LumenTransferState
    data class Pending(
        val taskId: String,
        val folderName: String,
        val url: String,
        val shareKey: String,
        val account: String,
        val folderId: Long = 0L,
        val savedItems: List<SharedLinkFile> = emptyList(),
        val beforeIds: Set<String>? = null,
        val saveStartedAtMs: Long = 0L,
    ) : LumenTransferState
    data class Failed(val message: String, val url: String = "") : LumenTransferState
}

internal fun resolveLumenTargetLabel(id: String, name: String): String =
    name.trim().ifBlank { if (id == "0") "全部文件" else "目录 $id" }

private val DEDUP_SUFFIX_REGEX = Regex("""^\s*(?:\(\d+\)|_\d+|-\d+)$""")

/** 允许 123 云盘自动重名去重后缀（如 `片名(1).mkv`、`片名 (1)`、`片名_1`）。 */
internal fun namesMatchWithDedup(expected: String, actual: String, isFolder: Boolean): Boolean {
    val exp = expected.trim()
    val act = actual.trim()
    if (exp.isEmpty() || act.isEmpty()) return false
    if (act.equals(exp, ignoreCase = true)) return true
    if (isFolder) {
        if (!act.startsWith(exp, ignoreCase = true)) return false
        return DEDUP_SUFFIX_REGEX.matches(act.substring(exp.length))
    }
    val dotIdx = exp.lastIndexOf('.')
    if (dotIdx <= 0 || dotIdx == exp.lastIndex) {
        if (!act.startsWith(exp, ignoreCase = true)) return false
        return DEDUP_SUFFIX_REGEX.matches(act.substring(exp.length))
    }
    val base = exp.substring(0, dotIdx)
    val ext = exp.substring(dotIdx)
    if (!act.endsWith(ext, ignoreCase = true)) return false
    val actBase = act.substring(0, act.length - ext.length)
    if (!actBase.startsWith(base, ignoreCase = true)) return false
    return DEDUP_SUFFIX_REGEX.matches(actBase.substring(base.length))
}

private fun fileContentMatches(expected: SharedLinkFile, actual: PanFile): Boolean {
    if (expected.etag.isNotBlank() && actual.etag.isNotBlank()) {
        return actual.etag.equals(expected.etag, ignoreCase = true)
    }
    return expected.size <= 0L || actual.size == expected.size
}

/**
 * 核对本次转存条目是否已落地到目标 123 目录：
 * - 优先只匹配「转存前快照不存在」的新增文件 ID，杜绝旧同名文件误判；
 * - 快照缺失时回退按 `createdAt >= saveStartedAtMs - 120s` 过滤。
 */
internal fun matchSavedItemsInFolder(
    expectedItems: List<SharedLinkFile>,
    folderFiles: List<PanFile>,
    beforeIds: Set<String>?,
    saveStartedAtMs: Long,
): List<PanFile>? {
    if (expectedItems.isEmpty() || folderFiles.isEmpty()) return null
    val candidates = if (beforeIds != null) {
        folderFiles.filter { it.id.isNotBlank() && it.id !in beforeIds }
    } else {
        folderFiles.filter { it.createdAt >= saveStartedAtMs - 120_000L }
    }
    if (candidates.isEmpty()) return null

    val usedIds = mutableSetOf<String>()
    val matched = ArrayList<PanFile>(expectedItems.size)
    for (expected in expectedItems) {
        val hit = candidates.firstOrNull { actual ->
            actual.id !in usedIds &&
                actual.isFolder == expected.isFolder &&
                namesMatchWithDedup(expected.name, actual.name, expected.isFolder) &&
                (expected.isFolder || fileContentMatches(expected, actual))
        } ?: return null
        usedIds += hit.id
        matched += hit
    }
    return matched
}

internal enum class LumenSaveResolution {
    COMPLETED,
    STILL_PENDING,
}

/**
 * 双通道确认 123 分享转存完成：
 * 1. 优先高频轮询 `/copy/save/get`（容忍并发限流/网络瞬时抖动）；
 * 2. 同步核验目标 123 目录是否已出现本次新增文件（文件夹还会二次抽检子项非空），解决 123 任务状态回传延迟或缺少 taskID 时一直卡「转存中」的问题；
 * 3. 若首阶段（约 12 秒）仍未结束，回调 `onEnterPending` 并在后台持续低频自动跟进，完成立即自动切换「已存」。
 */
internal suspend fun awaitLumenSaveCompletion(
    taskId: String,
    pollOnce: suspend (String) -> SharedLinkApi.SavePollResult,
    verifyInTargetFolder: suspend () -> Boolean,
    onEnterPending: () -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) },
    fastDelaysMs: List<Long> = listOf(200L, 300L, 450L, 650L, 900L, 1200L, 1500L, 1800L, 2000L, 2500L),
    backgroundDelaysMs: List<Long> = List(36) { idx -> if (idx < 6) 2500L else 5000L },
): LumenSaveResolution {
    val hasValidTaskId = taskId.isNotBlank() && taskId != "未知" && taskId != "0"

    suspend fun singleCheck(allowDirCheck: Boolean): LumenSaveResolution {
        var pollTransientError = false
        if (hasValidTaskId) {
            when (val res = pollOnce(taskId)) {
                SharedLinkApi.SavePollResult.Completed -> return LumenSaveResolution.COMPLETED
                is SharedLinkApi.SavePollResult.Failed -> throw IllegalStateException(res.reason)
                SharedLinkApi.SavePollResult.InProgress -> Unit
                is SharedLinkApi.SavePollResult.TransientError -> pollTransientError = true
            }
        }
        if (!hasValidTaskId || pollTransientError || allowDirCheck) {
            if (runCatching { verifyInTargetFolder() }.getOrDefault(false)) {
                return LumenSaveResolution.COMPLETED
            }
        }
        return LumenSaveResolution.STILL_PENDING
    }

    // 阶段 1：快速前台确认（约 11.5 秒）
    for ((idx, waitMs) in fastDelaysMs.withIndex()) {
        pause(waitMs)
        // 第 2 次起每 2 轮顺带核验目标目录，确保 123 状态接口延迟时也能秒级翻转「已存」
        val checkDir = idx >= 1 && (idx % 2 == 1)
        if (singleCheck(allowDirCheck = checkDir) == LumenSaveResolution.COMPLETED) {
            return LumenSaveResolution.COMPLETED
        }
    }

    // 阶段 2：转入 Pending 后继续后台自动跟进，绝不永久卡死在「转存中」
    onEnterPending()
    for ((idx, waitMs) in backgroundDelaysMs.withIndex()) {
        pause(waitMs)
        val checkDir = idx % 2 == 0
        if (singleCheck(allowDirCheck = checkDir) == LumenSaveResolution.COMPLETED) {
            return LumenSaveResolution.COMPLETED
        }
    }
    return LumenSaveResolution.STILL_PENDING
}

/**
 * 光影阁后台自动转存队列：
 * - 使用应用级协程作用域，点击转存后可直接返回继续浏览；
 * - 固定走 123 云盘后端（即使当前浏览在 115 / 光鸭账号下，只要 123 已登录也可直接后台转存）；
 * - 采用任务轮询 + 目标目录新增文件核验双通道，且对 Pending 任务自动持续跟进直至落地。
 */
object LumenTransferManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    val states = mutableStateMapOf<String, LumenTransferState>()

    var latestToast by mutableStateOf<Pair<Long, String>?>(null)
        private set

    fun stateOf(itemId: String): LumenTransferState = states[itemId] ?: LumenTransferState.Idle

    fun activeCount(): Int = states.values.count { it is LumenTransferState.Running }

    fun consumeToast(stamp: Long) {
        if (latestToast?.first == stamp) latestToast = null
    }

    private fun emitToast(message: String) {
        latestToast = System.nanoTime() to message
    }

    private suspend fun verifySavedInTargetFolder(
        folderId: Long,
        savedItems: List<SharedLinkFile>,
        beforeIds: Set<String>?,
        saveStartedAtMs: Long,
    ): Boolean {
        if (savedItems.isEmpty()) return false
        val folderFiles = AppGraph.cloud123Files.list(
            parentId = folderId.toString(),
            page = 1,
            sortKey = SortKey.CREATED,
            ascending = false,
        ).files
        val matched = matchSavedItemsInFolder(savedItems, folderFiles, beforeIds, saveStartedAtMs)
            ?: return false
        // 单文件/多文件不含文件夹：123 云盘服务端秒级克隆，新文件 ID 出现即代表转存完成。
        val folders = matched.filter { it.isFolder }
        if (folders.isEmpty()) return true
        // 包含文件夹时抽检子目录是否已有内容落地，避免空壳刚建完就被提前判成功。
        return folders.all { folder ->
            runCatching {
                AppGraph.cloud123Files.list(
                    parentId = folder.id,
                    page = 1,
                    sortKey = SortKey.CREATED,
                    ascending = false,
                ).files.isNotEmpty()
            }.getOrDefault(false)
        }
    }

    fun startTransfer(item: LumenItem) {
        val current = stateOf(item.id)
        if (current is LumenTransferState.Running) return
        if (current is LumenTransferState.Pending) {
            checkPending(item, current)
            return
        }
        val (rawFolderId, rawFolderName) = LumenCredentialStore.loadTargetFolder()
        val folderId = rawFolderId.toLongOrNull()?.takeIf { it >= 0 } ?: 0L
        val folderName = resolveLumenTargetLabel(folderId.toString(), rawFolderName)
        val cachedUrl = when (current) {
            is LumenTransferState.Failed -> current.url
            is LumenTransferState.Succeeded -> current.url
            else -> ""
        }
        states[item.id] = LumenTransferState.Running(
            stage = if (cachedUrl.isBlank()) "正在获取转存链接…" else "正在加入 123 云盘…",
            folderName = folderName,
            url = cachedUrl,
        )
        launchItemJob(item.id) {
            var shareUrl = cachedUrl
            var savedItems: List<SharedLinkFile> = emptyList()
            var beforeIds: Set<String>? = null
            var saveStartedAtMs = System.currentTimeMillis()
            var shareKey = ""
            val account = AppGraph.verifiedNamespace(CloudProvider.CLOUD123) ?: AccountStorage.namespace
            try {
                if (shareUrl.isBlank()) {
                    val res = LumenApi.requestTransfer(item.id)
                    shareUrl = res.url
                }
                val ref = parseSharedLinkForProvider(shareUrl, CloudProvider.CLOUD123)
                    ?: throw IllegalStateException("站点返回的链接不是 123 云盘分享")
                shareKey = ref.shareKey
                val token = AppGraph.cloud123Auth.currentTokenOrNull()
                    ?: throw IllegalStateException("请先登录 123 云盘后再自动转存")
                states[item.id] = LumenTransferState.Running("正在读取分享内容…", folderName, shareUrl)
                val api = AppGraph.cloud123SharedLinks
                // 与分享列表读取并行拍一份目标目录快照，不增加额外等待耗时。
                val (list, snapshotIds) = coroutineScope {
                    val shareDeferred = async { api.listAll(ref, 0L) }
                    val folderDeferred = async {
                        runCatching {
                            AppGraph.cloud123Files.list(
                                parentId = folderId.toString(),
                                page = 1,
                                sortKey = SortKey.CREATED,
                                ascending = false,
                            ).files.map { it.id }.toSet()
                        }.getOrNull()
                    }
                    shareDeferred.await() to folderDeferred.await()
                }
                savedItems = list
                beforeIds = snapshotIds
                check(list.isNotEmpty()) { "分享内没有可转存的文件" }
                AppGraph.cloud123Auth.ensureCurrent(token)
                states[item.id] = LumenTransferState.Running("正在后台转存到「$folderName」…", folderName, shareUrl)
                saveStartedAtMs = System.currentTimeMillis()
                val taskId = try {
                    api.save(ref, list, folderId, account)
                } catch (p: SaveResultPending) {
                    p.taskId
                }
                if (taskId.isEmpty()) {
                    api.clearSavePending(ref.shareKey, account)
                    AppGraph.cloud123Auth.ensureCurrent(token)
                    states[item.id] = LumenTransferState.Succeeded(list.size, folderName, shareUrl)
                    emitToast("「${item.displayTitle}」已转存 ${list.size} 项到「$folderName」")
                    return@launchItemJob
                }
                val resolution = awaitLumenSaveCompletion(
                    taskId = taskId,
                    pollOnce = { id -> api.pollSaveOnce(id) },
                    verifyInTargetFolder = {
                        verifySavedInTargetFolder(folderId, list, snapshotIds, saveStartedAtMs)
                    },
                    onEnterPending = {
                        states[item.id] = LumenTransferState.Pending(
                            taskId = taskId,
                            folderName = folderName,
                            url = shareUrl,
                            shareKey = ref.shareKey,
                            account = account,
                            folderId = folderId,
                            savedItems = list,
                            beforeIds = snapshotIds,
                            saveStartedAtMs = saveStartedAtMs,
                        )
                    },
                )
                if (resolution == LumenSaveResolution.COMPLETED) {
                    api.clearSavePending(ref.shareKey, account)
                    AppGraph.cloud123Auth.ensureCurrent(token)
                    states[item.id] = LumenTransferState.Succeeded(list.size, folderName, shareUrl)
                    emitToast("「${item.displayTitle}」已转存 ${list.size} 项到「$folderName」")
                } else {
                    emitToast("「${item.displayTitle}」已提交后台转存，稍后可点查看进度")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (p: SaveResultPending) {
                states[item.id] = LumenTransferState.Pending(
                    taskId = p.taskId,
                    folderName = folderName,
                    url = shareUrl,
                    shareKey = shareKey,
                    account = account,
                    folderId = folderId,
                    savedItems = savedItems,
                    beforeIds = beforeIds,
                    saveStartedAtMs = saveStartedAtMs,
                )
                emitToast("「${item.displayTitle}」转存已受理，结果待确认")
            } catch (err: Exception) {
                val msg = err.message?.take(100) ?: "后台转存失败"
                states[item.id] = LumenTransferState.Failed(msg, shareUrl)
                emitToast("「${item.displayTitle}」：$msg")
            }
        }
    }

    private fun checkPending(item: LumenItem, pending: LumenTransferState.Pending) {
        states[item.id] = LumenTransferState.Running("正在查询转存进度…", pending.folderName, pending.url)
        launchItemJob(item.id) {
            try {
                val api = AppGraph.cloud123SharedLinks
                val resolution = awaitLumenSaveCompletion(
                    taskId = pending.taskId,
                    pollOnce = { id -> api.pollSaveOnce(id) },
                    verifyInTargetFolder = {
                        verifySavedInTargetFolder(
                            pending.folderId,
                            pending.savedItems,
                            pending.beforeIds,
                            pending.saveStartedAtMs,
                        )
                    },
                    onEnterPending = { states[item.id] = pending },
                    fastDelaysMs = listOf(0L, 400L, 800L, 1200L),
                    backgroundDelaysMs = List(24) { 4000L },
                )
                if (resolution == LumenSaveResolution.COMPLETED) {
                    if (pending.shareKey.isNotBlank()) {
                        api.clearSavePending(pending.shareKey, pending.account)
                    }
                    val count = pending.savedItems.size.coerceAtLeast(1)
                    states[item.id] = LumenTransferState.Succeeded(count, pending.folderName, pending.url)
                    emitToast("「${item.displayTitle}」已转存到「${pending.folderName}」")
                } else {
                    states[item.id] = pending
                    emitToast("「${item.displayTitle}」仍在转存中，请稍后再查")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (p: SaveResultPending) {
                states[item.id] = pending.copy(taskId = p.taskId)
                emitToast("「${item.displayTitle}」仍在转存中，请稍后再查")
            } catch (err: Exception) {
                val msg = err.message?.take(100) ?: "查询转存进度失败"
                states[item.id] = LumenTransferState.Failed(msg, pending.url)
                emitToast("「${item.displayTitle}」：$msg")
            }
        }
    }

    private fun launchItemJob(itemId: String, block: suspend () -> Unit) {
        activeJobs.remove(itemId)?.cancel()
        var currentJob: Job? = null
        currentJob = scope.launch {
            try {
                block()
            } finally {
                if (currentJob != null) {
                    activeJobs.remove(itemId, currentJob)
                }
            }
        }
        activeJobs[itemId] = currentJob
    }
}
