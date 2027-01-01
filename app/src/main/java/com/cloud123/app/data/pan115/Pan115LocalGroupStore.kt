package com.cloud123.app.data.pan115

import android.content.Context
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.model.PanFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class Pan115LocalGroupMember(
    val contactId: String,
    val name: String,
    val avatar: String = "",
    val isGroup: Boolean = false,
)

@Serializable
data class Pan115LocalGroupFileItem(
    val id: String,
    val name: String,
    val isFolder: Boolean = false,
    val size: Long = 0L,
    val parentId: String = "0",
    val modifiedAt: Long = 0L,
    val sha1: String = "",
    val pickCode: String = "",
) {
    fun toPanFile(): PanFile = PanFile(
        id = id,
        name = name,
        isFolder = isFolder,
        size = if (isFolder) 0L else size,
        downloadSize = if (isFolder) 0L else size,
        modifiedAt = modifiedAt,
        createdAt = modifiedAt,
        isSystem = false,
        parentId = parentId,
        etag = sha1,
        s3KeyFlag = pickCode,
        downloadUrl = "",
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )

    companion object {
        fun fromPanFile(file: PanFile): Pan115LocalGroupFileItem = Pan115LocalGroupFileItem(
            id = file.id,
            name = file.name,
            isFolder = file.isFolder,
            size = if (file.isFolder) 0L else file.size.coerceAtLeast(0L),
            parentId = Pan115Mappers.normalizeParentId(file.parentId),
            modifiedAt = file.modifiedAt,
            sha1 = file.etag,
            pickCode = file.s3KeyFlag,
        )
    }
}

@Serializable
data class Pan115LocalGroupRecord(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val files: List<Pan115LocalGroupFileItem> = emptyList(),
    val timeMs: Long,
    val totalCount: Int,
    val successIds: List<String> = emptyList(),
    val failed: Map<String, String> = emptyMap(),
) {
    val preview: String
        get() = when {
            files.isNotEmpty() -> {
                val first = files.first()
                val tag = if (first.isFolder) "[文件夹]" else "[文件]"
                if (files.size > 1) "$tag ${first.name} 等 ${files.size} 项" else "$tag ${first.name}"
            }
            text.isNotBlank() -> text
            else -> "空消息"
        }
}

@Serializable
data class Pan115LocalGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val members: List<Pan115LocalGroupMember>,
    val updatedAtMs: Long,
    val records: List<Pan115LocalGroupRecord> = emptyList(),
    /** 群发每人之间的基础间隔秒数（实际叠加随机抖动以防 115 风控，默认 5 秒）。 */
    val intervalSeconds: Int = DEFAULT_INTERVAL_SECONDS,
) {
    val safeIntervalSeconds: Int
        get() = intervalSeconds.coerceIn(MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS)

    val lastPreview: String
        get() = records.lastOrNull()?.preview ?: "${members.size} 位成员 · 点击发起群发"

    companion object {
        const val DEFAULT_INTERVAL_SECONDS = 5
        const val MIN_INTERVAL_SECONDS = 2
        const val MAX_INTERVAL_SECONDS = 30
        val INTERVAL_PRESETS = listOf(2, 3, 5, 10)
    }
}

/** 本地群发组存储（按 115 账号隔离，损坏数据不覆盖）。 */
class Pan115LocalGroupStore(
    private val readRaw: () -> String?,
    private val writeRaw: (String) -> Boolean,
) {
    constructor(context: Context, owner: String = AccountStorage.namespace) : this(
        readRaw = {
            AccountStorage.preferences(context, PREF_NAME, owner).getString(KEY_GROUPS, null)
        },
        writeRaw = { jsonText ->
            AccountStorage.preferences(context, PREF_NAME, owner).edit().putString(KEY_GROUPS, jsonText).commit()
        },
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var readFailed = false
    var storageError: String = ""
        private set

    @Synchronized
    fun load(): List<Pan115LocalGroup> {
        if (readFailed) return emptyList()
        val raw = try {
            readRaw()
        } catch (err: Exception) {
            readFailed = true
            storageError = "读取本地群发组失败：${err.message}"
            return emptyList()
        }
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<Pan115LocalGroup>>(raw)
                .sortedByDescending { it.updatedAtMs }
        }.getOrElse {
            readFailed = true
            storageError = "本地群发组数据损坏，已保留原始数据未覆盖"
            emptyList()
        }
    }

    @Synchronized
    fun saveGroup(
        existingId: String?,
        name: String,
        members: List<Pan115LocalGroupMember>,
        intervalSeconds: Int = Pan115LocalGroup.DEFAULT_INTERVAL_SECONDS,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Pan115LocalGroup> {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "群发组名称不能为空" }
        val dedupMembers = members.distinctBy { it.contactId }
        require(dedupMembers.isNotEmpty()) { "请至少选择 1 位接收成员" }
        val safeSec = intervalSeconds.coerceIn(
            Pan115LocalGroup.MIN_INTERVAL_SECONDS,
            Pan115LocalGroup.MAX_INTERVAL_SECONDS,
        )
        val current = load()
        if (readFailed) return current
        val existing = existingId?.let { id -> current.firstOrNull { it.id == id } }
        val updated = if (existing != null) {
            existing.copy(
                name = cleanName,
                members = dedupMembers,
                intervalSeconds = safeSec,
                updatedAtMs = nowMs,
            )
        } else {
            Pan115LocalGroup(
                name = cleanName,
                members = dedupMembers,
                intervalSeconds = safeSec,
                updatedAtMs = nowMs,
            )
        }
        val next = (listOf(updated) + current.filterNot { it.id == updated.id })
            .sortedByDescending { it.updatedAtMs }
        return if (persist(next)) next else current
    }

    @Synchronized
    fun updateInterval(groupId: String, intervalSeconds: Int): List<Pan115LocalGroup> {
        val safeSec = intervalSeconds.coerceIn(
            Pan115LocalGroup.MIN_INTERVAL_SECONDS,
            Pan115LocalGroup.MAX_INTERVAL_SECONDS,
        )
        val current = load()
        if (readFailed) return current
        val next = current.map { group ->
            if (group.id == groupId) group.copy(intervalSeconds = safeSec) else group
        }
        return if (persist(next)) next else current
    }

    @Synchronized
    fun deleteGroup(groupId: String): List<Pan115LocalGroup> {
        val current = load()
        if (readFailed) return current
        val next = current.filterNot { it.id == groupId }
        return if (persist(next)) next else current
    }

    @Synchronized
    fun upsertRecord(groupId: String, record: Pan115LocalGroupRecord): List<Pan115LocalGroup> {
        val current = load()
        if (readFailed) return current
        val next = current.map { group ->
            if (group.id != groupId) {
                group
            } else {
                val existingIdx = group.records.indexOfFirst { it.id == record.id }
                val mergedRecords = if (existingIdx >= 0) {
                    group.records.toMutableList().apply { set(existingIdx, record) }
                } else {
                    (group.records + record).takeLast(MAX_RECORDS_PER_GROUP)
                }
                group.copy(records = mergedRecords, updatedAtMs = maxOf(group.updatedAtMs, record.timeMs))
            }
        }.sortedByDescending { it.updatedAtMs }
        return if (persist(next)) next else current
    }

    private fun persist(groups: List<Pan115LocalGroup>): Boolean {
        val saved = try {
            writeRaw(json.encodeToString(groups))
        } catch (_: Exception) {
            false
        }
        if (!saved) {
            storageError = "保存本地群发组失败"
        } else {
            storageError = ""
        }
        return saved
    }

    companion object {
        private const val PREF_NAME = "pan115_local_groups"
        private const val KEY_GROUPS = "groups_v1"
        private const val MAX_RECORDS_PER_GROUP = 50
    }
}
