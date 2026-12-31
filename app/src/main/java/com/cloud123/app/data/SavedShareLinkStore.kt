package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.core.QuarkConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** 支持对已存分享链接进行增量转存的网盘集合。 */
val INCREMENTAL_SHARE_PROVIDERS: Set<CloudProvider> = setOf(
    CloudProvider.QUARK,
    CloudProvider.GUANGYA,
    CloudProvider.PIKPAK,
    CloudProvider.BAIDU,
)

fun CloudProvider.supportsIncrementalShareSave(): Boolean = this in INCREMENTAL_SHARE_PROVIDERS

enum class SavedShareSyncStatus(val code: String) {
    IDLE("idle"),
    OK("ok"),
    EXPIRED("expired"),
    ERROR("error");

    companion object {
        fun fromCode(raw: String?): SavedShareSyncStatus =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: IDLE
    }
}

/** 已保存的他人分享链接追踪条目，用于后续按目标目录实际内容执行增量转存。 */
data class SavedShareLink(
    val id: String,
    val provider: CloudProvider,
    val shareKey: String,
    val sharePwd: String = "",
    val shareUrl: String = "",
    val title: String,
    val sharerName: String = "",
    val expiration: String = "",
    val sourceDirId: String = "0",
    /** 从分享根目录到 sourceDirId 的逐级目录 ID（不含 "0"），用于冷启动后预热百度路径表与 PikPak 祖先链。 */
    val sourcePathIds: List<String> = emptyList(),
    val sourcePathLabel: String = "分享根目录",
    /** 非空时仅追踪 sourceDirId 下这些名称的子目录/文件；为空表示追踪整个 sourceDirId。 */
    val trackedItemNames: List<String> = emptyList(),
    val targetFolderId: String = "0",
    val targetFolderLabel: String = "全部文件",
    val createdAt: Long = 0L,
    val lastSyncAt: Long = 0L,
    val lastAddedCount: Int = 0,
    val lastSkippedCount: Int = 0,
    val lastStatus: SavedShareSyncStatus = SavedShareSyncStatus.IDLE,
    val lastMessage: String = "",
    val cloudRecordId: String = "",
) {
    val ref: SharedLinkRef get() = SharedLinkRef(shareKey = shareKey, sharePwd = sharePwd)

    val canonicalUrl: String
        get() = shareUrl.ifBlank { canonicalShareUrl(provider, shareKey) }

    val copyableText: String
        get() = if (sharePwd.isBlank()) canonicalUrl else "$canonicalUrl 提取码：$sharePwd"

    val normalizedShareKey: String
        get() = normalizeShareKeyForProvider(provider, shareKey)

    fun identityKey(): String {
        val scope = trackedItemNames.map { it.trim().lowercase(Locale.ROOT) }.sorted().joinToString("\u001F")
        return listOf(
            provider.id,
            normalizedShareKey,
            sourceDirId.trim().ifEmpty { "0" },
            scope,
            targetFolderId.trim().ifEmpty { "0" },
        ).joinToString("|")
    }
}

/** 已转存的具体文件/文件夹记录，用于「转存 → 转存的内容」与首页转存卡片展示。 */
data class SavedTransferItem(
    val id: String,
    val provider: CloudProvider,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val savedAt: Long,
    val targetFolderId: String,
    val targetFolderLabel: String,
    val sourceLinkId: String = "",
    val sourceTitle: String = "",
    val etag: String = "",
    val thumbnail: String = "",
    val fromCloud: Boolean = false,
)

/** 将本地转存记录与云端转存历史去重合并（保留本地精准目录名与来源标题，同时补充云端缩略图）。 */
fun mergeTransferredItems(
    local: List<SavedTransferItem>,
    cloud: List<SavedTransferItem>,
): List<SavedTransferItem> {
    if (cloud.isEmpty()) return local
    if (local.isEmpty()) return cloud
    val result = LinkedHashMap<String, SavedTransferItem>()
    fun dedupKey(item: SavedTransferItem): String =
        "${item.provider.id}|${item.targetFolderId}|${item.name.trim().lowercase(Locale.ROOT)}|${item.isFolder}"
    for (item in local) {
        result[dedupKey(item)] = item
    }
    for (item in cloud) {
        val key = dedupKey(item)
        val existing = result[key]
        if (existing != null) {
            result[key] = existing.copy(
                thumbnail = existing.thumbnail.ifBlank { item.thumbnail },
                size = if (existing.size > 0L) existing.size else item.size,
                savedAt = maxOf(existing.savedAt, item.savedAt),
                etag = existing.etag.ifBlank { item.etag },
            )
        } else {
            val byNameKey = local.firstOrNull {
                it.provider == item.provider &&
                    it.isFolder == item.isFolder &&
                    it.name.equals(item.name, ignoreCase = true) &&
                    (item.targetFolderId == "0" || it.targetFolderId == item.targetFolderId)
            }
            if (byNameKey != null) {
                val existingKey = dedupKey(byNameKey)
                val cur = result[existingKey] ?: byNameKey
                result[existingKey] = cur.copy(
                    thumbnail = cur.thumbnail.ifBlank { item.thumbnail },
                    size = if (cur.size > 0L) cur.size else item.size,
                    savedAt = maxOf(cur.savedAt, item.savedAt),
                )
            } else {
                result[key] = item
            }
        }
    }
    return result.values.sortedByDescending { it.savedAt }
}

fun normalizeShareKeyForProvider(provider: CloudProvider, shareKey: String): String {
    val clean = shareKey.trim()
    return when (provider) {
        CloudProvider.BAIDU -> BaiduConfig.normalizeShareKey(clean)
        else -> clean
    }
}

fun canonicalShareUrl(provider: CloudProvider, shareKey: String): String {
    val clean = normalizeShareKeyForProvider(provider, shareKey)
    if (clean.isEmpty()) return ""
    return when (provider) {
        CloudProvider.QUARK -> QuarkConfig.sharePageUrl(clean)
        CloudProvider.GUANGYA -> "https://www.guangyapan.com/s/$clean"
        CloudProvider.PIKPAK -> PikPakConfig.shareUrl(clean)
        CloudProvider.BAIDU -> BaiduConfig.sharePageUrl(clean)
        CloudProvider.PAN115 -> "https://115cdn.com/s/$clean"
        CloudProvider.CLOUD123 -> "https://www.123pan.com/s/$clean"
    }
}

/** 按账号隔离存储的「已存链接」与「转存的内容」仓库，支持本地与 WebDAV 备份还原。 */
class SavedShareLinkStore(
    private val context: Context,
    private val account: String = AccountStorage.namespace,
) {
    private val lock = Any()
    private val _items = MutableStateFlow(loadInternal())
    val items: StateFlow<List<SavedShareLink>> = _items.asStateFlow()

    private val _transferred = MutableStateFlow(loadTransferredInternal())
    val transferred: StateFlow<List<SavedTransferItem>> = _transferred.asStateFlow()

    fun list(provider: CloudProvider? = null): List<SavedShareLink> {
        val current = _items.value
        return if (provider == null) current else current.filter { it.provider == provider }
    }

    fun listTransferred(provider: CloudProvider? = null): List<SavedTransferItem> {
        val current = _transferred.value
        return if (provider == null) current else current.filter { it.provider == provider }
    }

    fun reload() {
        synchronized(lock) {
            _items.value = loadInternal()
            _transferred.value = loadTransferredInternal()
        }
    }

    fun findMatching(provider: CloudProvider, shareKey: String): List<SavedShareLink> {
        val normalized = normalizeShareKeyForProvider(provider, shareKey)
        if (normalized.isEmpty()) return emptyList()
        return _items.value.filter { it.provider == provider && it.normalizedShareKey == normalized }
    }

    fun upsert(record: SavedShareLink): SavedShareLink = synchronized(lock) {
        val current = loadInternal().toMutableList()
        val clean = sanitize(record)
        unmarkDismissedCloudLocked(clean.provider, clean.normalizedShareKey)
        val idx = current.indexOfFirst { it.id == clean.id || it.identityKey() == clean.identityKey() }
        val saved = if (idx >= 0) {
            val prev = current[idx]
            val merged = clean.copy(
                id = prev.id,
                createdAt = if (prev.createdAt > 0L) prev.createdAt else clean.createdAt,
                sharerName = clean.sharerName.ifBlank { prev.sharerName },
                expiration = clean.expiration.ifBlank { prev.expiration },
                cloudRecordId = clean.cloudRecordId.ifBlank { prev.cloudRecordId },
            )
            current[idx] = merged
            merged
        } else {
            val created = clean.copy(
                id = clean.id.ifBlank { UUID.randomUUID().toString() },
                createdAt = if (clean.createdAt > 0L) clean.createdAt else System.currentTimeMillis(),
            )
            current.add(0, created)
            created
        }
        val sorted = sortRecords(current).take(MAX_SAVED_LINKS)
        persistInternal(sorted)
        _items.value = sorted
        saved
    }

    /** 将云端拉取到的已转存分享更新记录合并进本地仓库（跳过已手动移除项，且不覆盖用户已自定义的目标目录）。 */
    fun upsertCloudShareUpdates(
        provider: CloudProvider,
        cloudRecords: List<CloudShareUpdateRecord>,
    ): List<Pair<SavedShareLink, CloudShareUpdateRecord>> = synchronized(lock) {
        if (cloudRecords.isEmpty() || !provider.supportsIncrementalShareSave()) return@synchronized emptyList()
        val dismissed = loadDismissedCloudLocked()
        val current = loadInternal().toMutableList()
        val matched = mutableListOf<Pair<SavedShareLink, CloudShareUpdateRecord>>()
        var changed = false
        for (cloud in cloudRecords) {
            val normalizedKey = normalizeShareKeyForProvider(provider, cloud.shareKey)
            if (normalizedKey.isEmpty()) continue
            if (cloudDismissKey(provider, normalizedKey) in dismissed) continue
            val idx = current.indexOfFirst {
                it.provider == provider && it.normalizedShareKey == normalizedKey
            }
            val resulting = if (idx >= 0) {
                val prev = current[idx]
                val nextTargetId = if (prev.targetFolderId == "0" && cloud.targetFolderId.isNotBlank() && cloud.targetFolderId != "0") {
                    cloud.targetFolderId
                } else {
                    prev.targetFolderId
                }
                val nextTargetLabel = if (nextTargetId != prev.targetFolderId && cloud.targetFolderLabel.isNotBlank()) {
                    cloud.targetFolderLabel
                } else {
                    prev.targetFolderLabel
                }
                val merged = sanitize(
                    prev.copy(
                        sharePwd = prev.sharePwd.ifBlank { cloud.sharePwd },
                        shareUrl = prev.shareUrl.ifBlank { cloud.shareUrl },
                        title = cloud.title.takeIf { it.isNotBlank() } ?: prev.title,
                        sharerName = cloud.sharerName.takeIf { it.isNotBlank() } ?: prev.sharerName,
                        expiration = cloud.expiration.takeIf { it.isNotBlank() } ?: prev.expiration,
                        targetFolderId = nextTargetId,
                        targetFolderLabel = nextTargetLabel,
                        lastSyncAt = maxOf(prev.lastSyncAt, cloud.updatedAt),
                        lastStatus = if (cloud.expired) SavedShareSyncStatus.EXPIRED else prev.lastStatus,
                        cloudRecordId = cloud.cloudRecordId.ifBlank { prev.cloudRecordId },
                    ),
                )
                if (merged != prev) {
                    current[idx] = merged
                    changed = true
                }
                merged
            } else {
                val created = sanitize(
                    SavedShareLink(
                        id = "",
                        provider = provider,
                        shareKey = normalizedKey,
                        sharePwd = cloud.sharePwd,
                        shareUrl = cloud.shareUrl,
                        title = cloud.title,
                        sharerName = cloud.sharerName,
                        expiration = cloud.expiration,
                        targetFolderId = cloud.targetFolderId.ifBlank { "0" },
                        targetFolderLabel = cloud.targetFolderLabel.ifBlank { "全部文件" },
                        createdAt = if (cloud.updatedAt > 0L) cloud.updatedAt else System.currentTimeMillis(),
                        lastSyncAt = cloud.updatedAt,
                        lastStatus = if (cloud.expired) SavedShareSyncStatus.EXPIRED else SavedShareSyncStatus.OK,
                        lastMessage = if (cloud.updateCount > 0) "云端有 ${cloud.updateCount} 项更新" else "",
                        cloudRecordId = cloud.cloudRecordId,
                    ),
                )
                current.add(0, created)
                changed = true
                created
            }
            matched += resulting to cloud
        }
        if (changed) {
            val sorted = sortRecords(current).take(MAX_SAVED_LINKS)
            persistInternal(sorted)
            _items.value = sorted
        }
        matched
    }

    fun dismissCloudShare(provider: CloudProvider, shareKey: String) = synchronized(lock) {
        val normalized = normalizeShareKeyForProvider(provider, shareKey)
        if (normalized.isEmpty()) return@synchronized
        val current = loadDismissedCloudLocked().toMutableSet()
        if (current.add(cloudDismissKey(provider, normalized))) {
            persistDismissedCloudLocked(current)
        }
    }

    fun updateById(id: String, transform: (SavedShareLink) -> SavedShareLink): SavedShareLink? = synchronized(lock) {
        val current = loadInternal().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return@synchronized null
        val updated = sanitize(transform(current[idx]))
        current[idx] = updated
        val sorted = sortRecords(current).take(MAX_SAVED_LINKS)
        persistInternal(sorted)
        _items.value = sorted
        updated
    }

    fun remove(id: String): Boolean = synchronized(lock) {
        val current = loadInternal().toMutableList()
        val removed = current.removeAll { it.id == id }
        if (removed) {
            persistInternal(current)
            _items.value = current
        }
        removed
    }

    fun recordTransferred(entries: List<SavedTransferItem>) = synchronized(lock) {
        if (entries.isEmpty()) return@synchronized
        val current = loadTransferredInternal().toMutableList()
        val incoming = entries.map(::sanitizeTransferItem).filter { it.name.isNotBlank() }
        if (incoming.isEmpty()) return@synchronized
        val incomingKeys = incoming.mapTo(HashSet()) { transferDedupKey(it) }
        current.removeAll { transferDedupKey(it) in incomingKeys }
        val merged = (incoming + current)
            .sortedByDescending { it.savedAt }
            .take(MAX_TRANSFERRED_ITEMS)
        persistTransferredInternal(merged)
        _transferred.value = merged
    }

    fun removeTransferred(id: String): Boolean = synchronized(lock) {
        val current = loadTransferredInternal().toMutableList()
        val removed = current.removeAll { it.id == id }
        if (removed) {
            persistTransferredInternal(current)
            _transferred.value = current
        }
        removed
    }

    fun clearTransferred(provider: CloudProvider) = synchronized(lock) {
        val remaining = loadTransferredInternal().filterNot { it.provider == provider }
        persistTransferredInternal(remaining)
        _transferred.value = remaining
    }

    private fun prefs() = AccountStorage.preferences(context, PREFS_NAME, account)

    private fun loadInternal(): List<SavedShareLink> {
        val raw = prefs().getString(KEY_ITEMS, "").orEmpty()
        return parseJson(raw)
    }

    private fun persistInternal(records: List<SavedShareLink>) {
        prefs().edit().putString(KEY_ITEMS, toJson(records)).apply()
    }

    private fun loadTransferredInternal(): List<SavedTransferItem> {
        val raw = prefs().getString(KEY_TRANSFERRED, "").orEmpty()
        return parseTransferredJson(raw)
    }

    private fun persistTransferredInternal(records: List<SavedTransferItem>) {
        prefs().edit().putString(KEY_TRANSFERRED, toTransferredJson(records)).apply()
    }

    private fun loadDismissedCloudLocked(): Set<String> {
        val raw = prefs().getString(KEY_DISMISSED_CLOUD, "").orEmpty().trim()
        if (raw.isEmpty()) return emptySet()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until array.length()) {
            val v = array.optString(i).trim()
            if (v.isNotEmpty()) out += v
        }
        return out
    }

    private fun persistDismissedCloudLocked(keys: Set<String>) {
        val capped = keys.toList().takeLast(MAX_SAVED_LINKS)
        prefs().edit().putString(KEY_DISMISSED_CLOUD, JSONArray(capped).toString()).apply()
    }

    private fun unmarkDismissedCloudLocked(provider: CloudProvider, normalizedShareKey: String) {
        val key = cloudDismissKey(provider, normalizedShareKey)
        val existing = loadDismissedCloudLocked()
        if (key in existing) {
            persistDismissedCloudLocked(existing - key)
        }
    }

    companion object {
        const val PREFS_NAME = "yunhe_saved_share_links"
        const val KEY_ITEMS = "items_v1"
        const val KEY_TRANSFERRED = "transferred_v1"
        const val KEY_DISMISSED_CLOUD = "dismissed_cloud_v1"
        const val MAX_SAVED_LINKS = 200
        const val MAX_TRANSFERRED_ITEMS = 300

        private fun cloudDismissKey(provider: CloudProvider, normalizedShareKey: String): String =
            "${provider.id}|$normalizedShareKey"

        private fun transferDedupKey(item: SavedTransferItem): String =
            "${item.provider.id}|${item.targetFolderId}|${item.name.trim().lowercase(Locale.ROOT)}|${item.isFolder}"

        private fun sanitize(record: SavedShareLink): SavedShareLink {
            val cleanKey = normalizeShareKeyForProvider(record.provider, record.shareKey)
            return record.copy(
                id = record.id.trim().ifBlank { UUID.randomUUID().toString() },
                shareKey = cleanKey,
                sharePwd = record.sharePwd.trim(),
                shareUrl = record.shareUrl.trim().ifBlank { canonicalShareUrl(record.provider, cleanKey) },
                title = record.title.trim().ifBlank { "${record.provider.displayName}分享" },
                sharerName = record.sharerName.trim().take(64),
                expiration = record.expiration.trim().take(64),
                sourceDirId = record.sourceDirId.trim().ifEmpty { "0" },
                sourcePathIds = record.sourcePathIds.map(String::trim).filter(String::isNotEmpty),
                sourcePathLabel = record.sourcePathLabel.trim().ifBlank { "分享根目录" },
                trackedItemNames = record.trackedItemNames.map(String::trim).filter(String::isNotEmpty).distinct(),
                targetFolderId = record.targetFolderId.trim().ifEmpty { "0" },
                targetFolderLabel = record.targetFolderLabel.trim().ifBlank { "全部文件" },
                lastMessage = record.lastMessage.trim().take(240),
                cloudRecordId = record.cloudRecordId.trim().take(128),
            )
        }

        private fun sanitizeTransferItem(item: SavedTransferItem): SavedTransferItem =
            item.copy(
                id = item.id.trim().ifBlank { UUID.randomUUID().toString() },
                name = item.name.trim(),
                size = if (item.isFolder) 0L else item.size.coerceAtLeast(0L),
                savedAt = if (item.savedAt > 0L) item.savedAt else System.currentTimeMillis(),
                targetFolderId = item.targetFolderId.trim().ifEmpty { "0" },
                targetFolderLabel = item.targetFolderLabel.trim().ifBlank { "全部文件" },
                sourceLinkId = item.sourceLinkId.trim(),
                sourceTitle = item.sourceTitle.trim().take(120),
                etag = item.etag.trim(),
                thumbnail = item.thumbnail.trim(),
            )

        private fun sortRecords(records: List<SavedShareLink>): List<SavedShareLink> =
            records.sortedWith(
                compareByDescending<SavedShareLink> { maxOf(it.lastSyncAt, it.createdAt) }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )

        internal fun toJson(records: List<SavedShareLink>): String {
            val array = JSONArray()
            records.forEach { item ->
                val obj = JSONObject()
                    .put("id", item.id)
                    .put("provider", item.provider.id)
                    .put("shareKey", item.shareKey)
                    .put("sharePwd", item.sharePwd)
                    .put("shareUrl", item.canonicalUrl)
                    .put("title", item.title)
                    .put("sharerName", item.sharerName)
                    .put("expiration", item.expiration)
                    .put("sourceDirId", item.sourceDirId)
                    .put("sourcePathIds", JSONArray(item.sourcePathIds))
                    .put("sourcePathLabel", item.sourcePathLabel)
                    .put("trackedItemNames", JSONArray(item.trackedItemNames))
                    .put("targetFolderId", item.targetFolderId)
                    .put("targetFolderLabel", item.targetFolderLabel)
                    .put("createdAt", item.createdAt)
                    .put("lastSyncAt", item.lastSyncAt)
                    .put("lastAddedCount", item.lastAddedCount)
                    .put("lastSkippedCount", item.lastSkippedCount)
                    .put("lastStatus", item.lastStatus.code)
                    .put("lastMessage", item.lastMessage)
                    .put("cloudRecordId", item.cloudRecordId)
                array.put(obj)
            }
            return array.toString()
        }

        internal fun parseJson(raw: String): List<SavedShareLink> {
            val text = raw.trim()
            if (text.isEmpty()) return emptyList()
            val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            val output = mutableListOf<SavedShareLink>()
            val seen = hashSetOf<String>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val provider = CloudProvider.fromId(obj.optString("provider"))
                if (!provider.supportsIncrementalShareSave()) continue
                val shareKey = normalizeShareKeyForProvider(provider, obj.optString("shareKey"))
                if (shareKey.isEmpty()) continue
                val id = obj.optString("id").trim().ifBlank { UUID.randomUUID().toString() }
                if (!seen.add(id)) continue
                output += sanitize(
                    SavedShareLink(
                        id = id,
                        provider = provider,
                        shareKey = shareKey,
                        sharePwd = obj.optString("sharePwd"),
                        shareUrl = obj.optString("shareUrl"),
                        title = obj.optString("title"),
                        sharerName = obj.optString("sharerName"),
                        expiration = obj.optString("expiration"),
                        sourceDirId = obj.optString("sourceDirId", "0"),
                        sourcePathIds = readStringList(obj.optJSONArray("sourcePathIds")),
                        sourcePathLabel = obj.optString("sourcePathLabel", "分享根目录"),
                        trackedItemNames = readStringList(obj.optJSONArray("trackedItemNames")),
                        targetFolderId = obj.optString("targetFolderId", "0"),
                        targetFolderLabel = obj.optString("targetFolderLabel", "全部文件"),
                        createdAt = obj.optLong("createdAt", 0L).coerceAtLeast(0L),
                        lastSyncAt = obj.optLong("lastSyncAt", 0L).coerceAtLeast(0L),
                        lastAddedCount = obj.optInt("lastAddedCount", 0).coerceAtLeast(0),
                        lastSkippedCount = obj.optInt("lastSkippedCount", 0).coerceAtLeast(0),
                        lastStatus = SavedShareSyncStatus.fromCode(obj.optString("lastStatus")),
                        lastMessage = obj.optString("lastMessage"),
                        cloudRecordId = obj.optString("cloudRecordId"),
                    ),
                )
            }
            return sortRecords(output).take(MAX_SAVED_LINKS)
        }

        internal fun toTransferredJson(records: List<SavedTransferItem>): String {
            val array = JSONArray()
            records.forEach { item ->
                val obj = JSONObject()
                    .put("id", item.id)
                    .put("provider", item.provider.id)
                    .put("name", item.name)
                    .put("isFolder", item.isFolder)
                    .put("size", item.size)
                    .put("savedAt", item.savedAt)
                    .put("targetFolderId", item.targetFolderId)
                    .put("targetFolderLabel", item.targetFolderLabel)
                    .put("sourceLinkId", item.sourceLinkId)
                    .put("sourceTitle", item.sourceTitle)
                    .put("etag", item.etag)
                    .put("thumbnail", item.thumbnail)
                    .put("fromCloud", item.fromCloud)
                array.put(obj)
            }
            return array.toString()
        }

        internal fun parseTransferredJson(raw: String): List<SavedTransferItem> {
            val text = raw.trim()
            if (text.isEmpty()) return emptyList()
            val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            val output = mutableListOf<SavedTransferItem>()
            val seen = hashSetOf<String>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val provider = CloudProvider.fromId(obj.optString("provider"))
                if (!provider.supportsIncrementalShareSave()) continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val id = obj.optString("id").trim().ifBlank { UUID.randomUUID().toString() }
                if (!seen.add(id)) continue
                output += sanitizeTransferItem(
                    SavedTransferItem(
                        id = id,
                        provider = provider,
                        name = name,
                        isFolder = obj.optBoolean("isFolder", false),
                        size = obj.optLong("size", 0L).coerceAtLeast(0L),
                        savedAt = obj.optLong("savedAt", 0L).coerceAtLeast(0L),
                        targetFolderId = obj.optString("targetFolderId", "0"),
                        targetFolderLabel = obj.optString("targetFolderLabel", "全部文件"),
                        sourceLinkId = obj.optString("sourceLinkId"),
                        sourceTitle = obj.optString("sourceTitle"),
                        etag = obj.optString("etag"),
                        thumbnail = obj.optString("thumbnail"),
                        fromCloud = obj.optBoolean("fromCloud", false),
                    ),
                )
            }
            return output.sortedByDescending { it.savedAt }.take(MAX_TRANSFERRED_ITEMS)
        }

        private fun readStringList(array: JSONArray?): List<String> {
            if (array == null) return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) list += value
            }
            return list
        }
    }
}
