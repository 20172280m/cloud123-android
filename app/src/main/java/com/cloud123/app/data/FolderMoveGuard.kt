package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 移动前按ID遍历目标祖先，不能把目录放进自己；不完整/循环路径不得当安全目标。 */
internal object FolderMoveGuard {
    suspend fun check(sourceId: String, targetParent: String, info: suspend (String) -> PanFile?) {
        require(sourceId.isNotBlank() && sourceId != "0" && targetParent.isNotBlank()) { "目录移动参数无效" }
        var parent = targetParent
        val seen = mutableSetOf<String>()
        while (parent != "0") {
            currentCoroutineContext().ensureActive()
            require(parent != sourceId) { "不能把目录移动到自身或子目录中" }
            require(parent.isNotBlank() && seen.size < 128 && seen.add(parent)) { "目标祖先目录循环、层级过深或不完整，未移动" }
            val folder = info(parent) ?: error("无法确认目标祖先目录，未移动")
            require(folder.id == parent && folder.isFolder && !folder.trashed) { "目标祖先不是可用目录，未移动" }
            parent = folder.parentId
        }
    }
}
