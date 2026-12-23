package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class Ed2kProgress(
    val bytesRead: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
)

data class Ed2kResult(
    val file: PanFile,
    val link: String = "",
    val hash: String = "",
    val size: Long = file.size,
    val error: String = "",
) {
    val succeeded: Boolean get() = error.isBlank() && link.isNotBlank()
}

/**
 * 115 网盘标准 eD2k 链接流式生成器（9,728,000 字节分块 + RFC 1320 MD4）。
 * 全程流式读取、不落盘，内存占用恒定，支持协程取消与实时速率回调。
 */
object Ed2kGenerator {
    const val CHUNK_SIZE = 9_728_000
    private val EMPTY_MD4_BYTES: ByteArray = Md4.digest(ByteArray(0))

    private val streamClient by lazy {
        Http.client.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    fun formatLink(fileName: String, size: Long, hashHexUpper: String): String {
        val cleanName = fileName
            .replace('|', '_')
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
            .ifBlank { "file" }
        return "ed2k://|file|$cleanName|${size.coerceAtLeast(0L)}|${hashHexUpper.uppercase()}|/"
    }

    fun computeHash(bytes: ByteArray): String =
        ByteArrayInputStream(bytes).use { computeHash(it) { _, _ -> } }

    /**
     * 按 eMule 规范计算输入流的 ED2K 哈希（大写 32 位十六进制）：
     * - 0 字节：直接返回空串 MD4（`31D6CFE0D16AE931B73C59D7E0C089C0`）。
     * - `< 9,728,000` 字节：直接返回该单块 MD4。
     * - `== N * 9,728,000`（`N >= 1`）：末尾追加空块 MD4 后拼接做第二次 MD4。
     * - 其他多块：拼接所有分块 MD4 后做第二次 MD4。
     */
    fun computeHash(
        input: InputStream,
        checkActive: () -> Unit = {},
        onProgress: (bytesRead: Long, bytesPerSecond: Long) -> Unit = { _, _ -> },
    ): String {
        val chunkMd4 = Md4()
        val hashList = ByteArrayOutputStream(64)
        val buffer = ByteArray(64 * 1024)
        var chunkBytes = 0
        var totalRead = 0L
        var chunkCount = 0
        val startNs = System.nanoTime()
        var lastReportNs = startNs

        while (true) {
            checkActive()
            val toRead = minOf(buffer.size, CHUNK_SIZE - chunkBytes)
            val n = input.read(buffer, 0, toRead)
            if (n < 0) break
            if (n == 0) continue
            chunkMd4.update(buffer, 0, n)
            chunkBytes += n
            totalRead += n
            if (chunkBytes == CHUNK_SIZE) {
                hashList.write(chunkMd4.digest())
                chunkCount += 1
                chunkBytes = 0
            }
            val nowNs = System.nanoTime()
            if (nowNs - lastReportNs >= 200_000_000L) {
                val elapsedSec = ((nowNs - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
                onProgress(totalRead, (totalRead / elapsedSec).toLong())
                lastReportNs = nowNs
            }
        }

        val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
        onProgress(totalRead, (totalRead / elapsedSec).toLong())

        if (totalRead == 0L) return Md4.toHexUpper(EMPTY_MD4_BYTES)
        if (chunkCount == 0) {
            return Md4.toHexUpper(chunkMd4.digest())
        }
        if (chunkBytes > 0) {
            hashList.write(chunkMd4.digest())
        } else {
            // eMule 规范：文件长度恰好是 9,728,000 整数倍时追加一个空块 MD4。
            hashList.write(EMPTY_MD4_BYTES)
        }
        return Md4.toHexUpper(Md4.digest(hashList.toByteArray()))
    }

    suspend fun generate(
        file: PanFile,
        filesBackend: Pan115FileBackend,
        http: Pan115HttpClient,
        onProgress: (Ed2kProgress) -> Unit = {},
    ): Ed2kResult = withContext(Dispatchers.IO) {
        if (file.isFolder) {
            return@withContext Ed2kResult(file = file, error = "文件夹不支持生成 ED2K")
        }
        try {
            val urls = filesBackend.directDownloadUrls(file)
            val url = urls.firstOrNull()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: throw ApiException("未获取到 115 下载直链")
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept-Encoding", "identity")
            http.downloadHeaders().forEach { (k, v) -> if (v.isNotEmpty()) reqBuilder.header(k, v) }

            val (hashHex, realSize) = CancellableHttp.use(streamClient.newCall(reqBuilder.build())) { res, job ->
                if (!res.isSuccessful) {
                    throw ApiException("读取 115 文件流失败（HTTP ${res.code}）")
                }
                val body = res.body ?: throw ApiException("115 文件流为空")
                val expectedTotal = if (file.size > 0L) file.size else body.contentLength().coerceAtLeast(0L)
                var readTotal = 0L
                val hash = body.byteStream().use { stream ->
                    computeHash(
                        input = stream,
                        checkActive = { job.ensureActive() },
                        onProgress = { bytes, speed ->
                            readTotal = bytes
                            onProgress(Ed2kProgress(bytesRead = bytes, totalBytes = expectedTotal, bytesPerSecond = speed))
                        },
                    )
                }
                hash to (if (file.size > 0L) file.size else readTotal)
            }
            Ed2kResult(
                file = file,
                link = formatLink(file.name, realSize, hashHex),
                hash = hashHex,
                size = realSize,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Ed2kResult(file = file, error = error.message?.takeIf { it.isNotBlank() } ?: "生成 ED2K 失败")
        }
    }
}
