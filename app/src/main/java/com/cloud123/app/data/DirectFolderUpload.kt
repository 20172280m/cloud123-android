package com.cloud123.app.data

import java.io.File

internal object DirectFolderUpload {
    suspend fun scan(root: File): FolderUploadPlanner.Plan<String> {
        val canonicalRoot = root.canonicalFile
        require(canonicalRoot.isDirectory && canonicalRoot.canRead()) { "无法读取所选文件夹" }
        val directories = mutableMapOf(canonicalRoot.path to canonicalRoot)
        return FolderUploadPlanner.scan(
            FolderUploadPlanner.Node(canonicalRoot.path, canonicalRoot.name.ifBlank { "storage" }, true),
        ) { path ->
            val directory = directories[path] ?: File(path)
            require(directory.isDirectory && directory.canRead()) { "目录无读取权限：${directory.name}" }
            val entries = directory.listFiles() ?: error("无法读取目录：${directory.name}")
            entries.map { entry ->
                val canonical = entry.canonicalFile
                require(canonical.path.startsWith(canonicalRoot.path + File.separator)) { "目录包含指向所选文件夹外部的链接：${entry.name}" }
                require(entry.canRead() && (entry.isDirectory || entry.isFile)) { "无法读取：${entry.name}" }
                if (entry.isDirectory) directories[canonical.path] = canonical
                FolderUploadPlanner.Node(canonical.path, entry.name, entry.isDirectory)
            }
        }
    }
}