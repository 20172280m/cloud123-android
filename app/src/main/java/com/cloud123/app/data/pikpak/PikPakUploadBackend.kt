package com.cloud123.app.data.pikpak

import android.content.Context
import android.net.Uri
import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.PikPakConfig
import io.github.nihildigit.pikpak.PikPakHash
import io.github.nihildigit.pikpak.upload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.RawSource
import kotlinx.io.asSource
import kotlinx.io.buffered
import java.io.File

/** PikPak 上传后端：直接复用 pikpak-kotlin 的 GCID 哈希、秒传与阿里云 OSS 分片直传。 */
class PikPakUploadBackend(
    private val auth: PikPakAuthRepository,
) {
    suspend fun upload(
        context: Context,
        uri: Uri,
        name: String,
        size: Long,
        parentId: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit,
    ): String = try {
        require(size >= 0L) { "上传文件大小无效：$size" }
        val openSource: () -> RawSource = {
            if (uri.scheme == "file") {
                File(uri.path ?: error("上传文件路径无效")).inputStream().asSource()
            } else {
                (context.contentResolver.openInputStream(uri) ?: error("无法读取上传文件：$name")).asSource()
            }
        }
        val gcid = withContext(Dispatchers.IO) {
            openSource().buffered().use { buffered ->
                PikPakHash.fromSource(buffered, size)
            }
        }
        val result = auth.client().upload(
            parentId = PikPakConfig.toApiParentId(parentId),
            name = name,
            size = size,
            gcid = gcid,
            open = openSource,
            onProgress = { uploaded -> onProgress(uploaded, size) },
        )
        if (result.instantUpload) onProgress(size, size)
        result.fileId
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }
}
