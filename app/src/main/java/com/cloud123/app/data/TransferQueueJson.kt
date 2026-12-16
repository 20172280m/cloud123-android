package com.cloud123.app.data

import org.json.JSONArray
import org.json.JSONObject

/** 恢复队列整组读取：坏条目或重复ID不丢弃，调用方保留原文并阻止保存覆盖。 */
internal object TransferQueueJson {
    fun rows(raw: String): List<JSONObject> {
        require(raw.toByteArray(Charsets.UTF_8).size <= 32 * 1024 * 1024) { "任务记录超过32MiB上限" }
        BackupValidation.depth(raw, 16)
        val rows = JSONArray(raw)
        require(rows.length() <= 10_000) { "任务记录超过10000项上限" }
        val ids = mutableSetOf<Long>()
        return (0 until rows.length()).map { index ->
            val row = rows.get(index) as? JSONObject ?: error("任务记录包含无效条目")
            require(ids.add(long(row, "id"))) { "任务记录含重复ID" }
            row
        }
    }
    fun long(row: JSONObject, key: String): Long {
        val value = row.get(key)
        require(value is Int || value is Long) { "任务记录整数无效：$key" }
        return (value as Number).toLong()
    }
}
