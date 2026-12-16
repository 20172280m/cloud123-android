package com.cloud123.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.model.PanFile
import org.json.JSONArray
import org.json.JSONObject

data class FavoriteEntry(
    val fileId: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val parentId: String,
    val note: String,
    val favoritedAt: Long,
    val groupId: String = "",
)

data class TagRecord(
    val id: String,
    val name: String,
    val color: String,
    val createdAt: Long,
)

data class TaggedFile(
    val fileId: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val parentId: String,
    val tagIds: List<String>,
)

/** 收藏 / 标签 / 文件备注：本机关联云端 fileId，不修改云端目录。全部落在一个 JSON。 */
object LocalLibraryStore {
    private const val PREFS = "local_library"
    private const val KEY = "data"
    private lateinit var prefs: android.content.SharedPreferences

    var revision: Int by mutableStateOf(0)
        private set

    var storageError: String by mutableStateOf("")
        private set
    private var readFailure = ""
    private var savedRaw: String? = null

    private var favorites: MutableList<FavoriteEntry> = mutableListOf()
    private var favoriteGroupDefs: MutableList<FavoriteGroup> = mutableListOf()
    private var tags: MutableList<TagRecord> = mutableListOf()
    private var tagged: MutableList<TaggedFile> = mutableListOf()
    private var notes: MutableMap<String, String> = mutableMapOf()

    fun init(context: Context) {
        prefs = com.cloud123.app.core.AccountStorage.preferences(context.applicationContext, PREFS)
        load()
    }

    fun favorites(): List<FavoriteEntry> {
        revision
        return favorites.sortedWith(compareByDescending<FavoriteEntry> { it.isFolder }.thenByDescending { it.favoritedAt })
    }

    fun isFavorite(fileId: String): Boolean = favorites.any { it.fileId == fileId }

    fun favoriteGroups(): List<FavoriteGroup> {
        revision
        return favoriteGroupDefs.sortedWith(compareBy<FavoriteGroup> { it.createdAt }.thenBy { it.name })
    }

    fun favoriteGroupTree(): List<FavoriteGroupNode> {
        revision
        return flattenFavoriteGroups(favoriteGroups())
    }

    fun favoriteItem(fileId: String): FavoriteEntry? {
        revision
        return favorites.firstOrNull { it.fileId == fileId }
    }

    fun favoriteStats(): FavoriteStats = favoriteStats(favorites, favoriteGroupDefs.size)

    fun favoriteGroupPath(groupId: String): String {
        revision
        if (groupId.isEmpty()) return "未分组"
        return favoriteGroupPath(favoriteGroups(), groupId).ifEmpty { "未分组" }
    }

    fun addFavorite(file: PanFile, note: String = "", groupId: String = ""): FavoriteAddResult {
        val result = addFavorites(listOf(file), groupId)
        val index = favorites.indexOfFirst { it.fileId == file.id }
        if (index >= 0 && note.isNotEmpty() && favorites[index].note.isEmpty()) {
            favorites[index] = favorites[index].copy(note = note.trim())
            persist()
        }
        return result
    }

    /** 批量收藏：已收藏的条目只有显式给了分组才改归属，不刷新收藏时间与备注。 */
    fun addFavorites(files: List<PanFile>, groupId: String = ""): FavoriteAddResult {
        if (files.isEmpty()) return FavoriteAddResult(0, 0)
        val validGroup = groupId.takeIf { id -> id.isEmpty() || favoriteGroupDefs.any { it.id == id } }.orEmpty()
        var added = 0
        var moved = 0
        for (file in files) {
            val index = favorites.indexOfFirst { it.fileId == file.id }
            if (index < 0) {
                favorites += FavoriteEntry(
                    fileId = file.id,
                    name = file.name,
                    isFolder = file.isFolder,
                    size = file.size,
                    parentId = file.parentId,
                    note = "",
                    favoritedAt = System.currentTimeMillis(),
                    groupId = validGroup,
                )
                added++
            } else if (validGroup.isNotEmpty() && favorites[index].groupId != validGroup) {
                favorites[index] = favorites[index].copy(groupId = validGroup)
                moved++
            }
        }
        persist()
        return FavoriteAddResult(added, moved)
    }

    fun removeFavorite(fileId: String) {
        favorites.removeAll { it.fileId == fileId }
        persist()
    }

    fun removeFavorites(fileIds: Collection<String>) {
        if (fileIds.isEmpty()) return
        favorites.removeAll { it.fileId in fileIds }
        persist()
    }

    fun moveFavorites(fileIds: Collection<String>, groupId: String) {
        if (fileIds.isEmpty()) return
        val target = groupId.takeIf { id -> id.isEmpty() || favoriteGroupDefs.any { it.id == id } }
            ?: throw IllegalArgumentException("分组不存在")
        favorites = favorites.map {
            if (it.fileId in fileIds && it.groupId != target) it.copy(groupId = target) else it
        }.toMutableList()
        persist()
    }

    fun createFavoriteGroup(name: String, parentId: String = ""): FavoriteGroup {
        val clean = normalizeFavoriteGroupName(name)
        val parent = if (parentId.isEmpty()) null else favoriteGroupDefs.firstOrNull { it.id == parentId }
            ?: throw IllegalArgumentException("上级分组不存在")
        if (parent != null && favoriteGroupDepth(favoriteGroups(), parent.id) >= FAVORITE_GROUP_MAX_DEPTH) {
            throw IllegalArgumentException("最多支持 $FAVORITE_GROUP_MAX_DEPTH 层分组")
        }
        val names = favoriteGroupNames(favoriteGroupDefs, parentId)
        val error = favoriteGroupNameError(clean, names)
        if (error.isNotEmpty()) throw IllegalArgumentException(error)
        val now = System.currentTimeMillis()
        val id = now.toString(36) + "-" + (favoriteGroupDefs.size + 1)
        val group = FavoriteGroup(id, clean, parentId, now)
        favoriteGroupDefs += group
        persist()
        return group
    }

    fun renameFavoriteGroup(id: String, name: String): FavoriteGroup {
        val index = favoriteGroupDefs.indexOfFirst { it.id == id }
        if (index < 0) throw IllegalArgumentException("分组不存在")
        val current = favoriteGroupDefs[index]
        val clean = normalizeFavoriteGroupName(name)
        val error = favoriteGroupNameError(
            clean,
            favoriteGroupNames(favoriteGroupDefs, current.parentId, excludeId = id),
        )
        if (error.isNotEmpty()) throw IllegalArgumentException(error)
        val next = current.copy(name = clean)
        favoriteGroupDefs[index] = next
        persist()
        return next
    }

    /** 删除分组：子分组上提一级，组内收藏移交给上级分组（顶层移入未分组）。 */
    fun deleteFavoriteGroup(id: String) {
        val removed = favoriteGroupDefs.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("分组不存在")
        val inherit = removed.parentId
        favoriteGroupDefs = favoriteGroupDefs.filterNot { it.id == id }.map {
            if (it.parentId == id) it.copy(parentId = inherit) else it
        }.toMutableList()
        favorites = favorites.map {
            if (it.groupId == id) it.copy(groupId = inherit) else it
        }.toMutableList()
        persist()
    }

    /** 用最新云端元数据刷新收藏快照；文件已删除时保留快照，由列表标注失效。 */
    fun refreshFavoriteMetadata(files: List<PanFile>): Boolean {
        if (files.isEmpty()) return false
        val byId = files.associateBy { it.id }
        var changed = false
        favorites = favorites.map { item ->
            val fresh = byId[item.fileId] ?: return@map item
            if (item.name != fresh.name || item.isFolder != fresh.isFolder ||
                item.size != fresh.size || item.parentId != fresh.parentId
            ) {
                changed = true
                item.copy(name = fresh.name, isFolder = fresh.isFolder, size = fresh.size, parentId = fresh.parentId)
            } else item
        }.toMutableList()
        if (changed) persist()
        return changed
    }

    fun favoriteNote(fileId: String): String = favorites.firstOrNull { it.fileId == fileId }?.note.orEmpty()

    fun setFavoriteNote(fileId: String, note: String) {
        val index = favorites.indexOfFirst { it.fileId == fileId }
        if (index < 0) return
        favorites[index] = favorites[index].copy(note = note.trim().take(FAVORITE_NOTE_MAX_LENGTH))
        persist()
    }

    fun tags(): List<TagRecord> {
        revision
        return tags.sortedBy { it.createdAt }
    }

    fun createTag(name: String, color: String): TagRecord {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        require(clean.isNotEmpty()) { "请输入标签名称" }
        require(!clean.contains('#')) { "标签名称不能包含 #" }
        require(tags.none { it.name.equals(clean, ignoreCase = true) }) { "已存在同名标签" }
        val tag = TagRecord(System.currentTimeMillis().toString(36) + tags.size, clean, color, System.currentTimeMillis())
        tags += tag
        persist()
        return tag
    }

    fun deleteTag(tagId: String) {
        tags.removeAll { it.id == tagId }
        tagged.indices.forEach { index ->
            val item = tagged[index]
            if (tagId in item.tagIds) tagged[index] = item.copy(tagIds = item.tagIds - tagId)
        }
        tagged.removeAll { it.tagIds.isEmpty() }
        persist()
    }

    fun taggedFiles(): List<TaggedFile> {
        revision
        return tagged.toList()
    }

    fun tagsOf(fileId: String): List<TagRecord> {
        revision
        val ids = tagged.firstOrNull { it.fileId == fileId }?.tagIds.orEmpty()
        return ids.mapNotNull { id -> tags.firstOrNull { it.id == id } }
    }

    fun toggleTag(file: PanFile, tagId: String) {
        val index = tagged.indexOfFirst { it.fileId == file.id }
        if (index < 0) {
            tagged += TaggedFile(file.id, file.name, file.isFolder, file.size, file.parentId, listOf(tagId))
        } else {
            val item = tagged[index]
            val next = if (tagId in item.tagIds) item.tagIds - tagId else item.tagIds + tagId
            if (next.isEmpty()) tagged.removeAt(index) else tagged[index] = item.copy(tagIds = next)
        }
        persist()
    }

    fun toggleTagForFiles(files: List<PanFile>, tagId: String) {
        if (files.isEmpty()) return
        val all = files.all { file -> tagsOf(file.id).any { it.id == tagId } }
        files.forEach { file ->
            val has = tagsOf(file.id).any { it.id == tagId }
            if (all && has) toggleTag(file, tagId) else if (!all && !has) toggleTag(file, tagId)
        }
    }

    fun note(fileId: String): String {
        revision
        return notes[fileId].orEmpty()
    }

    fun setNote(fileId: String, text: String) {
        if (text.isBlank()) notes.remove(fileId) else notes[fileId] = text.trim()
        persist()
    }

    private fun load() {
        storageError = ""; readFailure = ""
        savedRaw = try { prefs.getString(KEY, null) } catch (error: Exception) {
            readFailure = "收藏/备注库读取失败，原数据保留，禁止覆盖：${error.message}"
            storageError = readFailure
            null
        }
        loadRaw(savedRaw)
    }

    private fun loadRaw(raw: String?) {
        favorites = mutableListOf()
        favoriteGroupDefs = mutableListOf()
        tags = mutableListOf()
        tagged = mutableListOf()
        notes = mutableMapOf()
        if (raw == null) { revision++; return }
        val result = runCatching {
            require(raw.toByteArray(Charsets.UTF_8).size <= BackupStore.MAX_BACKUP_BYTES) { "本地库超过32MiB上限" }
            BackupValidation.validate(PREFS, KEY, raw)
            val root = JSONObject(raw)
            val groupArray = root.optJSONArray("favoriteGroups") ?: JSONArray()
            for (i in 0 until groupArray.length()) {
                val obj = groupArray.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val name = obj.optString("name")
                if (id.isEmpty() || name.isEmpty()) continue
                favoriteGroupDefs += FavoriteGroup(id, name, obj.optString("parentId"), obj.optLong("createdAt"))
            }
            val knownGroups = favoriteGroupDefs.map { it.id }.toSet()
            favoriteGroupDefs = favoriteGroupDefs.map { group ->
                val parent = group.parentId.takeIf { it in knownGroups && it != group.id }.orEmpty()
                if (parent == group.parentId) group else group.copy(parentId = parent)
            }.toMutableList()
            val favoriteArray = root.optJSONArray("favorites") ?: JSONArray()
            for (i in 0 until favoriteArray.length()) {
                val obj = favoriteArray.optJSONObject(i) ?: continue
                favorites += FavoriteEntry(
                    fileId = obj.optString("fileId"),
                    name = obj.optString("name"),
                    isFolder = obj.optBoolean("isFolder"),
                    size = obj.optLong("size"),
                    parentId = obj.optString("parentId"),
                    note = obj.optString("note"),
                    favoritedAt = obj.optLong("favoritedAt"),
                    groupId = obj.optString("groupId").takeIf { it in knownGroups }.orEmpty(),
                )
            }
            val tagArray = root.optJSONArray("tags") ?: JSONArray()
            for (i in 0 until tagArray.length()) {
                val obj = tagArray.optJSONObject(i) ?: continue
                tags += TagRecord(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    color = obj.optString("color"),
                    createdAt = obj.optLong("createdAt"),
                )
            }
            val taggedArray = root.optJSONArray("tagged") ?: JSONArray()
            for (i in 0 until taggedArray.length()) {
                val obj = taggedArray.optJSONObject(i) ?: continue
                val ids = obj.optJSONArray("tagIds") ?: JSONArray()
                tagged += TaggedFile(
                    fileId = obj.optString("fileId"),
                    name = obj.optString("name"),
                    isFolder = obj.optBoolean("isFolder"),
                    size = obj.optLong("size"),
                    parentId = obj.optString("parentId"),
                    tagIds = (0 until ids.length()).map { ids.optString(it) },
                )
            }
            val noteObj = root.optJSONObject("notes") ?: JSONObject()
            for (key in noteObj.keys()) notes[key] = noteObj.optString(key)
        }
        if (result.isFailure) {
            favorites.clear(); favoriteGroupDefs.clear(); tags.clear(); tagged.clear(); notes.clear()
            readFailure = "收藏/备注库损坏，原数据保留，禁止覆盖；请从备份恢复：${result.exceptionOrNull()?.message}"
            storageError = readFailure
        }
        revision++
    }

    private fun persist() {
        if (readFailure.isNotEmpty()) {
            loadRaw(savedRaw)
            storageError = readFailure
            return
        }
        val root = JSONObject()
        root.put("favoriteGroups", JSONArray().also { array ->
            favoriteGroupDefs.forEach { group ->
                array.put(JSONObject().apply {
                    put("id", group.id); put("name", group.name)
                    put("parentId", group.parentId); put("createdAt", group.createdAt)
                })
            }
        })
        root.put("favorites", JSONArray().also { array ->
            favorites.forEach { item ->
                array.put(JSONObject().apply {
                    put("fileId", item.fileId); put("name", item.name); put("isFolder", item.isFolder)
                    put("size", item.size); put("parentId", item.parentId); put("note", item.note)
                    put("favoritedAt", item.favoritedAt); put("groupId", item.groupId)
                })
            }
        })
        root.put("tags", JSONArray().also { array ->
            tags.forEach { tag ->
                array.put(JSONObject().apply {
                    put("id", tag.id); put("name", tag.name); put("color", tag.color); put("createdAt", tag.createdAt)
                })
            }
        })
        root.put("tagged", JSONArray().also { array ->
            tagged.forEach { item ->
                array.put(JSONObject().apply {
                    put("fileId", item.fileId); put("name", item.name); put("isFolder", item.isFolder)
                    put("size", item.size); put("parentId", item.parentId)
                    put("tagIds", JSONArray(item.tagIds))
                })
            }
        })
        root.put("notes", JSONObject().also { obj -> notes.forEach { (key, value) -> obj.put(key, value) } })
        val text = root.toString()
        val result = runCatching {
            require(text.toByteArray(Charsets.UTF_8).size <= BackupStore.MAX_BACKUP_BYTES) { "本地库超过32MiB存储上限" }
            BackupValidation.validate(PREFS, KEY, text)
            check(prefs.edit().putString(KEY, text).commit()) { "收藏/备注库保存失败，请检查设备存储" }
        }
        if (result.isFailure) {
            // SharedPreferences的内存更新可先于磁盘失败；恢复旧内存与原偏好值，不把失败显示成已保存。
            val previous = savedRaw
            val editor = prefs.edit()
            if (previous == null) editor.remove(KEY) else editor.putString(KEY, previous)
            val rollback = runCatching { editor.commit() }.getOrDefault(false)
            loadRaw(previous)
            storageError = "保存失败，未确认本次修改：${result.exceptionOrNull()?.message}" + if (rollback) "" else "；旧数据回写也未确认，请保留备份"
            if (!rollback) readFailure = storageError
        } else {
            savedRaw = text; storageError = ""; revision++
        }
    }
}
