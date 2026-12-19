package com.cloud123.app.data

import com.cloud123.app.core.OrganizeHistoryStore
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 还原只接管日志中已知的原/目标状态；用户再次移动或改名的文件保持不动且保留日志。 */
internal object OrganizeRestore {
    enum class State { ALREADY, RESTORE, CHANGED }
    fun state(row: OrganizeHistoryStore.Row, info: PanFile): State {
        if (info.id != row.fileId || info.isFolder != row.isFolder) return State.CHANGED
        val renameOnlyLegacy = row.sourceParentId.isBlank() && row.targetParentId.isBlank()
        val original = info.name == row.originalName && (renameOnlyLegacy || info.parentId == row.sourceParentId)
        val organized = info.name == row.targetName && (renameOnlyLegacy || info.parentId == row.targetParentId)
        // Move can succeed while the following rename fails or its reply is lost. The journal
        // records both parents, so the old name in the target folder is a known intermediate state.
        val movedBeforeRename = row.sourceParentId.isNotBlank() && row.targetParentId.isNotBlank() &&
            row.sourceParentId != row.targetParentId && info.name == row.originalName &&
            info.parentId == row.targetParentId
        return when {
            original && !info.trashed -> State.ALREADY
            original || organized || movedBeforeRename -> State.RESTORE
            else -> State.CHANGED
        }
    }

    /** 纯业务接口供合成测试注入；生产仍通过同一个 FileApi 调用服务端。 */
    interface Gateway {
        suspend fun info(id: String): PanFile?
        suspend fun list(parent: String): List<PanFile>
        suspend fun recover(id: String)
        suspend fun mkdir(parent: String, name: String): String
        suspend fun move(id: String, parent: String)
        suspend fun rename(id: String, name: String)
    }
    fun gateway(api: CloudFileBackend): Gateway {
        val auth = com.cloud123.app.AppGraph.auth
        val token = auth.requireToken()
        fun check() = auth.ensureCurrent(token)
        return object : Gateway {
            override suspend fun info(id: String): PanFile? { check(); return api.info(id).also { check() } }
            override suspend fun list(parent: String): List<PanFile> { check(); return api.listAll(parent).also { check() } }
            override suspend fun recover(id: String) { check(); api.restore(listOf(id)); check() }
            override suspend fun mkdir(parent: String, name: String): String { check(); return api.mkdir(parent, name).also { check() } }
            override suspend fun move(id: String, parent: String) { check(); api.move(listOf(id), parent); check() }
            override suspend fun rename(id: String, name: String) { check(); api.rename(id, name); check() }
        }
    }
    suspend fun restore(row: OrganizeHistoryStore.Row, api: CloudFileBackend, checkpoint: (OrganizeHistoryStore.Row) -> Unit = {}): State =
        restore(row, gateway(api), checkpoint)

    suspend fun restore(row: OrganizeHistoryStore.Row, api: Gateway, checkpoint: (OrganizeHistoryStore.Row) -> Unit = {}): State {
        currentCoroutineContext().ensureActive()
        var info = api.info(row.fileId) ?: error("云端查不到文件 ${row.originalName}")
        val initial = state(row, info)
        if (initial != State.RESTORE) return initial
        var parent = row.sourceParentId
        if (parent.isNotBlank() && parent != "0") {
            var folder = api.info(parent)
            if (folder?.trashed == true) {
                api.recover(parent)
                folder = api.info(parent) ?: error("原目录恢复后暂不可见，请重试")
            }
            if (folder == null) {
                require(row.sourceChain.isNotEmpty()) { "原目录已删除，旧日志没有重建路径" }
                parent = ensureChain(row.sourceChain, api)
            } else require(folder.isFolder && !folder.trashed) { "原位置不是可用目录" }
        }
        if (info.trashed) {
            // 先恢复回收站条目，再重新读取实际位置，不能假定服务端仍放在原父目录。
            api.recover(row.fileId)
            info = api.info(row.fileId) ?: error("文件恢复后暂不可见，请重试")
            require(!info.trashed) { "文件尚未移出回收站，请重试" }
            if (state(row, info) == State.CHANGED) return State.CHANGED
        }
        // 目录恢复/重建可能耗时；写入前重新核对文件，而不是沿用最初快照。
        val latest = api.info(row.fileId) ?: error("还原前文件暂不可见，保留记录")
        require(!latest.trashed && latest.id == info.id && latest.isFolder == row.isFolder && latest.name == info.name && latest.parentId == info.parentId) { "还原前文件状态已变化，未覆盖后续修改" }
        info = latest
        val target = parent.ifBlank { info.parentId }
        if (info.isFolder && target != info.parentId) FolderMoveGuard.check(info.id, target, api::info)
        val siblings = api.list(target)
        require(siblings.none { it.id != info.id && it.name == row.originalName }) { "原目录有同名文件，未覆盖：${row.originalName}" }
        if (parent.isNotBlank() && parent != row.sourceParentId) {
            // 新建路径的 ID 必须先写回日志；否则移动成功/改名失败后重试会误判成外部改动。
            checkpoint(row.copy(sourceParentId = parent))
        }
        if (target != info.parentId) {
            // 移动接口可能不允许目标目录存在同名的当前名称，也不能覆盖它。
            require(siblings.none { it.id != info.id && it.name == info.name }) { "目标目录已有同名文件，未移动" }
            api.move(info.id, target)
        }
        if (info.name != row.originalName) {
            val moved = api.info(info.id) ?: error("还原移动后的状态尚未确认，请先核对云端")
            require(!moved.trashed && moved.id == row.fileId && moved.name == info.name && moved.parentId == target && moved.isFolder == row.isFolder) { "还原移动后文件已变化，未继续改名；记录保留" }
            if (target != info.parentId) {
                // 本次移动已确认，剩余操作只需在原目录改名。记录这一对，允许改名失败后安全重试。
                checkpoint(row.copy(sourceParentId = target, targetParentId = target))
            }
            require(api.list(target).none { it.id != info.id && it.name == row.originalName }) { "原名已被占用，未继续改名；记录保留" }
            api.rename(info.id, row.originalName)
        }
        return State.RESTORE
    }

    private suspend fun ensureChain(chain: List<String>, api: Gateway): String {
        require(chain.size in 1..32 && chain.all { it.isNotBlank() && it != "." && it != ".." && '/' !in it && '\\' !in it }) { "原目录重建路径无效" }
        var parent = "0"
        for (name in chain) {
            val matches = api.list(parent).filter { it.name == name }
            require(matches.size <= 1 && matches.none { !it.isFolder }) { "原路径存在同名冲突：$name" }
            parent = matches.singleOrNull()?.id ?: api.mkdir(parent, name)
        }
        return parent
    }

    /** 在任何云端写操作之前保存原目录路径；读取失败则停止，不生成不可还原的移动。 */
    suspend fun sourceChain(parentId: String, api: CloudFileBackend): List<String> {
        if (parentId.isBlank() || parentId == "0") return emptyList()
        val seen = mutableSetOf<String>()
        val names = mutableListOf<String>()
        var id = parentId
        while (id != "0") {
            require(id.isNotBlank() && seen.add(id) && names.size < 32) { "原目录层级异常或超过32层" }
            val folder = api.info(id) ?: error("无法读取原目录，未开始移动")
            require(folder.isFolder && !folder.trashed) { "原目录不可用，未开始移动" }
            names += folder.name
            id = folder.parentId
        }
        return names.asReversed()
    }
}
