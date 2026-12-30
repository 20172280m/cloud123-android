package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

class OfflineSubmitPending(cause: Throwable? = null) : Exception("提交结果尚未确认，请刷新离线任务列表核对；未自动重复提交", cause)

internal object OfflineBatchRules {
    const val MAX_LINKS = 100
    fun validUrl(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() }) return false
        if (trimmed.startsWith("magnet:", ignoreCase = true)) {
            val query = trimmed.substringAfter('?', "")
            return trimmed.contains('?') && query.isNotBlank()
        }
        return runCatching {
            val uri = URI(trimmed)
            when (uri.scheme?.lowercase()) {
                "http", "https" -> !uri.host.isNullOrBlank() && uri.rawUserInfo == null
                else -> false
            }
        }.getOrDefault(false)
    }
    fun links(text: String): List<String> = text.lineSequence().map(String::trim).filter(::validUrl).distinct().toList()
    fun limited(error: Throwable): Boolean = error is ApiException && error.code == 429 ||
        Regex("频繁|繁忙|限流|排队|too\\s*many|rate\\s*limit|throttl", RegexOption.IGNORE_CASE).containsMatchIn(error.message.orEmpty())
    fun exists(error: Throwable): Boolean = error is ApiException && (error.code == 5 || Regex("已存在|重复").containsMatchIn(error.message.orEmpty()))
    fun errorMessage(code: Int) = when (code) {
        1 -> "链接无法访问或不支持"; 2 -> "链接已失效"; 3 -> "资源解析失败，可能已失效或暂不支持"
        4 -> "链接格式错误"; 5 -> "已在离线任务里"; else -> "离线处理失败（错误码 $code）"
    }
}

/** 应用级批处理：切页不丢队列；停止仅在当前条目结束后生效，避免取消提交导致未知结果重发。 */
class OfflineBatchRunner internal constructor(
    private val resolve: suspend (String) -> OfflineApi.Resolved,
    private val submit: suspend (String, List<String>) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val submitToFolder: (suspend (String, List<String>, String) -> Unit)? = null,
    private val clearPending: (String) -> Boolean = { false },
) {
    constructor(api: CloudOfflineBackend) : this(api::resolve, api::submit, submitToFolder = api::submitToFolder, clearPending = api::clearPendingSubmit)
    enum class Phase { WAITING, RUNNING, RETRY_WAIT, OK, EXISTS, FAILED, UNKNOWN }
    data class Item(
        val url: String,
        val name: String = url.take(60),
        val phase: Phase = Phase.WAITING,
        val message: String = "等待处理",
        val resourceId: String = "",
    )
    data class State(val text: String = "", val items: List<Item> = emptyList(), val running: Boolean = false, val stopping: Boolean = false, val message: String = "")
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    fun setText(text: String) { if (!mutable.value.running) mutable.value = mutable.value.copy(text = text.take(512_000)) }
    fun acceptExternalLinks(links: List<String>): Boolean {
        val valid = links.map(String::trim).filter(OfflineBatchRules::validUrl).distinct()
        if (valid.isEmpty()) return false
        val state = mutable.value
        if (state.running) return false
        val merged = if (state.items.isNotEmpty() || state.text.isBlank()) {
            valid
        } else {
            (OfflineBatchRules.links(state.text) + valid).distinct()
        }
        mutable.value = state.copy(
            text = merged.joinToString("\n").take(512_000),
            items = emptyList(),
            message = "",
        )
        return true
    }
    fun start(retryFailed: Boolean = false, targetParentId: String? = null) {
        if (job?.isActive == true) return
        val state = mutable.value
        val links = OfflineBatchRules.links(state.text).take(OfflineBatchRules.MAX_LINKS)
        if (links.isEmpty()) { mutable.value = state.copy(message = "请粘贴至少一条 magnet: 或 http(s) 链接"); return }
        val items = if (state.items.map { it.url } != links) links.map { Item(it) } else state.items.map {
            if (retryFailed && it.phase == Phase.FAILED) it.copy(phase = Phase.WAITING) else it
        }
        if (items.none { it.phase == Phase.WAITING }) { mutable.value = state.copy(message = "没有待处理条目；结果未知的项目请先核对任务列表"); return }
        mutable.value = state.copy(items = items, running = true, stopping = false, message = "逐条解析提交；单批最多100条")
        val work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for (i in items.indices) {
                    if (mutable.value.stopping) break
                    if (mutable.value.items[i].phase != Phase.WAITING) continue
                    process(i, targetParentId)
                    if (mutable.value.stopping) break
                    pause(1000)
                }
            } finally {
                mutable.value = mutable.value.copy(running = false, stopping = false,
                    message = if (mutable.value.items.any { it.phase == Phase.WAITING }) "已停止，可继续剩余条目" else "本批处理结束；未确认项请刷新离线列表核对")
                job = null
            }
        }
        job = work
        work.start()
    }
    fun stop() { if (mutable.value.running) mutable.value = mutable.value.copy(stopping = true, message = "将在当前条目结束后停止") }

    /** Release only after the user has checked the task list; the next start is a separate action. */
    fun clearUnknown(url: String): Boolean {
        val state = mutable.value
        val index = state.items.indexOfFirst { it.url == url }
        val item = state.items.getOrNull(index) ?: return false
        if (state.running || item.phase != Phase.UNKNOWN || item.resourceId.isBlank()) return false
        val cleared = try { clearPending(item.resourceId) }
        catch (error: Exception) {
            mutable.value = state.copy(message = error.message ?: "解除重复提交保护失败")
            return false
        }
        if (!cleared) {
            mutable.value = state.copy(message = "未找到待核对提交记录，保护状态未改变")
            return false
        }
        mutable.value = state.copy(
            items = state.items.mapIndexed { i, row ->
                if (i == index) row.copy(phase = Phase.WAITING, message = "已解除保护；请核对云端后再决定是否继续提交") else row
            },
            message = "已解除保护；再次提交前请确认离线任务列表中不存在该资源",
        )
        return true
    }

    private fun update(
        index: Int, phase: Phase, message: String, name: String? = null, resourceId: String? = null,
    ) {
        mutable.value = mutable.value.copy(items = mutable.value.items.mapIndexed { i, item ->
            if (i == index) item.copy(phase = phase, message = message, name = name ?: item.name, resourceId = resourceId ?: item.resourceId)
            else item
        })
    }
    private suspend fun waitToRetry(millis: Long): Boolean {
        var left = millis
        while (left > 0 && !mutable.value.stopping) { pause(minOf(left, 100)); left -= 100 }
        return !mutable.value.stopping
    }
    private suspend fun process(index: Int, targetParentId: String?) {
        val url = mutable.value.items[index].url
        for (attempt in 0..3) {
            if (mutable.value.stopping) { update(index, Phase.WAITING, "已停止"); return }
            if (attempt > 0) {
                update(index, Phase.RETRY_WAIT, "等待重试（$attempt/3）")
                if (!waitToRetry(10_000)) { update(index, Phase.WAITING, "已停止"); return }
            }
            var submitting = false
            try {
                update(index, Phase.RUNNING, "解析中…")
                val resource = resolve(url)
                if (mutable.value.stopping) { update(index, Phase.WAITING, "已停止"); return }
                update(index, Phase.RUNNING, "提交中…", resource.name, resource.resourceId)
                submitting = true
                if (!targetParentId.isNullOrBlank() && submitToFolder != null) {
                    submitToFolder.invoke(resource.resourceId, resource.fileIds, targetParentId)
                } else submit(resource.resourceId, resource.fileIds)
                update(index, Phase.OK, "已创建")
                return
            } catch (cancel: CancellationException) {
                if (submitting) {
                    update(index, Phase.UNKNOWN, "提交已开始但任务结果未确认，请刷新离线列表核对；未自动重发")
                } else {
                    update(index, Phase.WAITING, "已停止，未提交")
                }
                throw cancel
            }
            catch (error: AuthExpiredException) { update(index, Phase.FAILED, error.message.orEmpty()); stop(); return }
            catch (error: Exception) {
                if (error is OfflineSubmitPending || submitting && error !is ApiException) {
                    update(index, Phase.UNKNOWN, "${error.message.orEmpty()}；提交结果未确认，请刷新列表核对，未自动重发")
                    return
                }
                if (OfflineBatchRules.exists(error)) { update(index, Phase.EXISTS, "已在离线任务列表里"); return }
                // 仅解析失败或明确限流拒绝可重试，提交阶段未知服务端结果绝不自动重发。
                val retry = !submitting || OfflineBatchRules.limited(error)
                update(index, Phase.FAILED, error.message ?: "处理失败")
                if (!retry || attempt == 3) return
                if (OfflineBatchRules.limited(error) && !waitToRetry(5000)) { update(index, Phase.WAITING, "已停止"); return }
            }
        }
    }
    suspend fun resetSession() {
        val running = job
        running?.cancel(); running?.join()
        job = null
        mutable.value = State()
    }
}
