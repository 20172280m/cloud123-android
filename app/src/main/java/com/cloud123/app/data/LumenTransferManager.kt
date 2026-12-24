package com.cloud123.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.LumenCredentialStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
    ) : LumenTransferState
    data class Failed(val message: String, val url: String = "") : LumenTransferState
}

internal fun resolveLumenTargetLabel(id: String, name: String): String =
    name.trim().ifBlank { if (id == "0") "全部文件" else "目录 $id" }

/**
 * 光影阁后台自动转存队列：
 * - 使用应用级协程作用域，点击转存后可直接返回继续浏览；
 * - 固定走 123 云盘后端（即使当前浏览在 115 / 光鸭账号下，只要 123 已登录也可直接后台转存）。
 */
object LumenTransferManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

    fun startTransfer(item: LumenItem) {
        val current = stateOf(item.id)
        if (current is LumenTransferState.Running) return
        if (current is LumenTransferState.Pending && current.taskId.isNotBlank() && current.taskId != "未知") {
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
        scope.launch {
            var shareUrl = cachedUrl
            try {
                if (shareUrl.isBlank()) {
                    val res = LumenApi.requestTransfer(item.id)
                    shareUrl = res.url
                }
                val ref = parseSharedLinkForProvider(shareUrl, CloudProvider.CLOUD123)
                    ?: throw IllegalStateException("站点返回的链接不是 123 云盘分享")
                val token = AppGraph.cloud123Auth.currentTokenOrNull()
                    ?: throw IllegalStateException("请先登录 123 云盘后再自动转存")
                states[item.id] = LumenTransferState.Running("正在读取分享内容…", folderName, shareUrl)
                val api = AppGraph.cloud123SharedLinks
                val account = AccountStorage.namespace
                val list = api.listAll(ref, 0L)
                check(list.isNotEmpty()) { "分享内没有可转存的文件" }
                AppGraph.cloud123Auth.ensureCurrent(token)
                states[item.id] = LumenTransferState.Running("正在后台转存到「$folderName」…", folderName, shareUrl)
                val taskId = api.save(ref, list, folderId, account)
                try {
                    api.awaitSave(taskId)
                    api.clearSavePending(ref.shareKey, account)
                } catch (p: SaveResultPending) {
                    states[item.id] = LumenTransferState.Pending(
                        taskId = p.taskId,
                        folderName = folderName,
                        url = shareUrl,
                        shareKey = ref.shareKey,
                        account = account,
                    )
                    emitToast("「${item.displayTitle}」已提交后台转存，稍后可点查看进度")
                    return@launch
                }
                AppGraph.cloud123Auth.ensureCurrent(token)
                states[item.id] = LumenTransferState.Succeeded(list.size, folderName, shareUrl)
                emitToast("「${item.displayTitle}」已转存 ${list.size} 项到「$folderName」")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (p: SaveResultPending) {
                states[item.id] = LumenTransferState.Pending(
                    taskId = p.taskId,
                    folderName = folderName,
                    url = shareUrl,
                    shareKey = parseSharedLinkForProvider(shareUrl, CloudProvider.CLOUD123)?.shareKey.orEmpty(),
                    account = AccountStorage.namespace,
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
        scope.launch {
            try {
                val api = AppGraph.cloud123SharedLinks
                api.awaitSave(pending.taskId)
                if (pending.shareKey.isNotBlank()) {
                    api.clearSavePending(pending.shareKey, pending.account)
                }
                states[item.id] = LumenTransferState.Succeeded(1, pending.folderName, pending.url)
                emitToast("「${item.displayTitle}」已转存到「${pending.folderName}」")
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
}
