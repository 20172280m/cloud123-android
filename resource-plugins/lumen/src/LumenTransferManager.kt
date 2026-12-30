package com.cloud123.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.core.LumenTransferMode
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** 单个 123 云盘转存目标目录。 */
data class LumenTransferTarget(
    val folderId: Long,
    val folderName: String,
)

/** 光影阁影片后台自动转存状态（按影片 id 追踪，离开详情页仍继续执行）。 */
sealed interface LumenTransferState {
    data object Idle : LumenTransferState
    data class Running(val stage: String, val folderName: String = "", val url: String = "") : LumenTransferState
    data class Succeeded(
        val count: Int,
        val folderName: String,
        val url: String,
        val folderCount: Int = 1,
    ) : LumenTransferState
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
        val completedFolderNames: List<String> = emptyList(),
        val remainingTargets: List<LumenTransferTarget> = emptyList(),
    ) : LumenTransferState
    data class Failed(
        val message: String,
        val url: String = "",
        val completedFolderNames: List<String> = emptyList(),
        val failedTargets: List<LumenTransferTarget> = emptyList(),
    ) : LumenTransferState
}

internal fun resolveLumenTargetLabel(id: String, name: String): String =
    name.trim().ifBlank { if (id == "0") "全部文件" else "目录 $id" }

internal fun formatLumenTargetNames(names: List<String>): String =
    names.filter { it.isNotBlank() }.distinct().joinToString("」「")

/** 根据已配置的 1~5 个槽位解析要转存的 123 目标目录列表并做空值与重复校验。 */
internal fun resolveLumenTransferTargets(
    slots: List<Pair<String, String>?>,
): List<LumenTransferTarget> {
    if (slots.isEmpty()) {
        throw IllegalStateException("请先选择保存目录")
    }
    val seenIds = linkedMapOf<Long, Int>()
    val result = ArrayList<LumenTransferTarget>(slots.size)
    slots.forEachIndexed { idx, slot ->
        if (slot == null || slot.first.isBlank()) {
            val label = if (slots.size == 2 && idx == 1) "第二个保存目录" else "保存目录 ${idx + 1}"
            throw IllegalStateException("多目录模式请先选择$label")
        }
        val fid = slot.first.toLongOrNull()?.takeIf { it >= 0 } ?: 0L
        val prevIdx = seenIds[fid]
        if (prevIdx != null) {
            throw IllegalStateException("目录 ${idx + 1} 不能与目录 ${prevIdx + 1} 相同，请更换不同目录")
        }
        seenIds[fid] = idx
        result += LumenTransferTarget(
            folderId = fid,
            folderName = resolveLumenTargetLabel(fid.toString(), slot.second),
        )
    }
    return result
}

/** 兼容旧双目录调用签名。 */
internal fun resolveLumenTransferTargets(
    mode: LumenTransferMode,
    primary: Pair<String, String>,
    secondary: Pair<String, String>?,
): List<LumenTransferTarget> = when (mode) {
    LumenTransferMode.SINGLE -> resolveLumenTransferTargets(listOf(primary))
    LumenTransferMode.DUAL -> resolveLumenTransferTargets(listOf(primary, secondary))
}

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

internal sealed interface LumenMultiTargetResult {
    data class AllCompleted(val completedFolderNames: List<String>) : LumenMultiTargetResult
    data class StillPending(
        val pendingTarget: LumenTransferTarget,
        val taskId: String,
        val beforeIds: Set<String>?,
        val saveStartedAtMs: Long,
        val completedFolderNames: List<String>,
        val remainingTargets: List<LumenTransferTarget>,
    ) : LumenMultiTargetResult
    data class Failed(
        val message: String,
        val completedFolderNames: List<String>,
        val remainingTargets: List<LumenTransferTarget>,
    ) : LumenMultiTargetResult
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
 * 顺序执行多目标目录转存（如双目录模式）：
 * - 因为 123 分享转存的 `savePending` 锁按 `(account, shareKey)` 去重，逐目录确认并及时清理 pending 锁后再保存下一目录，
 *   可同时避免重复拉取分享列表、避免锁冲突，并在某个目录失败或挂起时精准保留已成功目录，支持无重复断点续存。
 */
internal suspend fun executeLumenMultiTargetSave(
    targets: List<LumenTransferTarget>,
    alreadyCompletedNames: List<String> = emptyList(),
    totalTargetCount: Int = alreadyCompletedNames.size + targets.size,
    snapshotFolder: suspend (Long) -> Set<String>?,
    saveToFolder: suspend (LumenTransferTarget) -> String,
    awaitCompletion: suspend (
        target: LumenTransferTarget,
        taskId: String,
        beforeIds: Set<String>?,
        startedAtMs: Long,
        onEnterPending: () -> Unit,
    ) -> LumenSaveResolution,
    clearPendingLock: () -> Unit,
    onStage: (stage: String, target: LumenTransferTarget) -> Unit = { _, _ -> },
    onTargetPending: (
        target: LumenTransferTarget,
        taskId: String,
        beforeIds: Set<String>?,
        startedAtMs: Long,
        completedNames: List<String>,
        remainingTargets: List<LumenTransferTarget>,
    ) -> Unit = { _, _, _, _, _, _ -> },
    nowMs: () -> Long = { System.currentTimeMillis() },
): LumenMultiTargetResult {
    val completed = alreadyCompletedNames.toMutableList()
    for ((idx, target) in targets.withIndex()) {
        val remainingAfter = targets.drop(idx + 1)
        val stepNo = completed.size + 1
        val prefix = if (totalTargetCount > 1) "($stepNo/$totalTargetCount) " else ""
        onStage("正在后台转存 ${prefix}至「${target.folderName}」…", target)
        val beforeIds = runCatching { snapshotFolder(target.folderId) }.getOrNull()
        val startedAtMs = nowMs()
        val taskId = try {
            saveToFolder(target)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (p: SaveResultPending) {
            p.taskId
        } catch (err: Exception) {
            val rawMsg = err.message?.take(100) ?: "后台转存失败"
            val summary = if (completed.isNotEmpty()) {
                "「${formatLumenTargetNames(completed)}」已存，「${target.folderName}」失败：$rawMsg"
            } else {
                rawMsg
            }
            return LumenMultiTargetResult.Failed(
                message = summary,
                completedFolderNames = completed.toList(),
                remainingTargets = targets.drop(idx),
            )
        }

        if (taskId.isEmpty()) {
            clearPendingLock()
            completed += target.folderName
            continue
        }

        val resolution = try {
            awaitCompletion(target, taskId, beforeIds, startedAtMs) {
                onTargetPending(target, taskId, beforeIds, startedAtMs, completed.toList(), remainingAfter)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            val rawMsg = err.message?.take(100) ?: "后台转存失败"
            val summary = if (completed.isNotEmpty()) {
                "「${formatLumenTargetNames(completed)}」已存，「${target.folderName}」失败：$rawMsg"
            } else {
                rawMsg
            }
            return LumenMultiTargetResult.Failed(
                message = summary,
                completedFolderNames = completed.toList(),
                remainingTargets = targets.drop(idx),
            )
        }

        if (resolution == LumenSaveResolution.COMPLETED) {
            clearPendingLock()
            completed += target.folderName
        } else {
            return LumenMultiTargetResult.StillPending(
                pendingTarget = target,
                taskId = taskId,
                beforeIds = beforeIds,
                saveStartedAtMs = startedAtMs,
                completedFolderNames = completed.toList(),
                remainingTargets = remainingAfter,
            )
        }
    }
    return LumenMultiTargetResult.AllCompleted(completed.toList())
}

/**
 * 光影阁后台自动转存队列：
 * - 使用应用级协程作用域，点击转存后可直接返回继续浏览；
 * - 固定走 123 云盘后端（即使当前浏览在 115 / 光鸭账号下，只要 123 已登录也可直接后台转存）；
 * - 支持「单目录」与「双目录同时转存」两种模式，采用任务轮询 + 目标目录新增文件核验双通道并自动持续跟进 Pending。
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

    private suspend fun snapshotTargetFolder(folderId: Long): Set<String>? =
        runCatching {
            AppGraph.cloud123Files.list(
                parentId = folderId.toString(),
                page = 1,
                sortKey = SortKey.CREATED,
                ascending = false,
            ).files.map { it.id }.toSet()
        }.getOrNull()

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

    fun startTransfer(
        item: LumenItem,
        targetCountOverride: Int? = null,
    ) {
        val current = stateOf(item.id)
        if (current is LumenTransferState.Running) return
        if (current is LumenTransferState.Pending) {
            checkPending(item, current)
            return
        }

        val effectiveCount = (targetCountOverride ?: LumenCredentialStore.loadTargetFolderCount())
            .coerceIn(LumenCredentialStore.MIN_TARGET_FOLDER_COUNT, LumenCredentialStore.MAX_TARGET_FOLDER_COUNT)
        val configuredTargets = try {
            resolveLumenTransferTargets(LumenCredentialStore.loadTargetFolderSlots(effectiveCount))
        } catch (err: Exception) {
            val msg = err.message ?: "请先选择保存目录"
            emitToast(msg)
            return
        }

        // 若上次双目录转存已成功存完目录 1 仅目录 2 失败，且当前配置仍包含这些未完成目录，重试时只补存未完成目录
        val (targetsToRun, alreadyCompleted) = if (
            current is LumenTransferState.Failed &&
            current.failedTargets.isNotEmpty() &&
            current.completedFolderNames.isNotEmpty() &&
            current.failedTargets.all { ft -> configuredTargets.any { it.folderId == ft.folderId } }
        ) {
            current.failedTargets to current.completedFolderNames
        } else {
            configuredTargets to emptyList()
        }

        val displayTargets = formatLumenTargetNames((alreadyCompleted + targetsToRun.map { it.folderName }))
        val cachedUrl = when (current) {
            is LumenTransferState.Failed -> current.url
            is LumenTransferState.Succeeded -> current.url
            else -> ""
        }
        states[item.id] = LumenTransferState.Running(
            stage = if (cachedUrl.isBlank()) "正在获取转存链接…" else "正在加入 123 云盘…",
            folderName = displayTargets,
            url = cachedUrl,
        )
        launchItemJob(item.id) {
            var shareUrl = cachedUrl
            val account = AppGraph.verifiedNamespace(CloudProvider.CLOUD123) ?: AccountStorage.namespace
            try {
                if (shareUrl.isBlank()) {
                    val res = LumenApi.requestTransfer(item.id)
                    shareUrl = res.url
                }
                val ref = parseSharedLinkForProvider(shareUrl, CloudProvider.CLOUD123)
                    ?: throw IllegalStateException("站点返回的链接不是 123 云盘分享")
                val token = AppGraph.cloud123Auth.currentTokenOrNull()
                    ?: throw IllegalStateException("请先登录 123 云盘后再自动转存")
                states[item.id] = LumenTransferState.Running("正在读取分享内容…", displayTargets, shareUrl)
                val api = AppGraph.cloud123SharedLinks
                val list = api.listAll(ref, 0L)
                check(list.isNotEmpty()) { "分享内没有可转存的文件" }
                AppGraph.cloud123Auth.ensureCurrent(token)

                runTargetBatch(
                    item = item,
                    ref = ref,
                    shareUrl = shareUrl,
                    list = list,
                    account = account,
                    token = token,
                    targets = targetsToRun,
                    alreadyCompleted = alreadyCompleted,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                val msg = err.message?.take(100) ?: "后台转存失败"
                states[item.id] = LumenTransferState.Failed(
                    message = msg,
                    url = shareUrl,
                    completedFolderNames = alreadyCompleted,
                    failedTargets = targetsToRun,
                )
                emitToast("「${item.displayTitle}」：$msg")
            }
        }
    }

    private suspend fun runTargetBatch(
        item: LumenItem,
        ref: SharedLinkRef,
        shareUrl: String,
        list: List<SharedLinkFile>,
        account: String,
        token: String?,
        targets: List<LumenTransferTarget>,
        alreadyCompleted: List<String>,
    ) {
        val api = AppGraph.cloud123SharedLinks
        val result = executeLumenMultiTargetSave(
            targets = targets,
            alreadyCompletedNames = alreadyCompleted,
            snapshotFolder = { fid -> snapshotTargetFolder(fid) },
            saveToFolder = { target -> api.save(ref, list, target.folderId, account) },
            awaitCompletion = { target, taskId, beforeIds, startedAtMs, onEnterPending ->
                awaitLumenSaveCompletion(
                    taskId = taskId,
                    pollOnce = { id -> api.pollSaveOnce(id) },
                    verifyInTargetFolder = {
                        verifySavedInTargetFolder(target.folderId, list, beforeIds, startedAtMs)
                    },
                    onEnterPending = onEnterPending,
                )
            },
            clearPendingLock = { api.clearSavePending(ref.shareKey, account) },
            onStage = { stage, target ->
                states[item.id] = LumenTransferState.Running(stage, target.folderName, shareUrl)
            },
            onTargetPending = { target, taskId, beforeIds, startedAtMs, completedNames, remainingTargets ->
                states[item.id] = LumenTransferState.Pending(
                    taskId = taskId,
                    folderName = target.folderName,
                    url = shareUrl,
                    shareKey = ref.shareKey,
                    account = account,
                    folderId = target.folderId,
                    savedItems = list,
                    beforeIds = beforeIds,
                    saveStartedAtMs = startedAtMs,
                    completedFolderNames = completedNames,
                    remainingTargets = remainingTargets,
                )
            },
        )
        when (result) {
            is LumenMultiTargetResult.AllCompleted -> {
                if (token != null) AppGraph.cloud123Auth.ensureCurrent(token)
                val joined = formatLumenTargetNames(result.completedFolderNames)
                states[item.id] = LumenTransferState.Succeeded(
                    count = list.size,
                    folderName = joined,
                    url = shareUrl,
                    folderCount = result.completedFolderNames.size,
                )
                val suffix = if (result.completedFolderNames.size > 1) {
                    "已同时转存 ${list.size} 项至「$joined」"
                } else {
                    "已转存 ${list.size} 项到「$joined」"
                }
                emitToast("「${item.displayTitle}」$suffix")
            }
            is LumenMultiTargetResult.StillPending -> {
                states[item.id] = LumenTransferState.Pending(
                    taskId = result.taskId,
                    folderName = result.pendingTarget.folderName,
                    url = shareUrl,
                    shareKey = ref.shareKey,
                    account = account,
                    folderId = result.pendingTarget.folderId,
                    savedItems = list,
                    beforeIds = result.beforeIds,
                    saveStartedAtMs = result.saveStartedAtMs,
                    completedFolderNames = result.completedFolderNames,
                    remainingTargets = result.remainingTargets,
                )
                emitToast("「${item.displayTitle}」已提交后台转存，稍后可点查看进度")
            }
            is LumenMultiTargetResult.Failed -> {
                states[item.id] = LumenTransferState.Failed(
                    message = result.message,
                    url = shareUrl,
                    completedFolderNames = result.completedFolderNames,
                    failedTargets = result.remainingTargets,
                )
                emitToast("「${item.displayTitle}」：${result.message}")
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
                    val completedNow = pending.completedFolderNames + pending.folderName
                    if (pending.remainingTargets.isNotEmpty() && pending.savedItems.isNotEmpty()) {
                        val ref = parseSharedLinkForProvider(pending.url, CloudProvider.CLOUD123)
                        val token = AppGraph.cloud123Auth.currentTokenOrNull()
                        if (ref != null && token != null) {
                            runTargetBatch(
                                item = item,
                                ref = ref,
                                shareUrl = pending.url,
                                list = pending.savedItems,
                                account = pending.account,
                                token = token,
                                targets = pending.remainingTargets,
                                alreadyCompleted = completedNow,
                            )
                            return@launchItemJob
                        }
                    }
                    val count = pending.savedItems.size.coerceAtLeast(1)
                    val joined = formatLumenTargetNames(completedNow)
                    states[item.id] = LumenTransferState.Succeeded(
                        count = count,
                        folderName = joined,
                        url = pending.url,
                        folderCount = completedNow.size,
                    )
                    emitToast("「${item.displayTitle}」已转存到「$joined」")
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
                states[item.id] = LumenTransferState.Failed(
                    message = msg,
                    url = pending.url,
                    completedFolderNames = pending.completedFolderNames,
                    failedTargets = listOf(LumenTransferTarget(pending.folderId, pending.folderName)) + pending.remainingTargets,
                )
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
