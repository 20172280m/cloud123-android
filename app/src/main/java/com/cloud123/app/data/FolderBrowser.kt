package com.cloud123.app.data

import com.cloud123.app.model.Crumb
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 目录选择器专用的宽容读取器。
 *
 * 普通文件页和整理执行仍使用 FileResponse 的严格校验；选择器只需要可靠地
 * 找到直属文件夹，因此会跳过单条不完整的普通文件，不把整页变成空白。
 */
internal object FolderBrowser {
    const val LIMIT = 100
    const val MAX_PAGES = 1000
    const val MAX_ENTRIES = 20_000

    data class Page(
        val folders: List<Crumb>,
        val hasMore: Boolean,
        val skipped: Int,
        val rowCount: Int,
        val firstId: Long?,
        val lastId: Long?,
    )

    fun parse(parentId: String, data: JsonObject): Page {
        val list = sequenceOf("InfoList", "infoList", "fileList")
            .mapNotNull { data[it] as? JsonArray }
            .firstOrNull()
        if (list == null) {
            // 明确的空列表允许选择当前目录；没有列表字段则不能猜测为空。
            val explicitEmpty = FileResponse.integer(data, "Total", "total") == 0L &&
                (FileResponse.integer(data, "Next", "next") == null || FileResponse.integer(data, "Next", "next") == -1L)
            check(explicitEmpty) { "未收到文件夹列表，请刷新重试" }
        }
        val rows = list ?: JsonArray(emptyList())
        require(rows.size <= 20_000) { "单页文件数量异常，请重试" }

        val folders = mutableListOf<Crumb>()
        var skipped = 0
        var firstId: Long? = null
        var lastId: Long? = null
        for (item in rows) {
            val row = item as? JsonObject
            if (row == null) {
                skipped++
                continue
            }
            val id = FileResponse.integer(row, "FileId", "FileID", "fileId", "fileID")
            if (firstId == null) firstId = id
            if (id != null) lastId = id
            val type = FileResponse.integer(row, "Type", "type")
            // Type=0 是普通文件；它不影响目录选择器显示文件夹。
            if (type == 0L) continue
            val parent = FileResponse.integer(row, "ParentFileId", "ParentFileID", "parentFileId", "parentFileID")
            val name = ((row["FileName"] ?: row["fileName"]) as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
            if (type != 1L || id == null || id <= 0L || parent?.toString() != parentId ||
                name.isNullOrBlank() || name.length > 4096 || name == "." || name == "..") {
                skipped++
                continue
            }
            val flag = ((row["Trashed"] ?: row["trashed"]) as? JsonPrimitive)
                ?.contentOrNull?.lowercase()
            if (flag == "1" || flag == "true") continue
            if (flag != "0" && flag != "false" &&
                parseDateTime(row.stringAny("TrashedAt", "TrashAt")) > 0L) continue
            folders += Crumb(id.toString(), name)
        }

        // Next 是页码提示；缺失时按填满一页继续，和 FileApi.list 保持同一口径。
        val next = FileResponse.integer(data, "Next", "next")
        require(next == null || next >= -1L) { "目录分页游标无效，请刷新重试" }
        if (rows.isEmpty()) require(next == null || next == -1L) { "目录列表为空但仍有后续页，请刷新重试" }
        val hasMore = when {
            rows.isEmpty() -> false
            next != null -> next >= 0L
            else -> rows.size >= LIMIT
        }
        return Page(folders, hasMore, skipped, rows.size, firstId, lastId)
    }
}
