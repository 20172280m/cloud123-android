package com.cloud123.app.data

import com.cloud123.app.model.PanFile

/** 收藏分组：最多三层，父级为空表示顶层。 */
data class FavoriteGroup(
    val id: String,
    val name: String,
    val parentId: String,
    val createdAt: Long,
)

/** 分组树前序展开项。 */
data class FavoriteGroupNode(
    val group: FavoriteGroup,
    val depth: Int,
    val path: String,
)

data class FavoriteStats(
    val total: Int,
    val folderCount: Int,
    val fileCount: Int,
    val totalBytes: Long,
    val groupCount: Int,
)

/** 已收藏文件夹的目录统计快照（来自 FolderSizeStore 缓存或云端 folderStats 接口）。 */
data class FavoriteFolderStats(
    val size: Long,
    val fileCount: Long?,
    val dirCount: Long?,
)

/** 收藏夹汇总展示模型：合并文件夹内含文件数与体积，避免仅收藏文件夹时文件数总显示 0。 */
data class FavoriteDisplayStats(
    val total: Int,
    val groupCount: Int,
    val folderCount: Int,
    val directFileCount: Int,
    val containedFileCount: Long,
    val containedDirCount: Long,
    val totalBytes: Long,
    val foldersWithStats: Int,
    val foldersWithCounts: Int,
) {
    val pendingFolderCount: Int get() = (folderCount - foldersWithStats).coerceAtLeast(0)
    val totalFileCount: Long get() = directFileCount.toLong() + containedFileCount
    val hasFolderCounts: Boolean get() = foldersWithCounts > 0
}

data class FavoriteAddResult(
    val added: Int,
    val moved: Int,
)

enum class FavoriteSortKey(val label: String) {
    TIME("收藏时间"),
    NAME("名称"),
    SIZE("大小"),
}

data class FavoriteSort(
    val key: FavoriteSortKey = FavoriteSortKey.TIME,
    val ascending: Boolean = false,
)

const val FAVORITE_FILTER_ALL = "*"
const val UNGROUPED_GROUP_ID = ""
const val FAVORITE_GROUP_MAX_DEPTH = 3
const val FAVORITE_GROUP_NAME_MAX_LENGTH = 30
const val FAVORITE_NOTE_MAX_LENGTH = 500
const val FAVORITE_RECENT_LIMIT = 8

private val RESERVED_GROUP_NAMES = setOf("全部", "最近收藏", "未分组")

fun normalizeFavoriteGroupName(raw: String): String = raw.trim().replace(Regex("\\s+"), " ")

fun favoriteGroupNameError(
    name: String,
    otherNames: List<String>,
    maxLength: Int = FAVORITE_GROUP_NAME_MAX_LENGTH,
): String {
    if (name.isEmpty()) return "请输入分组名称"
    if (name.length > maxLength) return "分组名称不能超过 $maxLength 个字符"
    if (name in RESERVED_GROUP_NAMES) return "「$name」是固定筛选项，请换一个名称"
    if (otherNames.any { it.equals(name, ignoreCase = true) }) return "已存在同名分组"
    return ""
}

fun favoriteGroupNames(groups: List<FavoriteGroup>, parentId: String, excludeId: String = ""): List<String> =
    groups.filter { it.id != excludeId && it.parentId == parentId }.map { it.name }

fun favoriteGroupPath(groups: List<FavoriteGroup>, groupId: String): String {
    if (groupId.isEmpty()) return ""
    val byId = groups.associateBy { it.id }
    val names = mutableListOf<String>()
    var current = byId[groupId]
    var guard = 0
    while (current != null && guard < FAVORITE_GROUP_MAX_DEPTH + 1) {
        names.add(0, current.name)
        current = if (current.parentId.isNotEmpty()) byId[current.parentId] else null
        guard++
    }
    return names.joinToString(" / ")
}

fun favoriteGroupDepth(groups: List<FavoriteGroup>, groupId: String): Int {
    val byId = groups.associateBy { it.id }
    var depth = 1
    var current = byId[groupId]
    var guard = 0
    while (current != null && current.parentId.isNotEmpty() && guard < FAVORITE_GROUP_MAX_DEPTH + 1) {
        depth++
        current = byId[current.parentId]
        guard++
    }
    return depth
}

fun flattenFavoriteGroups(groups: List<FavoriteGroup>): List<FavoriteGroupNode> {
    val byParent = mutableMapOf<String, MutableList<FavoriteGroup>>()
    val known = groups.map { it.id }.toSet()
    val parentOf = groups.associate { it.id to it.parentId }
    for (group in groups) {
        var parent = if (group.parentId in known && group.parentId != group.id) group.parentId else ""
        val visited = mutableSetOf(group.id)
        var cursor = parent
        while (cursor.isNotEmpty()) {
            if (!visited.add(cursor)) {
                parent = ""
                break
            }
            cursor = parentOf[cursor].orEmpty()
        }
        byParent.getOrPut(parent) { mutableListOf() }.add(group)
    }
    val output = mutableListOf<FavoriteGroupNode>()
    fun walk(parentId: String, depth: Int) {
        val children = byParent[parentId] ?: return
        children.sortWith(compareBy<FavoriteGroup> { it.createdAt }.thenBy { it.name })
        for (child in children) {
            output += FavoriteGroupNode(child, depth, favoriteGroupPath(groups, child.id))
            walk(child.id, depth + 1)
        }
    }
    walk("", 1)
    return output
}

fun favoriteMatches(item: FavoriteEntry, keyword: String): Boolean {
    val target = keyword.trim()
    if (target.isEmpty()) return true
    return item.name.contains(target, ignoreCase = true) || item.note.contains(target, ignoreCase = true)
}

fun favoriteStats(items: List<FavoriteEntry>, groupCount: Int): FavoriteStats {
    var folders = 0
    var files = 0
    var bytes = 0L
    for (item in items) {
        if (item.isFolder) {
            folders++
        } else {
            files++
            if (item.size > 0) bytes += item.size
        }
    }
    return FavoriteStats(items.size, folders, files, bytes, groupCount)
}

fun favoriteGroupUsage(items: List<FavoriteEntry>, groupId: String): Int =
    items.count { it.groupId == groupId }

fun favoriteDisplayStats(
    items: List<FavoriteEntry>,
    groupCount: Int,
    folderStats: Map<String, FavoriteFolderStats>,
): FavoriteDisplayStats {
    var folders = 0
    var directFiles = 0
    var containedFiles = 0L
    var containedDirs = 0L
    var bytes = 0L
    var withStats = 0
    var withCounts = 0
    for (item in items) {
        if (item.isFolder) {
            folders++
            val stats = folderStats[item.fileId]
            if (stats != null) {
                withStats++
                if (stats.size > 0L) bytes += stats.size
                if (stats.fileCount != null) {
                    withCounts++
                    containedFiles += stats.fileCount.coerceAtLeast(0L)
                }
                if (stats.dirCount != null) {
                    containedDirs += stats.dirCount.coerceAtLeast(0L)
                }
            }
        } else {
            directFiles++
            if (item.size > 0L) bytes += item.size
        }
    }
    return FavoriteDisplayStats(
        total = items.size,
        groupCount = groupCount,
        folderCount = folders,
        directFileCount = directFiles,
        containedFileCount = containedFiles,
        containedDirCount = containedDirs,
        totalBytes = bytes,
        foldersWithStats = withStats,
        foldersWithCounts = withCounts,
    )
}

fun sortFavorites(
    items: List<FavoriteEntry>,
    sort: FavoriteSort,
    folderStats: Map<String, FavoriteFolderStats> = emptyMap(),
): List<FavoriteEntry> {
    fun sizeOf(entry: FavoriteEntry): Long =
        if (entry.isFolder) folderStats[entry.fileId]?.size ?: entry.size else entry.size
    return items.sortedWith { left, right ->
        if (left.isFolder != right.isFolder) {
            return@sortedWith if (left.isFolder) -1 else 1
        }
        var result = when (sort.key) {
            FavoriteSortKey.NAME -> left.name.compareTo(right.name, ignoreCase = true)
            FavoriteSortKey.SIZE -> sizeOf(left).compareTo(sizeOf(right))
            FavoriteSortKey.TIME -> left.favoritedAt.compareTo(right.favoritedAt)
        }
        if (result == 0) result = left.name.compareTo(right.name, ignoreCase = true)
        if (sort.ascending) result else -result
    }
}

fun recentFavorites(items: List<FavoriteEntry>, limit: Int = FAVORITE_RECENT_LIMIT): List<FavoriteEntry> {
    if (limit <= 0 || items.isEmpty()) return emptyList()
    return items.sortedByDescending { it.favoritedAt }.take(limit)
}

/** 分组筛选作用域：自身 + 全部后代；未分组只含空 groupId。 */
fun favoriteGroupScope(groups: List<FavoriteGroup>, groupId: String): Set<String> {
    val scope = mutableSetOf(groupId)
    if (groupId.isEmpty()) return scope
    val children = groups.groupBy { it.parentId }
    val queue = ArrayDeque<String>().apply { add(groupId) }
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        for (child in children[current].orEmpty()) {
            if (scope.add(child.id)) queue.add(child.id)
        }
    }
    return scope
}


/** 失效收藏的占位文件：只用本机快照渲染，不发起网络请求。 */
fun favoriteSnapshotFile(item: FavoriteEntry): PanFile = PanFile(
    id = item.fileId,
    name = item.name,
    isFolder = item.isFolder,
    size = item.size,
    downloadSize = item.size,
    modifiedAt = 0,
    createdAt = 0,
    isSystem = false,
    parentId = item.parentId,
    etag = "",
    s3KeyFlag = "",
    downloadUrl = "",
    thumbnail = "",
    directLink = 0,
    liveSize = 0,
    liveLink = "",
)
