package com.cloud123.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.DownloadManager
import android.content.Context
import android.os.ParcelFileDescriptor
import com.cloud123.app.AppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 只读接管系统旧队列。系统写完文件后仍须校验内容，移除完成记录不删除实体。 */
internal class LegacySystemDownloads(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val prefs = com.cloud123.app.core.AccountStorage.preferences(appContext, "cloud123_downloads")

    private val lastBytes = mutableMapOf<Long, Long>()
    private val lastSampleAt = mutableMapOf<Long, Long>()

    var storageError by mutableStateOf("")
        private set
    fun records(): List<DownloadRecord> {
        if (storageError.isNotBlank()) return emptyList()
        return try {
            val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
            TransferQueueJson.rows(raw).map { item ->
                val id = TransferQueueJson.long(item, "id").also { require(it > 0) }
                val size = TransferQueueJson.long(item, "size").also { require(it >= 0) }
                DownloadRecord(id, item.getString("fileId"), item.getString("name"), size, TransferQueueJson.long(item, "createdAt"))
            }
        } catch (error: Exception) {
            storageError = "旧系统下载记录读取失败，原记录已保留，未清理系统文件：${error.message}"
            emptyList()
        }
    }

    private data class Check(val record: DownloadRecord, val valid: Boolean)
    private val checks = mutableMapOf<Long, Check>()
    private val checking = mutableSetOf<Long>()

    /** 旧任务没有保存原始 etag。仅在用户选择校验时按 ID 核对当前云端版本，在 IO 线程流式读取。 */
    suspend fun verify(id: Long) {
        val row = records().singleOrNull { it.id == id } ?: return
        if (!checking.add(id)) return
        try {
            require(snapshots(strict = true).singleOrNull { it.id == id }?.legacyFinished == true) { "系统任务尚未写完" }
            val cloud = AppGraph.files.info(row.fileId)
            require(cloud != null && cloud.id == row.fileId && !cloud.trashed && !cloud.isFolder &&
                cloud.size == row.size && cloud.liveSize == 0L && Regex("[a-fA-F0-9]{32}").matches(cloud.etag)) {
                "无法取得相同大小的云端原文件和 MD5，旧下载未核验"
            }
            val valid = withContext(Dispatchers.IO) {
                val job = currentCoroutineContext()
                val descriptor = manager.openDownloadedFile(id) ?: error("系统文件已不可用")
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    DownloadProtocol.verifyLegacy(input, row.size, cloud.etag) { job.ensureActive() }
                }
            }
            if (records().singleOrNull { it.id == id } == row) checks[id] = Check(row, valid)
        } finally {
            checking.remove(id)
        }
    }

    /** 查系统任务并折算实时速度；已完成/失败的也保留在列表里。 */
    fun snapshots(strict: Boolean = false): List<DownloadSnapshot> {
        val rows = records()
        if (strict) check(storageError.isBlank()) { storageError }
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it.id }.toLongArray()
        val query = DownloadManager.Query().setFilterById(*ids)
        val snapshots = mutableListOf<DownloadSnapshot>()
        val result = runCatching {
            val cursor = manager.query(query) ?: error("系统下载状态查询失败")
            cursor.use {
                val idIndex = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val totalIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val bytesIndex = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val uriIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIndex)
                    val record = rows.firstOrNull { it.id == id } ?: continue
                    val total = cursor.getLong(totalIndex).takeIf { it > 0 } ?: record.size
                    val bytes = cursor.getLong(bytesIndex).coerceAtLeast(0)
                    val status = cursor.getInt(statusIndex)
                    val now = System.currentTimeMillis()
                    val previousBytes = lastBytes[id]
                    val previousAt = lastSampleAt[id]
                    val speed = if (status == DownloadManager.STATUS_RUNNING && previousBytes != null && previousAt != null) {
                        val seconds = (now - previousAt).coerceAtLeast(1) / 1000.0
                        ((bytes - previousBytes).coerceAtLeast(0) / seconds).toLong()
                    } else 0L
                    lastBytes[id] = bytes
                    lastSampleAt[id] = now
                    val finished = status == DownloadManager.STATUS_SUCCESSFUL
                    val lengthMismatch = finished && (record.size != bytes || record.size != total)
                    val checked = checks[id]?.takeIf { it.record == record }?.valid
                    val verifiedStatus = when {
                        !finished -> status
                        lengthMismatch || checked == false -> DownloadManager.STATUS_FAILED
                        checked == true -> DownloadManager.STATUS_SUCCESSFUL
                        else -> DownloadManager.STATUS_PAUSED
                    }
                    val label = when {
                        !finished -> ""
                        lengthMismatch -> "旧下载长度不符，请重新下载"
                        id in checking -> "正在校验旧下载"
                        checked == false -> "与云端 MD5 不符，请核对文件版本"
                        checked == true -> "已校验，与当前云端一致"
                        else -> "旧下载待核验"
                    }
                    snapshots += DownloadSnapshot(
                        id = id,
                        name = record.name,
                        totalBytes = total,
                        bytes = bytes,
                        status = verifiedStatus,
                        error = label,
                        legacyFinished = finished,
                        verifying = id in checking,
                        speed = speed,
                        localUri = cursor.getString(uriIndex).orEmpty(),
                    )
                }
            }
        }
        if (result.isFailure) {
            if (strict) throw IllegalStateException("系统下载状态未确认，未取消或删除文件", result.exceptionOrNull())
            return rows.map { DownloadSnapshot(it.id,it.name,it.size,0,DownloadManager.STATUS_PAUSED,0,"",error="系统下载状态未确认，请稍后刷新") }
        }
        // 只有查询完整成功后才移除系统已不存在的记录。
        val alive = snapshots.map { it.id }.toSet()
        val kept = rows.filter { it.id in alive }
        if (kept.size != rows.size) save(kept)
        return snapshots.sortedByDescending { it.id }
    }

    fun cancel(id: Long) {
        // 完成项的“移除记录”不得调用remove，否则系统会连用户文件一起删除。
        val task = snapshots(strict = true).firstOrNull { it.id == id }
        if (task != null && !task.legacyFinished && (task.running || task.paused)) manager.remove(id)
        checks.remove(id)
        save(records().filterNot { it.id == id })
        lastBytes.remove(id)
        lastSampleAt.remove(id)
    }

    fun resetSession() {
        // 系统 remove 会删实体文件，只取消未完成任务，已完成下载永不删除。
        val unfinished = snapshots(strict = true).filter { !it.legacyFinished && (it.running || it.paused) }.map { it.id }
        if (unfinished.isNotEmpty()) manager.remove(*unfinished.toLongArray())
        check(prefs.edit().remove(KEY_RECORDS).commit()) { "旧下载记录清理失败" }
        lastBytes.clear(); lastSampleAt.clear(); checks.clear()
    }

    fun clearFinished() {
        val finished = snapshots().filter { it.successful }.map { it.id }.toSet()
        // DownloadManager.remove() 会连同本地文件删除；清空历史只删应用记录。
        save(records().filterNot { it.id in finished })
        checks.keys.removeAll(finished)
    }

    private fun save(rows: List<DownloadRecord>) {
        val array = JSONArray()
        rows.forEach { row ->
            array.put(
                JSONObject()
                    .put("id", row.id)
                    .put("fileId", row.fileId)
                    .put("name", row.name)
                    .put("size", row.size)
                    .put("createdAt", row.createdAt)
            )
        }
        check(storageError.isBlank()) { storageError }
        check(prefs.edit().putString(KEY_RECORDS, array.toString()).commit()) { "旧系统下载记录保存失败" }
    }

    private companion object {
        const val KEY_RECORDS = "records"
    }
}
