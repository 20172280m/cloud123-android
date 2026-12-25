package com.cloud123.app.data.guangya

import android.content.Context
import com.cloud123.app.core.AccountStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class GuangyaTransferTarget(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val tokenId: String,
    val createdAtSec: Long = System.currentTimeMillis() / 1000L,
    val updatedAtSec: Long = createdAtSec,
) {
    val maskedToken: String get() = maskTokenValue(tokenId)

    companion object {
        fun maskTokenValue(raw: String): String {
            val s = raw.trim()
            if (s.isEmpty()) return ""
            if (s.length <= 8) return "••••••••"
            return "${s.take(4)}••••${s.takeLast(4)}"
        }
    }
}

@Serializable
data class GuangyaPreAuditBatch(
    val taskId: String,
    val fileCount: Int,
    val passedCount: Int = 0,
    val rejectedCount: Int = 0,
    val done: Boolean = false,
    val failed: Boolean = false,
)

@Serializable
data class GuangyaPendingNameRestore(
    val jobId: String,
    val fileId: String,
    val originalName: String,
    val temporaryName: String,
    /** active = 正在预审中；released = 任务结束待恢复；completed = 已恢复；restore_failed = 恢复失败需重试 */
    val status: String = STATUS_ACTIVE,
    val lastError: String = "",
    val updatedAtSec: Long = System.currentTimeMillis() / 1000L,
) {
    companion object {
        const val STATUS_ACTIVE = "active"
        const val STATUS_RELEASED = "released"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_RESTORE_FAILED = "restore_failed"
    }
}

@Serializable
data class GuangyaMultiTransferJob(
    val id: String = UUID.randomUUID().toString(),
    val targetId: String,
    val targetName: String,
    val fileIds: List<String>,
    val fileNames: List<String> = emptyList(),
    /** queued / direct / auditing / copying / running / success / failed */
    val status: String = STATUS_QUEUED,
    /** direct / obfuscating / pre_upload / upload / restoring / completed / failed */
    val phase: String = PHASE_DIRECT,
    val preAuditBatches: List<GuangyaPreAuditBatch> = emptyList(),
    val uploadTaskId: String = "",
    val totalCount: Int = fileIds.size,
    val passedCount: Int = 0,
    val rejectedCount: Int = 0,
    val pendingCount: Int = 0,
    val successCount: Int = 0,
    val skippedCount: Int = 0,
    val workTotalCount: Int = fileIds.size,
    val processedCount: Int = 0,
    val currentPath: String = "",
    val errorCode: Int? = null,
    val message: String = "",
    val createdAtSec: Long = System.currentTimeMillis() / 1000L,
    val updatedAtSec: Long = createdAtSec,
) {
    val isActive: Boolean
        get() = status in ACTIVE_STATUSES || phase == PHASE_RESTORING

    val percent: Int
        get() {
            if (status == STATUS_SUCCESS && phase != PHASE_RESTORING) return 100
            val denom = workTotalCount.takeIf { it > 0 } ?: totalCount
            if (denom <= 0) return 0
            return ((processedCount.coerceAtLeast(0) * 100) / denom).coerceIn(0, 100)
        }

    val title: String
        get() {
            val clean = fileNames.filter { it.isNotBlank() }
            return when {
                clean.size == 1 -> clean.first()
                clean.size > 1 -> "${clean.first()} 等 ${maxOf(totalCount, clean.size)} 项"
                fileIds.size == 1 -> "文件 ${fileIds.first()}"
                else -> "${fileIds.size} 个项目"
            }
        }

    val stageLabel: String
        get() = when (phase) {
            PHASE_OBFUSCATING -> "处理源文件名"
            PHASE_PRE_UPLOAD -> "文件预审"
            PHASE_UPLOAD -> if (status == STATUS_COPYING) "提交秒传" else "秒传到小号"
            PHASE_RESTORING -> "恢复源文件名"
            PHASE_COMPLETED -> "秒传完成"
            PHASE_FAILED -> "秒传失败"
            else -> "检查直传条件"
        }

    companion object {
        const val STATUS_QUEUED = "queued"
        const val STATUS_DIRECT = "direct"
        const val STATUS_AUDITING = "auditing"
        const val STATUS_COPYING = "copying"
        const val STATUS_RUNNING = "running"
        const val STATUS_SUCCESS = "success"
        const val STATUS_FAILED = "failed"

        const val PHASE_DIRECT = "direct"
        const val PHASE_OBFUSCATING = "obfuscating"
        const val PHASE_PRE_UPLOAD = "pre_upload"
        const val PHASE_UPLOAD = "upload"
        const val PHASE_RESTORING = "restoring"
        const val PHASE_COMPLETED = "completed"
        const val PHASE_FAILED = "failed"

        val ACTIVE_STATUSES = setOf(STATUS_QUEUED, STATUS_DIRECT, STATUS_AUDITING, STATUS_COPYING, STATUS_RUNNING)
    }
}

@Serializable
data class GuangyaMultiTransferState(
    val clientId: String = "",
    val clientSecret: String = "",
    val verifiedAccountId: String = "",
    val verifiedClientId: String = "",
    val verifiedAtSec: Long = 0L,
    val enabled: Boolean = false,
    val obfuscatePreAuditNames: Boolean = false,
    val targets: List<GuangyaTransferTarget> = emptyList(),
    val jobs: List<GuangyaMultiTransferJob> = emptyList(),
    val nameRestores: List<GuangyaPendingNameRestore> = emptyList(),
) {
    val configured: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    fun isVerifiedFor(currentAccountId: String): Boolean =
        configured &&
            currentAccountId.isNotBlank() &&
            verifiedAccountId == currentAccountId &&
            verifiedClientId == clientId

    fun isEnabledFor(currentAccountId: String): Boolean =
        enabled && isVerifiedFor(currentAccountId)

    val pendingRestoreCount: Int
        get() = nameRestores.count {
            it.status == GuangyaPendingNameRestore.STATUS_RELEASED ||
                it.status == GuangyaPendingNameRestore.STATUS_RESTORE_FAILED
        }

    val activeJobCount: Int
        get() = jobs.count { it.isActive }
}

/**
 * 光鸭多号秒传本地存储（按当前光鸭账号分区隔离，损坏 JSON 时不覆盖原数据）。
 */
class GuangyaMultiTransferStore(
    private val readRaw: () -> String?,
    private val writeRaw: (String) -> Boolean,
) {
    constructor(context: Context) : this(
        readRaw = {
            AccountStorage.preferences(context, PREF_NAME).getString(KEY_STATE, null)
        },
        writeRaw = { text ->
            AccountStorage.preferences(context, PREF_NAME).edit().putString(KEY_STATE, text).commit()
        },
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var readFailed = false
    var storageError: String = ""
        private set

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<GuangyaMultiTransferState> = _state.asStateFlow()

    val current: GuangyaMultiTransferState get() = _state.value

    private fun loadInitial(): GuangyaMultiTransferState {
        val raw = try {
            readRaw()
        } catch (err: Exception) {
            readFailed = true
            storageError = "读取多号秒传配置失败：${err.message}"
            return GuangyaMultiTransferState()
        }
        if (raw.isNullOrBlank()) return GuangyaMultiTransferState()
        return runCatching {
            json.decodeFromString<GuangyaMultiTransferState>(raw)
        }.getOrElse {
            readFailed = true
            storageError = "多号秒传本地数据损坏，已保留原数据未覆盖"
            GuangyaMultiTransferState()
        }
    }

    @Synchronized
    fun update(transform: (GuangyaMultiTransferState) -> GuangyaMultiTransferState): GuangyaMultiTransferState {
        if (readFailed) return _state.value
        val next = transform(_state.value)
        val trimmed = next.copy(
            jobs = next.jobs.sortedByDescending { it.createdAtSec }.take(MAX_JOBS),
            nameRestores = next.nameRestores.filterNot { row ->
                row.status == GuangyaPendingNameRestore.STATUS_COMPLETED &&
                    row.updatedAtSec > 0L &&
                    row.updatedAtSec < (System.currentTimeMillis() / 1000L) - RESTORE_RETENTION_SEC
            },
        )
        val saved = try {
            writeRaw(json.encodeToString(trimmed))
        } catch (_: Exception) {
            false
        }
        if (saved) {
            storageError = ""
            _state.value = trimmed
            return trimmed
        } else {
            storageError = "保存多号秒传配置失败"
            return _state.value
        }
    }

    fun saveCredentials(clientId: String, clientSecret: String?): GuangyaMultiTransferState {
        val prev = current
        val nextId = GuangyaDeveloperClient.normalizeAsciiSetting(
            raw = clientId.ifBlank { prev.clientId },
            label = "开发者 client_id",
        )
        val nextSecret = if (clientSecret.isNullOrBlank()) {
            prev.clientSecret.ifBlank { throw IllegalArgumentException("首次配置时必须填写开发者 client_secret") }
        } else {
            GuangyaDeveloperClient.normalizeAsciiSetting(clientSecret, "开发者 client_secret")
        }
        val changed = nextId != prev.clientId || nextSecret != prev.clientSecret
        return update { st ->
            st.copy(
                clientId = nextId,
                clientSecret = nextSecret,
                enabled = if (changed) false else st.enabled,
                verifiedAccountId = if (changed) "" else st.verifiedAccountId,
                verifiedClientId = if (changed) "" else st.verifiedClientId,
                verifiedAtSec = if (changed) 0L else st.verifiedAtSec,
            )
        }
    }

    fun markVerified(accountId: String, clientId: String, autoEnable: Boolean = true, nowSec: Long = System.currentTimeMillis() / 1000L): GuangyaMultiTransferState =
        update { st ->
            st.copy(
                verifiedAccountId = accountId.trim(),
                verifiedClientId = clientId.trim(),
                verifiedAtSec = nowSec,
                enabled = if (autoEnable) true else st.enabled,
            )
        }

    fun setEnabled(enabled: Boolean, currentAccountId: String): GuangyaMultiTransferState {
        if (enabled) {
            val st = current
            require(st.configured) { "请先填写开发者 client_id 和 client_secret" }
            require(st.isVerifiedFor(currentAccountId)) { "请先验证 client_id 确实属于当前登录账号" }
        }
        return update { it.copy(enabled = enabled) }
    }

    fun setObfuscatePreAuditNames(enabled: Boolean): GuangyaMultiTransferState =
        update { it.copy(obfuscatePreAuditNames = enabled) }

    fun upsertTarget(existingId: String?, name: String, tokenId: String?, nowSec: Long = System.currentTimeMillis() / 1000L): GuangyaMultiTransferState {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "小号名称不能为空" }
        require(cleanName.length <= 64 && cleanName.none(Char::isISOControl)) { "小号名称不能超过 64 个字符或包含控制字符" }
        val existing = existingId?.takeIf { it.isNotBlank() }?.let { id -> current.targets.firstOrNull { it.id == id } }
        val cleanToken = if (tokenId.isNullOrBlank()) {
            existing?.tokenId ?: throw IllegalArgumentException("首次添加小号必须填写接收 TOKEN")
        } else {
            GuangyaDeveloperClient.normalizeAsciiSetting(tokenId, "接收 TOKEN")
        }
        val item = if (existing != null) {
            existing.copy(name = cleanName, tokenId = cleanToken, updatedAtSec = nowSec)
        } else {
            GuangyaTransferTarget(name = cleanName, tokenId = cleanToken, createdAtSec = nowSec, updatedAtSec = nowSec)
        }
        return update { st ->
            st.copy(targets = (listOf(item) + st.targets.filterNot { it.id == item.id }).sortedByDescending { it.updatedAtSec })
        }
    }

    fun deleteTarget(targetId: String): GuangyaMultiTransferState =
        update { st -> st.copy(targets = st.targets.filterNot { it.id == targetId }) }

    fun upsertJob(job: GuangyaMultiTransferJob): GuangyaMultiTransferState =
        update { st ->
            val exists = st.jobs.any { it.id == job.id }
            val nextJobs = if (exists) st.jobs.map { if (it.id == job.id) job else it } else listOf(job) + st.jobs
            st.copy(jobs = nextJobs)
        }

    fun mutateJob(jobId: String, transform: (GuangyaMultiTransferJob) -> GuangyaMultiTransferJob): GuangyaMultiTransferJob? {
        var result: GuangyaMultiTransferJob? = null
        update { st ->
            val nextJobs = st.jobs.map { job ->
                if (job.id == jobId) {
                    transform(job).copy(updatedAtSec = System.currentTimeMillis() / 1000L).also { result = it }
                } else job
            }
            st.copy(jobs = nextJobs)
        }
        return result
    }

    fun deleteJob(jobId: String): GuangyaMultiTransferState =
        update { st -> st.copy(jobs = st.jobs.filterNot { it.id == jobId }) }

    fun clearFinishedJobs(): GuangyaMultiTransferState =
        update { st -> st.copy(jobs = st.jobs.filter { it.isActive }) }

    fun recordNameRestore(entry: GuangyaPendingNameRestore): GuangyaMultiTransferState =
        update { st ->
            val filtered = st.nameRestores.filterNot { it.jobId == entry.jobId && it.fileId == entry.fileId }
            st.copy(nameRestores = filtered + entry)
        }

    companion object {
        private const val PREF_NAME = "guangya_multi_transfer"
        private const val KEY_STATE = "state_v1"
        private const val MAX_JOBS = 50
        private const val RESTORE_RETENTION_SEC = 30L * 86_400L
    }
}
