package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 保险箱：解锁返回目录 id，锁定无 body；列表复用 file/list。 */
class SafeBoxApi(private val client: OpenApiClient) {
    suspend fun unlock(password: String): Long {
        val data = client.post(
            "/restful/goapi/v1/file/safe_box/auth/unlockbox",
            buildJsonObject { put("password", password) },
        ) ?: throw ApiException("解锁失败")
        val id = data.longAny("fileId", "fileID", "FileId")
        if (id <= 0) throw ApiException("解锁失败：未返回保险箱目录")
        return id
    }

    suspend fun lock() {
        client.post("/restful/goapi/v1/file/safe_box/auth/lock", buildJsonObject { })
    }
}
