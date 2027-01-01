package com.cloud123.app.ui.transfer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.data.OfflineApi.Companion.OfflineListPage
import com.cloud123.app.data.OfflineFilter
import com.cloud123.app.data.OfflineOverview
import com.cloud123.app.data.OfflineQuota
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.clearOfflineRecords
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 由 AccountDataGate 管理生命周期，两处云下载入口共用同一份账号内存快照。 */
internal class OfflineCenterViewModel(
    private val scope: CoroutineScope? = null,
    private val read: suspend (Int) -> OfflineListPage,
    private val remove: suspend (List<String>) -> Unit,
    private val readQuota: (suspend () -> OfflineQuota?)? = null,
    private val checkAccount: () -> Unit = {},
) : ViewModel() {
    private val jobs get() = scope ?: viewModelScope
    private var listing: Job? = null
    private var quotaJob: Job? = null
    private var loadedAt: Long? = null
    var overview by mutableStateOf<OfflineOverview?>(null)
        private set
    var quota by mutableStateOf<OfflineQuota?>(null)
        private set
    private var pages = emptyList<OfflineListPage>()
    private var nextPage = 1
    private var pageSize = 0
    var hasMore by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var moreError by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
    var error by mutableStateOf("")
        private set

    private suspend fun publish(batches: List<OfflineListPage>, next: Int = batches.size + 1) {
        fun buildOverview() = OfflineOverview(batches.flatMap { it.tasks })
        val snapshot = if (batches.sumOf { it.tasks.size } < 500) buildOverview() else withContext(Dispatchers.Default) { buildOverview() }
        currentCoroutineContext().ensureActive()
        checkAccount()
        pages = batches
        nextPage = next
        overview = snapshot
        hasMore = batches.lastOrNull()?.hasMore == true
        error = ""
        moreError = ""
        loadedAt = System.nanoTime()
    }

    fun loadMore() {
        if (!hasMore || busy || listing?.isActive == true) return
        val number = nextPage
        loadingMore = true
        moreError = ""
        listing = jobs.launch {
            try {
                checkAccount()
                val batch = read(number)
                val prefix = pages.take(number - 1)
                if (batch.tasks.isNotEmpty() && prefix.isNotEmpty()) {
                    val newIds = batch.tasks.mapTo(hashSetOf()) { it.id }
                    for (page in prefix) for (task in page.tasks) newIds.remove(task.id)
                    check(newIds.isNotEmpty()) { "115 返回了重复页，请下拉刷新" }
                }
                publish(prefix + batch)
            } catch (e: Exception) {
                moreError = e.userMessage("加载更多失败，请重试")
            } finally {
                if (currentCoroutineContext()[Job]?.isActive == true) loadingMore = false
            }
        }
    }

    fun refresh(force: Boolean = false, manual: Boolean = false, quotaNeeded: Boolean = true) {
        if (busy) return
        if (listing?.isActive == true) {
            if (!force || (manual && !loadingMore)) return
            listing?.cancel()
            loadingMore = false
        }
        val age = loadedAt?.let { System.nanoTime() - it }
        if (!force && error.isEmpty() && age != null && age < 10_000_000_000L) return
        refreshing = manual
        listing = jobs.launch {
            try {
                checkAccount()
                val head = read(1)
                if (!force && pages.size > 1) {
                    // 保持当前滚动位置。自动刷新只同步首页已有任务的进度，手动刷新才重排。
                    val updates = head.tasks.associateBy { it.id }
                    val first = pages.first()
                    val updated = first.tasks.map { old -> updates[old.id]?.takeIf { it.createdAt == old.createdAt } ?: old }
                    val previousError = moreError
                    publish(listOf(first.copy(tasks = updated)) + pages.drop(1), nextPage)
                    moreError = previousError
                } else {
                    publish(listOf(head))
                    pageSize = head.tasks.size
                }
            } catch (e: Exception) {
                error = e.userMessage("离线任务加载失败，请稍后重试")
            } finally {
                if (currentCoroutineContext()[Job]?.isActive == true) refreshing = false
            }
        }
        if (quotaNeeded && readQuota != null && quotaJob?.isActive != true) {
            quotaJob = jobs.launch {
                try {
                    checkAccount()
                    val result = readQuota()
                    currentCoroutineContext().ensureActive()
                    checkAccount()
                    if (result != null) quota = result
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive() // 配额独立更新，失败时保留原值。
                }
            }
        }
    }

    fun perform(message: String, reload: Boolean = true, block: suspend () -> String) {
        if (busy) return
        busy = true
        listing?.cancel()
        loadingMore = false
        refreshing = false
        notice = message
        jobs.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                currentCoroutineContext().ensureActive()
                checkAccount()
                notice = block()
            } catch (e: Exception) {
                notice = e.userMessage("操作失败，请稍后重试")
            } finally {
                busy = false
                if (reload && currentCoroutineContext()[Job]?.isActive == true) refresh(force = true)
            }
        }
    }

    fun clear(confirmed: List<OfflineTask>, filter: OfflineFilter?) {
        val before = overview ?: return
        if (busy || confirmed.isEmpty()) return
        perform("正在清理任务记录…", reload = false) {
            val hidden = confirmed.associateBy { it.id }
            val pending = OfflineOverview(before.tasks.filterNot { row ->
                val selected = hidden[row.id]
                selected != null && selected.createdAt == row.createdAt && OfflineFilter.of(selected) == OfflineFilter.of(row)
            })
            overview = pending
            loadedAt = null
            val removed = hashSetOf<String>()
            try {
                // 仍用实时列表核对 ID、创建时间和状态；只记已收到成功回执的批次。
                val verified = mutableListOf<OfflineTask>()
                val latest = pages.toMutableList()
                for ((index, batch) in pages.withIndex()) {
                    if (batch.tasks.none { it.id in hidden }) continue
                    if (verified.isNotEmpty()) delay(250)
                    currentCoroutineContext().ensureActive()
                    checkAccount()
                    val fresh = read(index + 1)
                    checkAccount()
                    verified += fresh.tasks
                    latest[index] = fresh
                }
                val count = try {
                    clearOfflineRecords(confirmed, filter, verified) { ids ->
                        checkAccount()
                        remove(ids)
                        removed.addAll(ids)
                    }
                } finally {
                    // 只提交已确认的结果，失败的批次和状态变化的任务仍然可见。
                    if (removed.isEmpty()) {
                        publish(latest, nextPage)
                    } else {
                        // 删除后后面的记录会前移。下次滑到底从第一个未满页续读，避免漏掉页边界。
                        val remaining = latest.flatMap { it.tasks }.filterNot { it.id in removed }.distinctBy { it.id }
                        val more = latest.last().hasMore
                        val size = pageSize.coerceAtLeast(1)
                        val chunks = remaining.chunked(size).ifEmpty { listOf(emptyList()) }
                        val rebuilt = chunks.mapIndexed { i, items -> OfflineListPage(items, i < chunks.lastIndex || more) }
                        publish(rebuilt, remaining.size / size + 1)
                    }
                }
                when {
                    count == 0 -> "任务状态已变化，没有可清理的记录"
                    count < confirmed.size -> "已清理 $count 条，跳过 ${confirmed.size - count} 条已变化的记录，云盘文件已保留"
                    else -> "已清理 $count 条任务记录，云盘文件已保留"
                }
            } finally {
                // 读取失败或切换账号时，旧账号只恢复自己的快照。
                if (overview === pending) overview = before
            }
        }
    }
}
