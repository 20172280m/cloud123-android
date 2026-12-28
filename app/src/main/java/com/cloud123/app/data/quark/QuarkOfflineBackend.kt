package com.cloud123.app.data.quark

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudOfflineBackend
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineTask

/**
 * 夸克网盘离线下载占位实现：
 * 夸克公开网页/PC 协议（drive-pc.quark.cn）暂未提供免签名的磁力离线提交接口，
 * 按真实可行性诚实提示，避免发出必然 404/失败的请求。
 */
class QuarkOfflineBackend : CloudOfflineBackend {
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
        const val UNSUPPORTED_MSG = "夸克网盘网页协议暂不支持磁力离线下载，请使用夸克官方客户端或切换至 123/光鸭/115/PikPak"
    }
}
