package com.cloud123.app.data

import com.cloud123.app.model.PanFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 请求前后都可以安全核对的改名操作；不把用户后续改名或移动覆盖掉。 */
internal object RenameOperations {
    interface Gateway {
        suspend fun info(id: String): PanFile?
        suspend fun siblings(parent: String): List<PanFile>
        suspend fun rename(id: String, name: String)
    }
    fun gateway(api: CloudFileBackend): Gateway {
        val auth = com.cloud123.app.AppGraph.auth
        val token = auth.requireToken()
        return object : Gateway {
            override suspend fun info(id: String): PanFile? {
                auth.ensureCurrent(token)
                return api.info(id).also { auth.ensureCurrent(token) }
            }
            override suspend fun siblings(parent: String): List<PanFile> {
                auth.ensureCurrent(token)
                return api.listAll(parent).also { auth.ensureCurrent(token) }
            }
            override suspend fun rename(id: String, name: String) {
                auth.ensureCurrent(token)
                api.rename(id, name)
                auth.ensureCurrent(token)
            }
        }
    }
    private fun validName(name: String) {
        require(name.isNotBlank() && name !in setOf(".", "..") && name.length <= 255 && name.none { it in "/\\:*?\"<>|" || it.isISOControl() }) { "文件名称无效" }
    }
    suspend fun apply(item: RenameHistoryItem, api: Gateway, expected: PanFile? = null, checkpoint: () -> Unit) {
        currentCoroutineContext().ensureActive()
        validName(item.newName)
        val info = api.info(item.id) ?: error("文件已不存在，请刷新后重试")
        require(!info.trashed && (item.parentId.isBlank() || info.parentId == item.parentId)) { "文件已移动或进入回收站，未改名" }
        expected?.let { snapshot ->
            require(snapshot.id == info.id && snapshot.isFolder == info.isFolder &&
                snapshot.parentId == info.parentId && (snapshot.isFolder ||
                    info.size == snapshot.size && info.etag == snapshot.etag &&
                    (snapshot.etag.isNotBlank() || info.modifiedAt == snapshot.modifiedAt))) {
                "文件自预览后已被替换或修改，请刷新改名预览后重试"
            }
        }
        require(info.name == item.oldName || info.name == item.newName) { "文件已被再次改名，未覆盖" }
        if (info.name == item.newName) return
        require(api.siblings(info.parentId).none { it.id != item.id && it.name == item.newName }) { "目录中已有同名项目，未覆盖" }
        currentCoroutineContext().ensureActive()
        checkpoint()
        currentCoroutineContext().ensureActive()
        api.rename(item.id, item.newName)
    }
    suspend fun restore(item: RenameHistoryItem, api: Gateway) {
        currentCoroutineContext().ensureActive()
        validName(item.oldName)
        val info = api.info(item.id) ?: error("文件已不存在")
        require(!info.trashed && (item.parentId.isBlank() || info.parentId == item.parentId)) { "文件已移动或进入回收站，请先手动核对" }
        if (info.name == item.oldName) return
        require(info.name == item.newName) { "文件已被再次改名，保留记录且不覆盖" }
        require(api.siblings(info.parentId).none { it.id != item.id && it.name == item.oldName }) { "原名已被其他文件占用，未覆盖" }
        api.rename(item.id, item.oldName)
    }
}
