package com.cloud123.app.ui.files

import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey

/** Bounded, per-account one-hour cache for visited cloud folders. */
internal class FolderListingCache(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
    private val maxFolders: Int = DEFAULT_MAX_FOLDERS,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
) {
    data class Key(
        val account: String,
        val folderId: String,
        val sortKey: SortKey,
        val ascending: Boolean,
        val filter: FileTypeFilter?,
        val keyword: String,
    )

    data class Snapshot(val files: List<PanFile>, val hasMore: Boolean, val nextPage: Int)

    private data class Entry(val snapshot: Snapshot, val savedAt: Long)
    private val entries = LinkedHashMap<Key, Entry>(16, 0.75f, true)

    init { require(ttlMillis > 0 && maxFolders > 0 && maxFiles > 0) }

    @Synchronized
    fun get(key: Key): Snapshot? {
        val entry = entries[key] ?: return null
        val age = nowMillis() - entry.savedAt
        if (age < 0 || age >= ttlMillis) {
            entries.remove(key)
            return null
        }
        return entry.snapshot.copy(files = entry.snapshot.files.toList())
    }

    @Synchronized
    fun put(key: Key, snapshot: Snapshot) {
        require(snapshot.nextPage >= 1)
        if (snapshot.files.size > maxFiles) {
            entries.remove(key)
            return
        }
        // Recursive size stats have their own TTL and must not inherit a newer list TTL.
        val stableFiles = snapshot.files.map {
            it.copy(folderSize = null, folderFileCount = null, folderDirCount = null)
        }
        entries[key] = Entry(snapshot.copy(files = stableFiles), nowMillis())
        trim()
    }

    @Synchronized
    fun invalidateAccount(account: String) {
        entries.keys.removeAll { it.account == account }
    }

    @Synchronized
    fun invalidate(key: Key) { entries.remove(key) }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun size(): Int = entries.size

    private fun trim() {
        while (entries.size > maxFolders || entries.values.sumOf { it.snapshot.files.size } > maxFiles) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    companion object {
        const val DEFAULT_TTL_MILLIS = 60L * 60L * 1000L
        private const val DEFAULT_MAX_FOLDERS = 48
        private const val DEFAULT_MAX_FILES = 6000
    }
}

internal object FolderListingStore {
    val cache = FolderListingCache()
}
