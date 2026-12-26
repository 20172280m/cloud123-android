package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask

/** 百度网盘离线下载占位实现：按产品决策不接入百度离线下载。 */
class BaiduOfflineBackend : CloudOfflineBackend {
    override suspend fun listAll(): List<OfflineTask> = emptyList()

    override suspend fun resolve(url: String): OfflineApi.Resolved =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun resolveTorrent(fileName: String, bytes: ByteArray): OfflineApi.Resolved =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun submit(resourceId: String, fileIds: List<String>) =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun submitToFolder(resourceId: String, fileIds: List<String>, targetParentId: String) =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun abort(ids: List<String>) =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun retry(ids: List<String>) =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun remove(ids: List<String>) =
        throw ApiException(UNSUPPORTED_MSG)

    override suspend fun removeByStatus(statuses: List<Int>) =
        throw ApiException(UNSUPPORTED_MSG)

    override fun clearPendingSubmit(resourceId: String): Boolean = false

    private companion object {
        const val UNSUPPORTED_MSG = "百度网盘暂不支持离线下载"
    }
}
