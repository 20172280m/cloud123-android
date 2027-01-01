package com.cloud123.app.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

// 只持久化经过校验的云端根文件 ID。临时直链、磁链原文、片名和网盘凭据不写入索引。
internal class MagnetReplayStore(private val file: File? = null) {
    private val roots = linkedMapOf<String, String>()
    private val pending = linkedMapOf<String, Pair<Long, MagnetTicket>>()
    private val ioLock = Mutex()
    private var loaded = file == null
    private val gates = Array(32) { Mutex() }
    fun gate(key: String) = gates[key.hashCode().and(Int.MAX_VALUE) % gates.size]

    suspend fun root(key: String): String? = ioLock.withLock {
        if (!loaded) {
            val index = requireNotNull(file)
            roots.putAll(withContext(Dispatchers.IO) { read(index) })
            loaded = true
        }
        roots[key]
    }

    suspend fun save(key: String, root: String?) = ioLock.withLock {
        clearPending(key)
        if (roots[key] == root) return@withLock
        roots.remove(key)
        if (root != null) roots[key] = root
        if (roots.size > LIMIT) roots.remove(roots.keys.first())
        val index = file ?: return@withLock
        withContext(Dispatchers.IO) {
            try {
                val data = JSONArray()
                roots.forEach { (k, id) -> data.put(JSONArray().put(k).put(id)) }
                val tmp = File(index.parentFile, index.name + ".tmp")
                tmp.writeText(data.toString())
                Files.move(tmp.toPath(), index.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: IOException) { /* 磁盘不可写时保留进程内索引。 */ }
        }
    }

    private fun read(index: File): Map<String, String> = runCatching {
        if (index.length() !in 1L..1_048_576L) return emptyMap()
        val data = JSONArray(index.readText())
        buildMap {
            for (i in (data.length() - LIMIT).coerceAtLeast(0) until data.length()) {
                val row = data.optJSONArray(i) ?: continue
                val key = row.optString(0)
                val id = row.optString(1)
                if (key.length == 64 && id.isNotBlank() && id != "0") put(key, id)
            }
        }
    }.getOrDefault(emptyMap())

    @Synchronized fun track(key: String, ticket: MagnetTicket) {
        val id = ticket.taskId.ifBlank { ticket.task?.id.orEmpty() }
        val fileId = ticket.fileId.ifBlank { ticket.task?.takeIf { it.success }?.fileId.orEmpty() }
        if (id.isBlank() && fileId.isBlank() || ticket.task?.status == 1) return
        pending[key] = System.nanoTime() to MagnetTicket(id, fileId)
        if (pending.size > LIMIT) pending.remove(pending.keys.first())
    }

    @Synchronized fun pending(key: String): MagnetTicket? {
        val (since, ticket) = pending[key] ?: return null
        if (System.nanoTime() - since < 15L * 60 * 1_000_000_000) return ticket
        pending.remove(key)
        return null
    }

    @Synchronized fun clearPending(key: String) { pending.remove(key) }

    companion object {
        private const val LIMIT = 256
        fun key(drive: MagnetDrive, hash: String): String {
            val identity = listOf(drive.provider.id, drive.folder.namespace, drive.folder.id, hash.uppercase())
                .joinToString("") { it.length.toString() + ":" + it }
            return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { byte ->
                (byte.toInt() and 255).toString(16).padStart(2, '0')
            }
        }
    }
}
