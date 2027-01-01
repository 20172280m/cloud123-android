package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.OfflineQuota
import com.cloud123.app.data.OfflineApi.Companion.OfflineListPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

internal fun remove115RecordsForm(ids: List<String>): List<Pair<String, String>> = buildList {
    require(ids.isNotEmpty() && ids.none { it.isBlank() }) { "115 云下载记录编号无效" }
    add("flag" to "0") // task_del flag=0 keeps the saved files.
    ids.distinct().forEachIndexed { index, hash -> add("hash[$index]" to hash) }
}

internal fun read115Quota(response: JsonObject): OfflineQuota? {
    if ("state" in response && !pan115Flag(response, "state")) return null
    val data = response["data"] as? JsonObject ?: response
    val total = Pan115Mappers.directLong(data, "total") ?: return null
    if (total <= 0) return null
    // get_quota_info reports remaining downloads, independently of retained history.
    val used = Pan115Mappers.directLong(data, "used")
        ?: Pan115Mappers.directLong(data, "quota")?.takeIf { it in 0..total }?.let { total - it }
        ?: return null
    return if (used in 0..total) OfflineQuota(used, total) else null
}

internal suspend fun load115Page(primary: suspend () -> JsonObject, alternate: suspend () -> JsonObject): JsonObject =
    try {
        primary()
    } catch (error: ApiException) {
        if (error.code !in setOf(404, 405)) throw error
        currentCoroutineContext().ensureActive()
        alternate()
    }

internal const val PAN115_CENTER_PAGE_SIZE = 115

/** 一次调用只读一个服务端页，分类切换共用已取回的记录。 */
internal suspend fun read115CenterPage(
    page: Int, fetch: suspend (Map<String, String>) -> JsonObject,
): OfflineListPage {
    require(page in 1..1000) { "115 云下载分页超过上限" }
    val response = fetch(mapOf("page" to page.toString(), "page_size" to PAN115_CENTER_PAGE_SIZE.toString()))
    return parse115Page(response, page, PAN115_CENTER_PAGE_SIZE)
}

private suspend fun parse115Page(response: JsonObject, page: Int, requested: Int): OfflineListPage {
    if ("state" in response && !pan115Flag(response, "state")) throw ApiException("115 未能获取云下载记录")
    val data = (response["data"] as? JsonObject)?.takeIf { "tasks" in it || "count" in it } ?: response
    fun number(key: String) = Pan115Mappers.directInt(data, key) ?: Pan115Mappers.directInt(response, key)
    val total = number("count")?.takeIf { it >= 0 }?.toLong()
    val pages = number("page_count")?.takeIf { it > 0 }
    val actualPage = number("page")?.takeIf { it > 0 }
    if (actualPage != null && actualPage != page) throw ApiException("115 返回页码异常，请下拉刷新")
    val rows = when (val raw = data["tasks"]) {
        is JsonArray -> raw
        null, JsonNull -> if (total == 0L) JsonArray(emptyList()) else throw ApiException("115 未返回云下载记录列表")
        else -> throw ApiException("115 云下载记录格式异常")
    }
    if (rows.isEmpty()) {
        if ((page == 1 && (total ?: 0L) > 0) || (pages != null && page < pages)) {
            throw ApiException("115 云下载分页未完整返回，请稍后刷新")
        }
        return OfflineListPage(emptyList(), false, total)
    }
    val batch = withContext(Dispatchers.Default) {
        rows.mapNotNull { (it as? JsonObject)?.let(Pan115Mappers::toOfflineTask)?.takeIf { task -> task.id.isNotBlank() } }
            .distinctBy { it.id }
    }
    if (batch.isEmpty()) throw ApiException("115 未返回有效任务，请稍后刷新")
    val pageSize = number("page_row")?.takeIf { it > 0 } ?: if (page == 1) rows.size else requested
    val more = when {
        pages != null -> page < pages
        total != null -> (page - 1L) * pageSize + rows.size < total
        else -> rows.size >= requested
    }
    return OfflineListPage(batch, more, total)
}

/** 仅供明确需要完整记录的调用和磁力跟踪使用，云下载界面不走此循环。 */
internal suspend fun read115Tasks(maxPages: Int = 1000, fetch: suspend (Int) -> JsonObject): List<OfflineTask> {
    val tasks = linkedMapOf<String, OfflineTask>()
    for (page in 1..maxPages) {
        currentCoroutineContext().ensureActive()
        val batch = parse115Page(fetch(page), page, 100)
        val before = tasks.size
        for (task in batch.tasks) tasks.putIfAbsent(task.id, task)
        if (before == tasks.size && (page > 1 || batch.tasks.isNotEmpty())) {
            throw ApiException("115 云下载分页未完整返回，请稍后刷新")
        }
        if (tasks.size > 20_000) throw ApiException("115 云下载记录超过 20000 条")
        if (!batch.hasMore || page == maxPages && maxPages < 1000) return tasks.values.toList()
    }
    throw ApiException("115 云下载分页超过上限")
}
