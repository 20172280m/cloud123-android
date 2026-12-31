package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.OfflineQuota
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

/** Preserve one-page reads for magnet tracking. The task center follows the server's actual page count. */
internal suspend fun read115Tasks(maxPages: Int = 1000, fetch: suspend (Int) -> JsonObject): List<OfflineTask> {
    val tasks = linkedMapOf<String, OfflineTask>()
    for (page in 1..maxPages) {
        currentCoroutineContext().ensureActive()
        val response = fetch(page)
        if ("state" in response && !pan115Flag(response, "state")) throw ApiException("115 未能获取云下载记录")
        val data = (response["data"] as? JsonObject)?.takeIf { "tasks" in it || "count" in it } ?: response
        val total = Pan115Mappers.directInt(data, "count")
        val pages = Pan115Mappers.directInt(data, "page_count")
        val rows = when (val raw = data["tasks"]) {
            is JsonArray -> raw
            null, JsonNull -> if (total == 0) JsonArray(emptyList()) else throw ApiException("115 未返回云下载记录列表")
            else -> throw ApiException("115 云下载记录格式异常")
        }
        if (rows.isEmpty() && page == 1 && (total ?: 0) == 0) return emptyList()
        val before = tasks.size
        for (row in rows) {
            val task = (row as? JsonObject)?.let(Pan115Mappers::toOfflineTask)
                ?.takeIf { it.id.isNotBlank() } ?: continue
            tasks.putIfAbsent(task.id, task)
        }
        if (before == tasks.size) throw ApiException("115 云下载分页未完整返回，请稍后刷新")
        if (tasks.size > 20_000) throw ApiException("115 云下载记录超过 20000 条")
        val more = if (pages != null) page < pages else total != null && tasks.size < total
        if (!more || page == maxPages && maxPages < 1000) return tasks.values.toList()
    }
    throw ApiException("115 云下载分页超过上限")
}
