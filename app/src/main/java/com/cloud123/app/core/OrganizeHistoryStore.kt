package com.cloud123.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 媒体整理的还原记录：请求前保存原/目标状态，按整理批次倒序保存。
 * 未确认成功的项目保留日志，还原时从云端实际状态核对，不猜测操作是否生效。
 * 还原时从最后一项往回改，先改集数文件、最后改文件夹，避免目录改名后子项找不到。
 */
object OrganizeHistoryStore {
    private const val PREFS = "cloud123_organize_records"
    private const val KEY_RECORDS = "records"
    private const val MAX_RECORDS = 30
    private const val MAX_ROWS = 2000

    data class Row(
        val fileId: String,
        val originalName: String,
        val targetName: String,
        val isFolder: Boolean,
        /** 归档移动前所在目录；空 = 只改名、未移动。 */
        val sourceParentId: String = "",
        /** 归档移动后所在目录；空 = 只改名、未移动。 */
        val targetParentId: String = "",
        /** 根目录起的原父目录名称链，原目录彻底删除时用于重建。 */
        val sourceChain: List<String> = emptyList(),
    )

    data class Record(
        val id: String,
        val folderId: String,
        val folderName: String,
        val title: String,
        val createdAt: Long,
        val rows: List<Row>,
        /** 海报墙：TMDB 海报；空串显示占位。 */
        val posterUrl: String = "",
        /** movie / tv；旧记录为空，按剧集/电影图标兜底。 */
        val mediaType: String = "",
        /** 最近一次整理时间；旧记录回退到 createdAt。 */
        val updatedAt: Long = createdAt,
    )

    fun load(context: Context, account: String = AccountStorage.namespace): List<Record> = runCatching { loadStrict(context, account) }.getOrDefault(emptyList())

    private fun loadStrict(context: Context, account: String): List<Record> {
        val raw = com.cloud123.app.core.AccountStorage.preferences(context, PREFS, account)
            .getString(KEY_RECORDS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        com.cloud123.app.data.BackupValidation.validate("cloud123_organize_records", "records", raw)
        return run {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val rowsArray = obj.optJSONArray("rows") ?: continue
                    val rows = buildList {
                        for (j in 0 until rowsArray.length()) {
                            val row = rowsArray.optJSONObject(j) ?: continue
                            val fileId = row.optString("fileId")
                            val originalName = row.optString("originalName")
                            val targetName = row.optString("targetName")
                            if (fileId.isBlank() || originalName.isBlank() || targetName.isBlank()) continue
                            add(
                                Row(
                                    fileId = fileId,
                                    originalName = originalName,
                                    targetName = targetName,
                                    isFolder = row.optBoolean("isFolder"),
                                    sourceParentId = row.optString("sourceParentId"),
                                    targetParentId = row.optString("targetParentId"),
                                    sourceChain = row.optJSONArray("sourceChain")?.let { a ->
                                        require(a.length() <= 32)
                                        (0 until a.length()).map { a.getString(it) }
                                    }.orEmpty(),
                                )
                            )
                        }
                    }
                    if (rows.isEmpty()) continue
                    val id = obj.optString("id")
                    if (id.isBlank()) continue
                    add(
                        Record(
                            id = id,
                            folderId = obj.optString("folderId"),
                            folderName = obj.optString("folderName"),
                            title = obj.optString("title"),
                            createdAt = obj.optLong("createdAt"),
                            rows = rows,
                            posterUrl = obj.optString("posterUrl"),
                            mediaType = obj.optString("mediaType"),
                            updatedAt = obj.optLong("updatedAt").takeIf { it > 0 }
                                ?: obj.optLong("createdAt"),
                        ),
                    )
                }
            }.sortedByDescending { it.createdAt }
        }
    }

    @Synchronized
    fun append(context: Context, record: Record, account: String = AccountStorage.namespace) {
        if (record.rows.isEmpty()) return
        require(record.rows.size <= MAX_ROWS) { "本批整理超过2000项，请分批执行" }
        val records = (listOf(record) + loadStrict(context, account).filter { it.id != record.id })
            .take(MAX_RECORDS)
        persist(context, records, account)
    }

    /** 还原销账：保留仍失败的行；全部还完的记录直接删除。 */
    @Synchronized
    fun replaceRows(context: Context, recordId: String, rows: List<Row>, account: String = AccountStorage.namespace) {
        require(rows.size <= MAX_ROWS) { "还原记录超过2000项，未截断保存" }
        val records = loadStrict(context, account).mapNotNull { record ->
            if (record.id != recordId) record
            else if (rows.isEmpty()) null
            else record.copy(rows = rows)
        }
        persist(context, records, account)
    }

    @Synchronized
    fun remove(context: Context, recordId: String, account: String = AccountStorage.namespace) {
        persist(context, loadStrict(context, account).filter { it.id != recordId }, account)
    }

    private fun persist(context: Context, records: List<Record>, account: String) {
        val prefs = com.cloud123.app.core.AccountStorage.preferences(context, PREFS, account)
        if (records.isEmpty()) {
            check(prefs.edit().remove(KEY_RECORDS).commit()) { "无法保存整理还原记录" }
            return
        }
        val array = JSONArray()
        records.forEach { record ->
            val obj = JSONObject()
                .put("id", record.id)
                .put("folderId", record.folderId)
                .put("folderName", record.folderName)
                .put("title", record.title)
                .put("createdAt", record.createdAt)
                .put("posterUrl", record.posterUrl)
                .put("mediaType", record.mediaType)
                .put("updatedAt", record.updatedAt)
            val rows = JSONArray()
            record.rows.take(MAX_ROWS).forEach { row ->
                rows.put(
                    JSONObject()
                        .put("fileId", row.fileId)
                        .put("originalName", row.originalName)
                        .put("targetName", row.targetName)
                        .put("isFolder", row.isFolder)
                        .put("sourceParentId", row.sourceParentId)
                        .put("targetParentId", row.targetParentId)
                        .put("sourceChain", JSONArray(row.sourceChain)),
                )
            }
            obj.put("rows", rows)
            array.put(obj)
        }
        check(prefs.edit().putString(KEY_RECORDS, array.toString()).commit()) { "无法保存整理还原记录" }
    }
}
