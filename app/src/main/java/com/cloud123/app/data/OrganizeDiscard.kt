package com.cloud123.app.data

import com.cloud123.app.core.OrganizeHistoryStore
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 仅执行用户确认的扫描快照，先记录还原信息，后移入回收站，绝不永久删除。 */
internal object OrganizeDiscard {
    suspend fun apply(file: PanFile, chain: List<String>, info: suspend (String) -> PanFile?, trash: suspend (String) -> Unit,
        checkpoint: (OrganizeHistoryStore.Row) -> Unit) {
        currentCoroutineContext().ensureActive()
        require(!file.isFolder && !OrganizeScanPolicy.video(file.name)) { "后缀清理不处理目录或视频" }
        val current = info(file.id) ?: error("清理前文件不存在，请重新扫描")
        require(current.id == file.id && !current.isFolder && !current.trashed && current.name == file.name && current.parentId == file.parentId && current.size == file.size && current.etag == file.etag) { "清理前文件已被修改或移动，未移入回收站" }
        checkpoint(OrganizeHistoryStore.Row(file.id, file.name, file.name, false, file.parentId, file.parentId, chain))
        currentCoroutineContext().ensureActive()
        trash(file.id)
    }
}
