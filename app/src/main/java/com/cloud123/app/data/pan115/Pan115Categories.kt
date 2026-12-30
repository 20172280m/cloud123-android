package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

/** 115 的查询参数、容量统计键与通用筛选值各自独立。 */
internal enum class Pan115Category(val filter: FileTypeFilter, val summaryKey: String, val type: String) {
    AUDIO(FileTypeFilter.AUDIO, "MUS", "3"),
    BOOK(FileTypeFilter.BOOK, "BOOK", "7"),
    DOCUMENT(FileTypeFilter.DOCUMENT, "DOC", "1"),
    IMAGE(FileTypeFilter.IMAGE, "PIC", "2"),
    VIDEO(FileTypeFilter.VIDEO, "AVI", "4"),
    SOFTWARE(FileTypeFilter.APPLICATION, "EXE", "6"),
    ARCHIVE(FileTypeFilter.ARCHIVE, "RAR", "5"),
    OTHER(FileTypeFilter.OTHER, "OTHER", "99");

    val title get() = if (this == SOFTWARE) "软件" else filter.label

    companion object {
        fun of(filter: FileTypeFilter?) = entries.firstOrNull { it.filter == filter }
        fun classify(row: JsonObject): Pan115Category {
            val name = Pan115Mappers.directString(row, "class").orEmpty().uppercase().removePrefix("JG_")
            if (name == "RAR_EXTRACT") return ARCHIVE
            return entries.firstOrNull { it.summaryKey == name } ?: OTHER
        }
    }
}

internal fun pan115Flag(row: JsonObject, vararg keys: String): Boolean =
    keys.firstNotNullOfOrNull { key -> (row[key] as? JsonPrimitive)?.contentOrNull } in setOf("1", "true")

internal enum class Pan115Mark(val url: String, val parameter: String) {
    PIN(Pan115Config.API_FILE_TOP, "top"), STAR(Pan115Config.API_FILE_STAR, "star");

    fun form(ids: List<String>, enabled: Boolean): List<Pair<String, String>> {
        require(ids.isNotEmpty() && ids.all { it.matches(Regex("[1-9][0-9]{0,19}")) }) { "无效的 115 文件编号" }
        return listOf("file_id" to ids.distinct().joinToString(","), parameter to if (enabled) "1" else "0")
    }
}

internal data class Pan115Usage(val bytes: Long, val count: Long?)
internal data class Pan115Summary(val byType: Map<Pan115Category, Pan115Usage>, val used: Long?, val total: Long?)

internal fun parsePan115Summary(reply: JsonObject): Pan115Summary {
    val root = reply["data"] as? JsonObject ?: reply
    val types = root["type_summury"] as? JsonObject ?: root["type_summary"] as? JsonObject
    val groups = Pan115Category.entries.mapNotNull { category ->
        val part = types?.get(category.summaryKey) as? JsonObject ?: return@mapNotNull null
        val size = Pan115Mappers.directLong(part, "size")?.takeIf { it >= 0 } ?: return@mapNotNull null
        category to Pan115Usage(size, Pan115Mappers.directLong(part, "count")?.takeIf { it >= 0 })
    }.toMap()
    if (groups.isEmpty()) throw ApiException("115 暂未返回分类统计")
    val space = root["rt_space_info"] as? JsonObject
    fun value(key: String) = (space?.get(key) as? JsonObject)?.let { Pan115Mappers.directLong(it, "size") }?.takeIf { it >= 0 }
    return Pan115Summary(groups, value("all_use"), value("all_total"))
}

internal fun pan115FilterQuery(filter: FileTypeFilter?, search: Boolean): Map<String,String> = buildMap {
    val group = Pan115Category.of(filter)
    if (group != null) {
        put("type", group.type)
        put("show_dir", "0")
        put("stdir", "0")
        if (!search) put("cur", "0")
    } else if (filter == FileTypeFilter.STARRED) {
        put("star", "1")
        put("show_dir", "1")
    } else if (filter == FileTypeFilter.FOLDER) {
        put("show_dir", "1")
        put("nf", "1")
    } else if (filter == FileTypeFilter.SUBTITLE) put("type", "16")
}

/** type=8 会返回文档。其他用全文件分页配合官方 class 字段，按原始页号推进。 */
internal suspend fun pan115ListPage(
    firstPage: Int, limit: Int, filter: FileTypeFilter?, fetch: suspend (Int) -> JsonObject,
): FilePage {
    require(limit > 0)
    var page = firstPage.coerceAtLeast(1)
    val startPage = page
    var previous: Pair<String, String>? = null
    while (true) {
        currentCoroutineContext().ensureActive()
        val offset = Math.multiplyExact(page - 1, limit)
        val response = fetch(offset)
        val rows = (response["data"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val count = Pan115Mappers.directLong(response, "count")
        val more = rows.isNotEmpty() && (count?.let { offset.toLong() + rows.size < it } ?: (rows.size == limit))
        val files = rows.mapNotNull { row ->
            val item = Pan115Mappers.toPanFile(row) ?: return@mapNotNull null
            when {
                filter == FileTypeFilter.STARRED -> item.takeIf { it.cloudStarred }
                filter == FileTypeFilter.FOLDER -> item.takeIf { it.isFolder }
                filter == FileTypeFilter.OTHER -> item.takeIf { !it.isFolder && Pan115Category.classify(row) == Pan115Category.OTHER }
                Pan115Category.of(filter) != null && item.isFolder -> null
                else -> item
            }
        }.distinctBy { it.id }
        if (!more || files.isNotEmpty()) return FilePage(files, more, if (more) page + 1 else 1)
        fun key(row: JsonObject) = (row["fid"] ?: row["cid"]).toString()
        val fingerprint = key(rows.first()) to key(rows.last())
        if (previous == fingerprint) throw ApiException("115 重复返回同一页，请稍后重试")
        if (page - startPage >= 2) {
            return FilePage(emptyList(), true, page + 1, filteredWindowEmpty = true)
        }
        previous = fingerprint
        page++
    }
}
