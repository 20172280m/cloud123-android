package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class OfflineFilter(val title: String, val clearTitle: String) {
    ACTIVE("正在下载", "清空进行中"), FAILED("下载失败", "清空已失败"), DONE("已完成", "清空已完成");

    companion object {
        fun of(task: OfflineTask) = when {
            task.success -> DONE
            task.active -> ACTIVE
            else -> FAILED
        }
    }
}

internal data class OfflineQuota(val used: Long, val total: Long)

internal class OfflineOverview(rows: List<OfflineTask>) {
    val tasks = rows.distinctBy { it.id }
    private val grouped = tasks.groupBy { OfflineFilter.of(it) }
    fun items(filter: OfflineFilter?) = if (filter == null) tasks else grouped[filter].orEmpty()
}

/** Freeze the confirmed rows. New tasks, changed states and files are never part of a clear request. */
internal suspend fun clearOfflineRecords(
    confirmed: List<OfflineTask>, filter: OfflineFilter?, current: List<OfflineTask>,
    remove: suspend (List<String>) -> Unit,
): Int {
    val eligible = OfflineOverview(current).items(filter).associateBy { it.id }
    val ids = confirmed.mapNotNull { original ->
        val row = eligible[original.id] ?: return@mapNotNull null
        row.id.takeIf { it.isNotBlank() && row.createdAt == original.createdAt && OfflineFilter.of(row) == OfflineFilter.of(original) }
    }.distinct()
    var removed = 0
    for (batch in ids.chunked(50)) {
        currentCoroutineContext().ensureActive()
        try {
            remove(batch)
            removed += batch.size
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (removed == 0) throw failure
            throw ApiException("已清理 $removed 条，后续请求未完成，请刷新记录后重试")
        }
    }
    return removed
}
