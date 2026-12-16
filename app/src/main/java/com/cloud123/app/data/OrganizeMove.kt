package com.cloud123.app.data

import com.cloud123.app.core.OrganizeHistoryStore
import com.cloud123.app.core.OrganizeNaming
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 整理前校验扫描快照，移动后再次校验；不以失败回滚覆盖用户的后续变动。 */
internal object OrganizeMove {
    suspend fun apply(file: PanFile, targetParent: String, targetName: String, api: OrganizeRestore.Gateway,
        chain: List<String>, checkpoint: (OrganizeHistoryStore.Row) -> Unit): Boolean {
        currentCoroutineContext().ensureActive()
        OrganizeNaming.requireOutput(targetName)
        require(targetParent.isNotBlank()) { "整理目标目录无效" }
        val current = api.info(file.id) ?: error("文件已不存在，请重新扫描")
        val sameFileVersion = file.isFolder || (
            current.size == file.size && current.etag == file.etag &&
                (file.etag.isNotBlank() || current.modifiedAt == file.modifiedAt)
            )
        require(current.id == file.id && !current.trashed && current.isFolder == file.isFolder &&
            current.name == file.name && current.parentId == file.parentId && sameFileVersion) {
            "文件已被移动、改名或替换内容，请重新扫描；未覆盖后续修改"
        }
        if (current.parentId == targetParent && current.name == targetName) return false
        if (current.isFolder && current.parentId != targetParent) FolderMoveGuard.check(current.id, targetParent, api::info)
        val siblings = api.list(targetParent)
        require(siblings.none { it.id != file.id && it.name == targetName }) { "目标目录已有同名项目，未覆盖" }
        if (targetParent != current.parentId) require(siblings.none { it.id != file.id && it.name == current.name }) { "目标目录有同名中间名称，未移动" }
        currentCoroutineContext().ensureActive()
        checkpoint(OrganizeHistoryStore.Row(file.id, file.name, targetName, file.isFolder, file.parentId, targetParent, chain))
        currentCoroutineContext().ensureActive()
        if (targetParent != current.parentId) api.move(file.id, targetParent)
        if (targetName != current.name) {
            val moved = api.info(file.id) ?: error("移动后文件状态尚未确认，保留日志，请先核对")
            require(moved.id == file.id && moved.isFolder == file.isFolder && !moved.trashed && moved.name == current.name && moved.parentId == targetParent) { "移动后文件状态已变化，未继续改名；保留日志供核对" }
            require(api.list(targetParent).none { it.id != file.id && it.name == targetName }) { "目标名称已被占用，移动记录保留，未继续改名" }
            api.rename(file.id, targetName)
        }
        return true
    }
}
