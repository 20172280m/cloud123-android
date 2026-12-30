package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.WebDavSyncConfig
import com.cloud123.app.core.WebDavSyncConfigStore
import com.cloud123.app.core.WebDavSyncMode
import com.cloud123.app.model.SortKey

/**
 * 123 云盘自带 WebDAV 一键联动辅助器：
 * 直接调用 AppGraph.mounts 与 AppGraph.cloud123Files（绑定 123 独立会话），
 * 因此无论当前前台处于 123 / 光鸭 / 115 / 百度 / PikPak / 夸克 哪个网盘，只要 123 已登录均可联动。
 */
object Cloud123WebDavLinker {
    const val DEFAULT_APP_NAME = "云合备份"
    const val DEFAULT_FOLDER_NAME = "云合备份"

    fun isCloud123LoggedIn(): Boolean =
        AppGraph.cloud123Auth.currentTokenOrNull() != null

    suspend fun loadOverview(): WebdavList {
        require(isCloud123LoggedIn()) { "请先登录 123 云盘后再联动其 WebDAV" }
        return AppGraph.mounts.list()
    }

    /** 将已有 123 读写 WebDAV 账号直接绑定到备份同步配置。 */
    fun buildConfigForAccount(
        overview: WebdavList,
        account: WebdavAccount,
        keepCount: Int = WebDavSyncConfigStore.load()?.keepCount ?: WebDavSyncConfig.DEFAULT_KEEP_COUNT,
        autoBackup: Boolean = WebDavSyncConfigStore.load()?.autoBackup ?: false,
    ): WebDavSyncConfig {
        require(overview.serverAddress.isNotBlank() && overview.passport.isNotBlank()) {
            "123 云盘未返回 WebDAV 服务地址或账号"
        }
        require(account.permission == 1) {
            "「${account.app}」是只读账号，无法上传备份；请选择读写账号或新建专属账号"
        }
        require(account.password.isNotBlank()) {
            "「${account.app}」未返回密码，请在「管理 123 WebDAV 挂载」中重新查看或新建"
        }
        val remoteDir = if (account.folderId == 0L) WebDavSyncConfig.DEFAULT_REMOTE_DIR else "/"
        return WebDavSyncConfig(
            mode = WebDavSyncMode.CLOUD123,
            serverUrl = overview.serverAddress,
            username = overview.passport,
            password = account.password,
            remoteDir = remoteDir,
            cloud123AccountId = account.id,
            cloud123AppName = account.app,
            cloud123FolderPath = account.filePath,
            autoBackup = autoBackup,
            keepCount = keepCount,
        )
    }

    /**
     * 一键在 123 云盘根目录查找或创建「云合备份」文件夹，并复用或创建对应的读写 WebDAV 账号，
     * 最后保存为备份同步配置。
     */
    suspend fun createOrReuseDedicatedAccount(
        appName: String = DEFAULT_APP_NAME,
        folderName: String = DEFAULT_FOLDER_NAME,
    ): WebDavSyncConfig {
        require(isCloud123LoggedIn()) { "请先登录 123 云盘后再联动其 WebDAV" }
        val overview = AppGraph.mounts.list()
        if (overview.serverAddress.isBlank() || overview.passport.isBlank()) {
            throw ApiException("123 云盘未返回 WebDAV 服务地址或账号，请确认账号支持 WebDAV")
        }

        val folderId = findOrCreateRootFolder(folderName)
        val existingWritable = overview.accounts.firstOrNull {
            it.permission == 1 && it.password.isNotBlank() && it.folderId == folderId
        }
        val target = existingWritable ?: AppGraph.mounts.create(appName, folderId, permission = 1)
        val refreshed = if (existingWritable != null) overview else runCatching { AppGraph.mounts.list() }.getOrDefault(overview)
        val config = buildConfigForAccount(refreshed, target)
        WebDavSyncConfigStore.save(config)
        return config
    }

    private suspend fun findOrCreateRootFolder(folderName: String): Long {
        var page = 1
        repeat(10) {
            val result = AppGraph.cloud123Files.list(
                parentId = "0",
                page = page,
                sortKey = SortKey.MODIFIED,
                ascending = false,
                keyword = folderName,
            )
            val match = result.files.firstOrNull {
                it.isFolder && !it.trashed && it.name == folderName && (it.parentId.isEmpty() || it.parentId == "0")
            }
            if (match != null) {
                return match.id.toLongOrNull()?.takeIf { it > 0L }
                    ?: throw ApiException("根目录「$folderName」ID 无效")
            }
            if (!result.hasMore) return@repeat
            page = result.nextPage
        }
        val created = AppGraph.cloud123Files.mkdir("0", folderName)
        return created.toLongOrNull()?.takeIf { it > 0L }
            ?: throw ApiException("创建「$folderName」目录失败")
    }
}
