package com.cloud123.app.data

import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.CloudProviderStore
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.model.UserProfile

/** 文件服务统一抽象（由 123 FileApi 与 光鸭 GuangyaFileBackend 实现）。 */
interface CloudFileBackend {
    suspend fun livePhotoLink(fileId: String): String
    suspend fun list(
        parentId: String,
        page: Int,
        sortKey: SortKey = SortKey.MODIFIED,
        ascending: Boolean = false,
        filter: FileTypeFilter? = null,
        keyword: String = "",
    ): FilePage

    suspend fun listAll(parentId: String, maxPages: Int = 1000, maxEntries: Int = 20_000): List<PanFile>
    suspend fun browseFolders(parentId: String, page: Int): FolderBrowser.Page
    suspend fun mkdir(parentId: String, name: String): String
    suspend fun copyBatch(files: List<PanFile>, targetParentId: String)
    suspend fun rename(fileId: String, name: String)
    suspend fun trash(fileId: String) = trash(listOf(fileId))
    suspend fun trash(fileIds: List<String>)
    suspend fun move(fileIds: List<String>, targetParentId: String)
    suspend fun trashList(page: Int): FilePage
    suspend fun restore(fileIds: List<String>)
    suspend fun deleteForever(fileIds: List<String>, vCode: String = "")
    suspend fun clearTrash(vCode: String = "")
    suspend fun info(fileId: String): PanFile?
    suspend fun filesByIds(fileIds: List<String>): List<PanFile>
    suspend fun enableDirectLink(fileId: String)
    suspend fun disableDirectLink(fileId: String)
    suspend fun shortDirectLink(fileId: String): String
    suspend fun folderStats(fileId: String): FolderStats
    suspend fun directDownloadUrls(file: PanFile): List<String>
}

interface CloudUserBackend {
    suspend fun logout()
    suspend fun profile(): UserProfile
    suspend fun modifyNickname(nickname: String)
    suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String)
    suspend fun sendPasswordCode(passport: String, validate: String)
    suspend fun resetPassword(passport: String, password: String, vcode: String)
    suspend fun sendMailCode(mail: String, type: Int)
    suspend fun updateEmail(mail: String, mailCode: String, type: Int)
    suspend fun modifyPassportGate(): ModifyPassportGate
    suspend fun identifyProfile(): IdentifyProfile
    suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String)
}

interface CloudShareBackend {
    suspend fun list(cursor: String = "", keyword: String = "", limit: Int = ShareApi.PAGE_LIMIT): SharePage
    suspend fun enrichStats(record: ShareRecord): ShareRecord = record
    suspend fun resolveShareTypes(records: List<ShareRecord>): Map<String, Boolean> = emptyMap()
    suspend fun cancel(shareId: String)
    suspend fun create(name: String, fileIds: List<String>, password: String): String
    suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        onResult: ((ShareResultItem) -> Unit)? = null,
    ): List<ShareResultItem>
    /** 带有效期的批量分享创建（expirationDays = -1 表示永久有效，默认退回原实现）。 */
    suspend fun createSharesForFilesWithExpiry(
        files: List<PanFile>,
        expirationDays: Int,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        onResult: ((ShareResultItem) -> Unit)? = null,
    ): List<ShareResultItem> = createSharesForFiles(files, onProgress, onResult)
    suspend fun listAll(keyword: String = ""): SharesFetchResult
}

interface CloudSharedLinkBackend {
    fun isSavePending(shareKey: String, account: String = AccountStorage.namespace): Boolean
    fun clearSavePending(shareKey: String, account: String = AccountStorage.namespace): Boolean
    suspend fun info(ref: SharedLinkRef): SharedLinkInfo
    suspend fun list(ref: SharedLinkRef, parentFileId: String = "0", page: Int = 1, limit: Int = 100): SharedLinkPage
    suspend fun listAll(ref: SharedLinkRef, parentFileId: String = "0"): List<SharedLinkFile>
    suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile>
    suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile>
    suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String = "0",
        account: String = AccountStorage.namespace,
    ): String
    suspend fun awaitSave(taskId: String)

    val supportsCloudTransferredHistory: Boolean get() = false
    val supportsCloudShareUpdateHistory: Boolean get() = false
    suspend fun fetchCloudTransferred(limit: Int = 100): List<CloudTransferredItem> = emptyList()
    suspend fun fetchCloudShareUpdates(limit: Int = 100): List<CloudShareUpdateRecord> = emptyList()
    suspend fun deleteCloudShareUpdate(cloudRecordId: String) {}
}

interface CloudOfflineBackend {
    suspend fun listAll(): List<OfflineTask>
    suspend fun resolve(url: String): OfflineApi.Resolved
    suspend fun resolveTorrent(fileName: String, bytes: ByteArray): OfflineApi.Resolved
    suspend fun submit(resourceId: String, fileIds: List<String>)
    suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) =
        submit(resourceId, fileIds)
    suspend fun abort(ids: List<String>)
    suspend fun retry(ids: List<String>)
    suspend fun remove(ids: List<String>)
    suspend fun removeByStatus(statuses: List<Int>)
    fun clearPendingSubmit(resourceId: String): Boolean
}

/** 按当前 CloudProviderStore 动态路由到对应网盘实现。 */
class RoutingFileBackend(
    private val providerStore: CloudProviderStore,
    private val cloud123: CloudFileBackend,
    private val guangya: CloudFileBackend,
    private val pan115: CloudFileBackend,
    private val baidu: CloudFileBackend,
    private val pikpak: CloudFileBackend,
    private val quark: CloudFileBackend,
) : CloudFileBackend {
    private fun active() = when (providerStore.current) {
        CloudProvider.CLOUD123 -> cloud123
        CloudProvider.GUANGYA -> guangya
        CloudProvider.PAN115 -> pan115
        CloudProvider.BAIDU -> baidu
        CloudProvider.PIKPAK -> pikpak
        CloudProvider.QUARK -> quark
    }
    override suspend fun livePhotoLink(fileId: String) = active().livePhotoLink(fileId)
    override suspend fun list(parentId: String, page: Int, sortKey: SortKey, ascending: Boolean, filter: FileTypeFilter?, keyword: String) =
        active().list(parentId, page, sortKey, ascending, filter, keyword)
    override suspend fun listAll(parentId: String, maxPages: Int, maxEntries: Int) = active().listAll(parentId, maxPages, maxEntries)
    override suspend fun browseFolders(parentId: String, page: Int) = active().browseFolders(parentId, page)
    override suspend fun mkdir(parentId: String, name: String) = active().mkdir(parentId, name)
    override suspend fun copyBatch(files: List<PanFile>, targetParentId: String) = active().copyBatch(files, targetParentId)
    override suspend fun rename(fileId: String, name: String) = active().rename(fileId, name)
    override suspend fun trash(fileIds: List<String>) = active().trash(fileIds)
    override suspend fun move(fileIds: List<String>, targetParentId: String) = active().move(fileIds, targetParentId)
    override suspend fun trashList(page: Int) = active().trashList(page)
    override suspend fun restore(fileIds: List<String>) = active().restore(fileIds)
    override suspend fun deleteForever(fileIds: List<String>, vCode: String) = active().deleteForever(fileIds, vCode)
    override suspend fun clearTrash(vCode: String) = active().clearTrash(vCode)
    override suspend fun info(fileId: String) = active().info(fileId)
    override suspend fun filesByIds(fileIds: List<String>) = active().filesByIds(fileIds)
    override suspend fun enableDirectLink(fileId: String) = active().enableDirectLink(fileId)
    override suspend fun disableDirectLink(fileId: String) = active().disableDirectLink(fileId)
    override suspend fun shortDirectLink(fileId: String) = active().shortDirectLink(fileId)
    override suspend fun folderStats(fileId: String) = active().folderStats(fileId)
    override suspend fun directDownloadUrls(file: PanFile) = active().directDownloadUrls(file)
}

class RoutingUserBackend(
    private val providerStore: CloudProviderStore,
    private val cloud123: CloudUserBackend,
    private val guangya: CloudUserBackend,
    private val pan115: CloudUserBackend,
    private val baidu: CloudUserBackend,
    private val pikpak: CloudUserBackend,
    private val quark: CloudUserBackend,
) : CloudUserBackend {
    private fun active() = when (providerStore.current) {
        CloudProvider.CLOUD123 -> cloud123
        CloudProvider.GUANGYA -> guangya
        CloudProvider.PAN115 -> pan115
        CloudProvider.BAIDU -> baidu
        CloudProvider.PIKPAK -> pikpak
        CloudProvider.QUARK -> quark
    }
    override suspend fun logout() = active().logout()
    override suspend fun profile() = active().profile()
    override suspend fun modifyNickname(nickname: String) = active().modifyNickname(nickname)
    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String) =
        active().uploadAvatar(data, fileName, contentType)
    override suspend fun sendPasswordCode(passport: String, validate: String) = active().sendPasswordCode(passport, validate)
    override suspend fun resetPassword(passport: String, password: String, vcode: String) = active().resetPassword(passport, password, vcode)
    override suspend fun sendMailCode(mail: String, type: Int) = active().sendMailCode(mail, type)
    override suspend fun updateEmail(mail: String, mailCode: String, type: Int) = active().updateEmail(mail, mailCode, type)
    override suspend fun modifyPassportGate() = active().modifyPassportGate()
    override suspend fun identifyProfile() = active().identifyProfile()
    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String) =
        active().changePassport(oldPassport, newPassport, certName, certNo)
}

class RoutingShareBackend(
    private val providerStore: CloudProviderStore,
    private val cloud123: CloudShareBackend,
    private val guangya: CloudShareBackend,
    private val pan115: CloudShareBackend,
    private val baidu: CloudShareBackend,
    private val pikpak: CloudShareBackend,
    private val quark: CloudShareBackend,
) : CloudShareBackend {
    private fun active() = when (providerStore.current) {
        CloudProvider.CLOUD123 -> cloud123
        CloudProvider.GUANGYA -> guangya
        CloudProvider.PAN115 -> pan115
        CloudProvider.BAIDU -> baidu
        CloudProvider.PIKPAK -> pikpak
        CloudProvider.QUARK -> quark
    }
    override suspend fun list(cursor: String, keyword: String, limit: Int) = active().list(cursor, keyword, limit)
    override suspend fun enrichStats(record: ShareRecord) = active().enrichStats(record)
    override suspend fun resolveShareTypes(records: List<ShareRecord>) = active().resolveShareTypes(records)
    override suspend fun cancel(shareId: String) = active().cancel(shareId)
    override suspend fun create(name: String, fileIds: List<String>, password: String) = active().create(name, fileIds, password)
    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((Int, Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ) = active().createSharesForFiles(files, onProgress, onResult)
    override suspend fun createSharesForFilesWithExpiry(
        files: List<PanFile>,
        expirationDays: Int,
        onProgress: ((Int, Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ) = active().createSharesForFilesWithExpiry(files, expirationDays, onProgress, onResult)
    override suspend fun listAll(keyword: String) = active().listAll(keyword)
}

class RoutingSharedLinkBackend(
    private val providerStore: CloudProviderStore,
    private val cloud123: CloudSharedLinkBackend,
    private val guangya: CloudSharedLinkBackend,
    private val pan115: CloudSharedLinkBackend,
    private val baidu: CloudSharedLinkBackend,
    private val pikpak: CloudSharedLinkBackend,
    private val quark: CloudSharedLinkBackend,
) : CloudSharedLinkBackend {
    private fun active() = when (providerStore.current) {
        CloudProvider.CLOUD123 -> cloud123
        CloudProvider.GUANGYA -> guangya
        CloudProvider.PAN115 -> pan115
        CloudProvider.BAIDU -> baidu
        CloudProvider.PIKPAK -> pikpak
        CloudProvider.QUARK -> quark
    }
    override fun isSavePending(shareKey: String, account: String) = active().isSavePending(shareKey, account)
    override fun clearSavePending(shareKey: String, account: String) = active().clearSavePending(shareKey, account)
    override suspend fun info(ref: SharedLinkRef) = active().info(ref)
    override suspend fun list(ref: SharedLinkRef, parentFileId: String, page: Int, limit: Int) =
        active().list(ref, parentFileId, page, limit)
    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String) = active().listAll(ref, parentFileId)
    override suspend fun searchAll(ref: SharedLinkRef, keyword: String) = active().searchAll(ref, keyword)
    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>) =
        active().normalizeSelection(ref, items)
    override suspend fun save(ref: SharedLinkRef, items: List<SharedLinkFile>, targetParentId: String, account: String) =
        active().save(ref, items, targetParentId, account)
    override suspend fun awaitSave(taskId: String) = active().awaitSave(taskId)
    override val supportsCloudTransferredHistory: Boolean get() = active().supportsCloudTransferredHistory
    override val supportsCloudShareUpdateHistory: Boolean get() = active().supportsCloudShareUpdateHistory
    override suspend fun fetchCloudTransferred(limit: Int) = active().fetchCloudTransferred(limit)
    override suspend fun fetchCloudShareUpdates(limit: Int) = active().fetchCloudShareUpdates(limit)
    override suspend fun deleteCloudShareUpdate(cloudRecordId: String) = active().deleteCloudShareUpdate(cloudRecordId)
}

class RoutingOfflineBackend(
    private val providerStore: CloudProviderStore,
    private val cloud123: CloudOfflineBackend,
    private val guangya: CloudOfflineBackend,
    private val pan115: CloudOfflineBackend,
    private val baidu: CloudOfflineBackend,
    private val pikpak: CloudOfflineBackend,
    private val quark: CloudOfflineBackend,
) : CloudOfflineBackend {
    private fun active() = when (providerStore.current) {
        CloudProvider.CLOUD123 -> cloud123
        CloudProvider.GUANGYA -> guangya
        CloudProvider.PAN115 -> pan115
        CloudProvider.BAIDU -> baidu
        CloudProvider.PIKPAK -> pikpak
        CloudProvider.QUARK -> quark
    }
    override suspend fun listAll() = active().listAll()
    override suspend fun resolve(url: String) = active().resolve(url)
    override suspend fun resolveTorrent(fileName: String, bytes: ByteArray) = active().resolveTorrent(fileName, bytes)
    override suspend fun submit(resourceId: String, fileIds: List<String>) = active().submit(resourceId, fileIds)
    override suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) =
        active().submitToFolder(resourceId, fileIds, targetParentId)
    override suspend fun abort(ids: List<String>) = active().abort(ids)
    override suspend fun retry(ids: List<String>) = active().retry(ids)
    override suspend fun remove(ids: List<String>) = active().remove(ids)
    override suspend fun removeByStatus(statuses: List<Int>) = active().removeByStatus(statuses)
    override fun clearPendingSubmit(resourceId: String) = active().clearPendingSubmit(resourceId)
}
