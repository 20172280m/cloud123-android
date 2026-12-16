package com.cloud123.app.data

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 上传前完整枚举，深度/文件数检查不通过时不创建任何云端目录。 */
object FolderUploadPlanner {
    const val MAX_DEPTH = 32
    const val MAX_FILES = 10_000
    const val MAX_DIRECTORIES = 10_000
    data class Node<T>(val source: T, val name: String, val directory: Boolean)
    data class Plan<T>(val folders: List<List<String>>, val files: List<Pair<List<String>, T>>)
    suspend fun <T> scan(
        root: Node<T>,
        directoryConcurrency: Int = 1,
        children: suspend (T) -> List<Node<T>>,
    ): Plan<T> {
        require(directoryConcurrency in 1..8) { "目录扫描并发数无效" }
        require(root.directory && root.name.isNotBlank() && root.name.length <= 4096 && root.name !in setOf(".", "..") && root.name.none { it == '/' || it == '\\' || it.isISOControl() }) { "无法读取所选文件夹" }
        val folders = mutableListOf<List<String>>()
        val files = mutableListOf<Pair<List<String>, T>>()
        val queue = java.util.ArrayDeque<Pair<List<String>,Node<T>>>()
        val seen = mutableSetOf<T>()
        queue.add(listOf(root.name) to root)
        while(queue.isNotEmpty()) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val batch = ArrayList<Pair<List<String>, Node<T>>>(directoryConcurrency)
            repeat(directoryConcurrency) { if (queue.isNotEmpty()) batch += queue.removeFirst() }
            for ((path, node) in batch) {
                require(path.size <= MAX_DEPTH) { "文件夹层级超过 $MAX_DEPTH 层" }
                require(seen.add(node.source)) { "发现重复或循环文件夹，已停止扫描" }
                folders += path
                require(folders.size <= MAX_DIRECTORIES) { "目录数量超过 $MAX_DIRECTORIES 个" }
            }
            // Read sibling directories concurrently, but process their results in queue order so
            // duplicate detection and the exported seed remain deterministic.
            val expanded = coroutineScope {
                batch.map { (_, node) -> async { children(node.source) } }.awaitAll()
            }
            for ((index, entry) in batch.withIndex()) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val (path, _) = entry
                val siblings = mutableSetOf<String>()
                for (child in expanded[index]) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    require(child.name.isNotBlank() && child.name.length <= 4096 && '/' !in child.name && '\\' !in child.name && child.name.none { it.isISOControl() } && child.name !in listOf(".","..")) { "文件名无效：${child.name}" }
                    require(siblings.add(child.name)) { "所选文件夹内存在重名项目：${child.name}" }
                    if (child.directory) queue.add(path+child.name to child)
                    else { files += path to child.source; require(files.size <= MAX_FILES) { "文件数量超过 $MAX_FILES 个" } }
                }
            }
        }
        return Plan(folders,files)
    }
}
