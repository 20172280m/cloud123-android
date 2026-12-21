package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 文件清理扫描结果：分类给出可删项，删除只进回收站。 */
data class CleanupReport(
    val scannedFiles: Int,
    val scannedFolders: Int,
    val totalSize: Long,
    val emptyFolders: List<PanFile>,
    val duplicateExtras: List<PanFile>,
    val zeroByteFiles: List<PanFile>,
    val truncated: Boolean,
)

/** 纯分类逻辑（可单测）：entries 为 (文件, 相对路径)。 */
object CleanupClassifier {
    fun classify(entries: List<Pair<PanFile, String>>, truncated: Boolean = false): CleanupReport {
        val files = entries.filter { !it.first.isFolder }
        val folders = entries.filter { it.first.isFolder }
        // 空目录：其路径下没有任何文件或系统目录；只报最上层，子空目录随父级一起进回收站，
        // 避免父子同批删除时服务端因父级已删而整批报错
        val filePaths = files.map { it.second }
        val systemFolderPaths = folders.filter { it.first.isSystem }.map { it.second }
        // 扫描被截断时文件清单不全，空目录判定不可靠，宁可不报也不能误删
        val emptyPaths = if (truncated) emptyList() else folders.filter { (folder, path) ->
            !folder.isSystem &&
                filePaths.none { it.startsWith("$path/") } &&
                systemFolderPaths.none { it == path || it.startsWith("$path/") }
        }
        val emptyPathSet = emptyPaths.map { it.second }
        val emptyFolders = emptyPaths.filter { (_, path) ->
            emptyPathSet.none { other -> other != path && path.startsWith("$other/") }
        }.map { it.first }
        // 重复文件：同 etag 同大小保留路径最短一份，其余为多余副本
        val duplicateExtras = files
            .filter { it.first.etag.isNotBlank() && it.first.size > 0 }
            .groupBy { it.first.etag.lowercase() to it.first.size }
            .values.filter { it.size > 1 }
            .flatMap { group -> group.sortedBy { it.second.length }.drop(1) }
            .map { it.first }
        val zeroByte = files.filter { it.first.size == 0L }.map { it.first }
        return CleanupReport(
            scannedFiles = files.size,
            scannedFolders = folders.count { !it.first.isSystem },
            totalSize = files.sumOf { it.first.size },
            emptyFolders = emptyFolders,
            duplicateExtras = duplicateExtras,
            zeroByteFiles = zeroByte,
            truncated = truncated,
        )
    }
}

class CleanupScanner(private val files: CloudFileBackend) {
    suspend fun scan(rootId: String, onProgress: (Int) -> Unit = {}): CleanupReport = withContext(Dispatchers.IO) {
        val entries = mutableListOf<Pair<PanFile, String>>()
        val visited = HashSet<String>().apply { add(rootId) }
        var truncated = false
        suspend fun walk(parentId: String, prefix: String, depth: Int) {
            if (depth > 24 || entries.size >= MAX_ENTRIES) {
                truncated = true
                return
            }
            for (item in files.listAll(parentId)) {
                if (entries.size >= MAX_ENTRIES) {
                    truncated = true
                    return
                }
                val path = if (prefix.isEmpty()) item.name else "$prefix/${item.name}"
                entries += item to path
                if (entries.size % 200 == 0) onProgress(entries.size)
                if (item.isFolder) {
                    if (item.isSystem) continue
                    if (!visited.add(item.id)) {
                        truncated = true
                        continue
                    }
                    walk(item.id, path, depth + 1)
                }
            }
        }
        walk(rootId, "", 0)
        onProgress(entries.size)
        CleanupClassifier.classify(entries, truncated)
    }

    companion object {
        const val MAX_ENTRIES = 20_000
    }
}
