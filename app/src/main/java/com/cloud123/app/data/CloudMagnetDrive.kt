package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.MagnetFolder
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.core.validCloudFileId
import com.cloud123.app.model.PanFile

// 播放浮层每次关闭都会销毁，待确认任务和文件索引应与应用而非浮层同寿命。
internal val cloudMagnetPlayback by lazy {
    val index = java.io.File(AppGraph.appContext.noBackupFilesDir, "magnet-roots-v1.json")
    MagnetPlayback(::CloudMagnetDrive, replays = MagnetReplayStore(index))
}

internal fun magnetAccount(provider: CloudProvider): String? {
    if (AppGraph.authFor(provider).state.value !is AuthState.LoggedIn) return null
    return AppGraph.verifiedNamespace(provider)?.takeUnless { it.isBlank() || it == "guest" }
}

internal class CloudMagnetDrive(override val provider: CloudProvider) : MagnetDrive {
    private val namespace = magnetAccount(provider) ?: error("请先登录并验证账号")
    override val folder: MagnetFolder = ResourceSourcePrefs.magnetFolder(provider, namespace)
    private val files = AppGraph.filesFor(provider)

    override fun checkAccount() {
        check(magnetAccount(provider) == namespace) { "账号已变化，请重新选择" }
        check(validCloudFileId(folder.id, provider, rootAllowed = true)) { "请重新选择离线目录" }
    }

    override suspend fun tasks(taskId: String): List<OfflineTask> = when (provider) {
        CloudProvider.PIKPAK -> AppGraph.pikpakOffline.listTasks(taskId)
        CloudProvider.GUANGYA -> AppGraph.guangyaOffline.listTasks()
        CloudProvider.PAN115 -> AppGraph.pan115Offline.listTasks()
        else -> error("该网盘不支持磁力播放")
    }

    override suspend fun submit(magnet: String): MagnetTicket = when (provider) {
        CloudProvider.PIKPAK -> AppGraph.pikpakOffline.submitTracked(magnet, folder.id)
        CloudProvider.GUANGYA -> AppGraph.guangyaOffline.submitTracked(magnet, folder.id)
        CloudProvider.PAN115 -> {
            AppGraph.pan115Offline.submitToFolder(magnet, emptyList(), folder.id)
            MagnetTicket() // 115 tasks are keyed by info_hash.
        }
        else -> error("该网盘不支持磁力播放")
    }

    override suspend fun info(id: String) = files.info(id)
    override suspend fun children(parentId: String) = files.listAll(parentId, maxPages = 8, maxEntries = 2000)
    override suspend fun resolve(file: PanFile, siblings: List<PanFile>) =
        MediaSourceRepository.resolve(file, file.parentId, provider, siblings)
}
