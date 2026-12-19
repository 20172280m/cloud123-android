package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.core.Http
import com.cloud123.app.core.OrganizeNaming
import com.cloud123.app.data.guangya.GuangyaFileBackend
import com.cloud123.app.data.guangya.GuangyaMappers
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

private val MD5_HEX_REGEX = Regex("^[0-9a-fA-F]{32}$")
private val MD5_KEY_REGEX = Regex("^(md5|file_?md5|content_?md5|res(?:ource)?_?md5|etag)$", RegexOption.IGNORE_CASE)
private val URL_EXTRACT_KEYS = listOf(
    "downloadUrl",
    "download_url",
    "url",
    "playUrl",
    "play_url",
    "videoUrl",
    "video_url",
)
private const val ZERO_BYTE_MD5 = "d41d8cd98f00b204e9800998ecf8427e"
private const val MAX_CROSS_TRANSFER_ITEMS = 1_000
private const val MAX_CROSS_FOLDER_DEPTH = 32
private const val MEMORY_CHUNK_LIMIT_BYTES = 4L * 1024 * 1024

enum class GuangyaMd5Source(val label: String) {
    ZERO_BYTE("空文件校验"),
    METADATA("光鸭元数据"),
    DOWNLOAD_HEADER("直链响应头"),
    STREAMED("流式计算"),
}

enum class GuangyaTo123DuplicatePolicy(val apiValue: Int, val label: String) {
    SKIP(0, "跳过重名"),
    RENAME(1, "保留两者"),
}

enum class GuangyaTo123Outcome(val label: String) {
    FAST_HIT("秒传命中"),
    UPLOADED_FALLBACK("流式补传"),
    MISS_NOT_UPLOADED("123 未命中"),
    SKIPPED_DUPLICATE("跳过重名"),
    MISSING_MD5("缺少 MD5"),
    UNKNOWN("结果待核对"),
    FAILED("失败"),
}

data class GuangyaTo123Options(
    val allowStreamHash: Boolean = true,
    val uploadOnMiss: Boolean = false,
    val duplicatePolicy: GuangyaTo123DuplicatePolicy = GuangyaTo123DuplicatePolicy.SKIP,
)

data class GuangyaTo123PlannedFile(
    val relativePath: String,
    val file: PanFile,
)

data class GuangyaTo123Plan(
    val entries: List<GuangyaTo123PlannedFile>,
    val skippedInvalid: Int = 0,
)

data class GuangyaTo123Progress(
    val phase: String,
    val processed: Int,
    val total: Int,
    val currentPath: String = "",
    val streamBytes: Long = 0L,
    val streamTotalBytes: Long = 0L,
)

data class GuangyaTo123ItemResult(
    val path: String,
    val size: Long,
    val md5: String = "",
    val md5Source: GuangyaMd5Source? = null,
    val outcome: GuangyaTo123Outcome,
    val message: String,
    val targetFileId: String = "",
    val sourceFile: PanFile? = null,
)

data class GuangyaTo123Result(
    val total: Int,
    val items: List<GuangyaTo123ItemResult>,
    val resolvedEntries: List<FastlinkEntry> = emptyList(),
    val abortedReason: String = "",
    val cancelled: Boolean = false,
) {
    val fastHitCount: Int get() = items.count { it.outcome == GuangyaTo123Outcome.FAST_HIT }
    val uploadedCount: Int get() = items.count { it.outcome == GuangyaTo123Outcome.UPLOADED_FALLBACK }
    val missCount: Int get() = items.count { it.outcome == GuangyaTo123Outcome.MISS_NOT_UPLOADED }
    val skippedDuplicateCount: Int get() = items.count { it.outcome == GuangyaTo123Outcome.SKIPPED_DUPLICATE }
    val missingMd5Count: Int get() = items.count { it.outcome == GuangyaTo123Outcome.MISSING_MD5 }
    val unknownCount: Int get() = items.count { it.outcome == GuangyaTo123Outcome.UNKNOWN }
    val failedCount: Int get() = items.count { it.outcome == GuangyaTo123Outcome.FAILED }
    val successCount: Int get() = fastHitCount + uploadedCount
}

data class GuangyaDownloadProbeInfo(
    val urls: List<String>,
    val rawPayload: JsonObject? = null,
    val knownSize: Long? = null,
)

data class HeadProbeResult(
    val statusCode: Int,
    val headers: Map<String, String>,
    val contentLength: Long? = null,
)

data class StreamMd5Result(
    val md5Hex: String,
    val size: Long,
    val md5Source: GuangyaMd5Source,
)

interface GuangyaTransferSource {
    suspend fun listAll(folderId: String): List<PanFile>
    suspend fun inspectFileDetailJson(fileId: String): JsonObject?
    suspend fun requestDownloadInfo(file: PanFile): GuangyaDownloadProbeInfo
}

interface GuangyaByteTransport {
    suspend fun head(url: String): HeadProbeResult?
    suspend fun streamAndDigestMd5(
        url: String,
        expectedSize: Long,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
    ): StreamMd5Result

    suspend fun streamTo123Upload(
        url: String,
        size: Long,
        md5Hex: String,
        session: UploadSession,
        onProgress: (bytesSent: Long, totalBytes: Long) -> Unit,
    ): UploadCompleteResult
}

interface Cloud123TransferTarget {
    suspend fun listAll(folderId: String): List<PanFile>
    suspend fun mkdir(parentId: String, name: String): String
    suspend fun requestUpload(
        name: String,
        parentId: String,
        size: Long,
        md5: String,
        duplicate: Int,
        overwriteOnDuplicate: Boolean,
    ): UploadSession
}

interface UploadPartTransportClient {
    suspend fun prepareSingle(session: UploadSession): UploadPartAuth
    suspend fun prepareParts(session: UploadSession, start: Int, end: Int): UploadPartAuth
    suspend fun complete(session: UploadSession, multipart: Boolean): UploadCompleteResult
}

internal class ApiUploadPartTransportClient(
    private val api: UploadApi,
) : UploadPartTransportClient {
    override suspend fun prepareSingle(session: UploadSession): UploadPartAuth = api.prepareSingle(session)
    override suspend fun prepareParts(session: UploadSession, start: Int, end: Int): UploadPartAuth = api.prepareParts(session, start, end)
    override suspend fun complete(session: UploadSession, multipart: Boolean): UploadCompleteResult = api.complete(session, multipart)
}

class GuangyaTo123Transfer(
    private val guangyaSource: GuangyaTransferSource,
    private val target123: Cloud123TransferTarget,
    private val transport: GuangyaByteTransport,
    private val ensure123SessionValid: suspend () -> Unit = {},
) {
    constructor(
        guangyaFiles: GuangyaFileBackend,
        guangyaHttp: GuangyaHttpClient,
        cloud123Files: CloudFileBackend,
        upload123Api: UploadApi,
        ensure123SessionValid: suspend () -> Unit,
        tempDirProvider: () -> File,
        httpClient: OkHttpClient = Http.client,
    ) : this(
        guangyaSource = DefaultGuangyaTransferSource(guangyaFiles, guangyaHttp),
        target123 = DefaultCloud123TransferTarget(cloud123Files, upload123Api),
        transport = OkHttpGuangyaByteTransport(httpClient, ApiUploadPartTransportClient(upload123Api), tempDirProvider),
        ensure123SessionValid = ensure123SessionValid,
    )

    /** 展开选中的光鸭文件/目录，生成 123 导入所需的相对路径清单（不触发写入）。 */
    suspend fun planSelection(targets: List<PanFile>): GuangyaTo123Plan {
        val uniqueRoots = targets.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val entries = mutableListOf<GuangyaTo123PlannedFile>()
        var skippedInvalid = 0
        val visitedFolders = mutableSetOf<String>()

        suspend fun collect(prefix: List<String>, file: PanFile, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (entries.size >= MAX_CROSS_TRANSFER_ITEMS) {
                throw ApiException("单次最多支持跨网盘秒传 $MAX_CROSS_TRANSFER_ITEMS 个文件，请分批选择")
            }
            if (!file.isFolder) {
                val relPath = cleanImportPath((prefix + file.name).joinToString("/"))
                if (relPath == null) {
                    skippedInvalid++
                    return
                }
                entries += GuangyaTo123PlannedFile(relPath, file)
                return
            }
            if (depth >= MAX_CROSS_FOLDER_DEPTH) {
                throw ApiException("文件夹层级超过 $MAX_CROSS_FOLDER_DEPTH 层，已停止扫描")
            }
            if (!visitedFolders.add(file.id)) return
            val nextSeg = sanitizeFolderSegment(file.name)
            if (nextSeg == null) {
                skippedInvalid++
                return
            }
            val nextPrefix = prefix + nextSeg
            val children = guangyaSource.listAll(file.id)
            for (child in children) {
                collect(nextPrefix, child, depth + 1)
            }
        }

        for (root in uniqueRoots) {
            collect(emptyList(), root, 0)
        }
        return GuangyaTo123Plan(entries, skippedInvalid)
    }

    /** 将计划内文件逐一解析 MD5 后尝试 123 秒传（命中直接落库，可选流式算 MD5 与未命中补传）。 */
    suspend fun executePlan(
        plan: GuangyaTo123Plan,
        targetParentId: String,
        options: GuangyaTo123Options,
        requires123Target: Boolean = true,
        onProgress: (GuangyaTo123Progress) -> Unit = {},
    ): GuangyaTo123Result {
        if (requires123Target) {
            ensure123SessionValid()
        }
        val items = mutableListOf<GuangyaTo123ItemResult>()
        val resolvedEntries = mutableListOf<FastlinkEntry>()
        val folderCache = mutableMapOf<Pair<String, String>, String>()
        val loadedParents = mutableSetOf<String>()
        val total = plan.entries.size

        for ((index, planned) in plan.entries.withIndex()) {
            currentCoroutineContext().ensureActive()
            val file = planned.file
            onProgress(
                GuangyaTo123Progress(
                    phase = "正在读取光鸭校验信息",
                    processed = index,
                    total = total,
                    currentPath = planned.relativePath,
                ),
            )
            try {
                val resolved = resolveFileMd5(
                    file = file,
                    relativePath = planned.relativePath,
                    allowStreamHash = options.allowStreamHash,
                    onStreamProgress = { bytesRead, expected ->
                        onProgress(
                            GuangyaTo123Progress(
                                phase = "正在流式计算 MD5",
                                processed = index,
                                total = total,
                                currentPath = planned.relativePath,
                                streamBytes = bytesRead,
                                streamTotalBytes = expected,
                            ),
                        )
                    },
                )
                if (resolved == null) {
                    val hint = if (options.allowStreamHash) {
                        "未能获取光鸭下载直链或有效 MD5"
                    } else {
                        "光鸭仅返回 GCID，未开启流式读取计算 MD5"
                    }
                    items += GuangyaTo123ItemResult(
                        path = planned.relativePath,
                        size = file.size.coerceAtLeast(0L),
                        outcome = GuangyaTo123Outcome.MISSING_MD5,
                        message = hint,
                        sourceFile = file,
                    )
                    continue
                }

                val cleanPath = cleanImportPath(planned.relativePath) ?: planned.relativePath
                resolvedEntries += FastlinkEntry(cleanPath, resolved.md5Hex, resolved.size)

                if (!requires123Target) {
                    items += GuangyaTo123ItemResult(
                        path = cleanPath,
                        size = resolved.size,
                        md5 = resolved.md5Hex,
                        md5Source = resolved.md5Source,
                        outcome = GuangyaTo123Outcome.FAST_HIT,
                        message = "已解析 123 校验信息（${resolved.md5Source.label}）",
                        sourceFile = file,
                    )
                    continue
                }

                ensure123SessionValid()
                val segments = cleanPath.split('/')
                val leafName = segments.last()
                val parentId = ensure123Folders(
                    rootParentId = targetParentId,
                    folderSegments = segments.dropLast(1),
                    folderCache = folderCache,
                    loadedParents = loadedParents,
                )

                onProgress(
                    GuangyaTo123Progress(
                        phase = "正在请求 123 秒传",
                        processed = index,
                        total = total,
                        currentPath = cleanPath,
                    ),
                )

                val session = try {
                    target123.requestUpload(
                        name = leafName,
                        parentId = parentId,
                        size = resolved.size,
                        md5 = resolved.md5Hex,
                        duplicate = options.duplicatePolicy.apiValue,
                        overwriteOnDuplicate = false,
                    )
                } catch (duplicate: ApiException) {
                    if (duplicate.code == 5060 && options.duplicatePolicy == GuangyaTo123DuplicatePolicy.SKIP) {
                        items += GuangyaTo123ItemResult(
                            path = cleanPath,
                            size = resolved.size,
                            md5 = resolved.md5Hex,
                            md5Source = resolved.md5Source,
                            outcome = GuangyaTo123Outcome.SKIPPED_DUPLICATE,
                            message = "123 目标目录已存在同名文件（已跳过）",
                            sourceFile = file,
                        )
                        continue
                    }
                    throw duplicate
                }

                if (session.reuse) {
                    val hasId = session.fileId.isNotBlank()
                    items += GuangyaTo123ItemResult(
                        path = cleanPath,
                        size = resolved.size,
                        md5 = resolved.md5Hex,
                        md5Source = resolved.md5Source,
                        outcome = if (hasId) GuangyaTo123Outcome.FAST_HIT else GuangyaTo123Outcome.UNKNOWN,
                        message = if (hasId) {
                            "123 秒传命中（${resolved.md5Source.label}）"
                        } else {
                            "123 秒传疑似命中但未返回文件 ID，请核对目标目录"
                        },
                        targetFileId = session.fileId,
                        sourceFile = file,
                    )
                    continue
                }

                if (!options.uploadOnMiss) {
                    items += GuangyaTo123ItemResult(
                        path = cleanPath,
                        size = resolved.size,
                        md5 = resolved.md5Hex,
                        md5Source = resolved.md5Source,
                        outcome = GuangyaTo123Outcome.MISS_NOT_UPLOADED,
                        message = "123 云端暂无同文件（未开启流式补传）",
                        sourceFile = file,
                    )
                    continue
                }

                val uploadUrl = if (resolved.size == 0L) {
                    ""
                } else {
                    resolved.downloadUrls.firstOrNull()
                        ?: guangyaSource.requestDownloadInfo(file).urls.firstOrNull()
                        ?: ""
                }
                if (resolved.size > 0L && uploadUrl.isBlank()) {
                    items += GuangyaTo123ItemResult(
                        path = cleanPath,
                        size = resolved.size,
                        md5 = resolved.md5Hex,
                        md5Source = resolved.md5Source,
                        outcome = GuangyaTo123Outcome.FAILED,
                        message = "123 未命中且无法获取光鸭直链进行补传",
                        sourceFile = file,
                    )
                    continue
                }

                onProgress(
                    GuangyaTo123Progress(
                        phase = "123 未命中，流式补传中",
                        processed = index,
                        total = total,
                        currentPath = cleanPath,
                        streamBytes = 0L,
                        streamTotalBytes = resolved.size,
                    ),
                )
                val completeResult = transport.streamTo123Upload(
                    url = uploadUrl,
                    size = resolved.size,
                    md5Hex = resolved.md5Hex,
                    session = session,
                    onProgress = { sent, totalBytes ->
                        onProgress(
                            GuangyaTo123Progress(
                                phase = "123 未命中，流式补传中",
                                processed = index,
                                total = total,
                                currentPath = cleanPath,
                                streamBytes = sent,
                                streamTotalBytes = totalBytes,
                            ),
                        )
                    },
                )
                items += GuangyaTo123ItemResult(
                    path = cleanPath,
                    size = resolved.size,
                    md5 = resolved.md5Hex,
                    md5Source = resolved.md5Source,
                    outcome = GuangyaTo123Outcome.UPLOADED_FALLBACK,
                    message = "123 未命中，已流式上传补全（${resolved.md5Source.label}）",
                    targetFileId = completeResult.fileId,
                    sourceFile = file,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (auth: AuthExpiredException) {
                return GuangyaTo123Result(
                    total = total,
                    items = items,
                    resolvedEntries = resolvedEntries,
                    abortedReason = auth.message ?: "账号登录状态已失效，请重新登录",
                )
            } catch (error: Exception) {
                val unknown = (error is ApiException && fastlinkRequestOutcomeUnknown(error)) ||
                    error is java.net.SocketTimeoutException
                items += GuangyaTo123ItemResult(
                    path = planned.relativePath,
                    size = file.size.coerceAtLeast(0L),
                    outcome = if (unknown) GuangyaTo123Outcome.UNKNOWN else GuangyaTo123Outcome.FAILED,
                    message = if (error is ApiException && error.code == 5061) {
                        "123 账号需要完成实名认证后才能上传"
                    } else {
                        error.message?.takeIf { it.isNotBlank() }
                            ?: if (unknown) "网络超时或服务器结果不明，请核对目标目录" else "处理失败，请稍后重试"
                    },
                    sourceFile = file,
                )
            }
        }

        onProgress(
            GuangyaTo123Progress(
                phase = "处理完成",
                processed = total,
                total = total,
            ),
        )
        return GuangyaTo123Result(
            total = total,
            items = items,
            resolvedEntries = resolvedEntries,
        )
    }

    private data class ResolvedGuangyaFile(
        val md5Hex: String,
        val size: Long,
        val md5Source: GuangyaMd5Source,
        val downloadUrls: List<String>,
    )

    private suspend fun resolveFileMd5(
        file: PanFile,
        relativePath: String,
        allowStreamHash: Boolean,
        onStreamProgress: (Long, Long) -> Unit,
    ): ResolvedGuangyaFile? {
        // 1) 列表行里如果已经带有合法 32 位 MD5（且文件大小已确认 > 0）直接复用
        val directRowMd5 = normalizeMd5Hex(file.etag)
        var resolvedSize = file.size.takeIf { it > 0L }
        if (directRowMd5 != null && resolvedSize != null) {
            return ResolvedGuangyaFile(directRowMd5, resolvedSize, GuangyaMd5Source.METADATA, emptyList())
        }

        // 2) 查询 get_file_detail Raw JSON，提取显式 md5 字段与精确 size
        val detailJson = runCatching { guangyaSource.inspectFileDetailJson(file.id) }
            .onFailure { if (it is CancellationException || it is AuthExpiredException) throw it }
            .getOrNull()
        val detailMd5 = directRowMd5 ?: extractExplicitMd5FromJson(detailJson)
        val detailSize = JsonDeep.findLong(detailJson, listOf("fileSize", "file_size", "size", "resSize", "bytes"))
            ?.takeIf { it >= 0L }
        if (resolvedSize == null && detailSize != null && detailSize > 0L) {
            resolvedSize = detailSize
        }
        if (detailMd5 != null && resolvedSize != null) {
            return ResolvedGuangyaFile(detailMd5, resolvedSize, GuangyaMd5Source.METADATA, emptyList())
        }
        if (file.size == 0L && detailSize == 0L) {
            return ResolvedGuangyaFile(ZERO_BYTE_MD5, 0L, GuangyaMd5Source.ZERO_BYTE, emptyList())
        }

        // 3) 请求下载信息：检查 get_res_download_url Raw JSON 与直链 HTTP HEAD（Content-MD5 / 单片 ETag）
        val downloadInfo = guangyaSource.requestDownloadInfo(file)
        val payloadMd5 = detailMd5 ?: extractExplicitMd5FromJson(downloadInfo.rawPayload)
        if (resolvedSize == null) {
            val probeSize = downloadInfo.knownSize?.takeIf { it >= 0L }
                ?: JsonDeep.findLong(downloadInfo.rawPayload, listOf("fileSize", "file_size", "size", "resSize", "bytes"))
                    ?.takeIf { it >= 0L }
            if (probeSize != null && probeSize > 0L) resolvedSize = probeSize
        }
        if (payloadMd5 != null && resolvedSize != null) {
            return ResolvedGuangyaFile(payloadMd5, resolvedSize, GuangyaMd5Source.METADATA, downloadInfo.urls)
        }

        val urls = downloadInfo.urls
        for (url in urls) {
            currentCoroutineContext().ensureActive()
            val head = transport.head(url)
            if (head != null && head.statusCode in 200..299) {
                if (resolvedSize == null && head.contentLength != null && head.contentLength >= 0L) {
                    resolvedSize = head.contentLength
                }
                val headMd5 = payloadMd5 ?: extractMd5FromHttpHeaders(head.headers)
                if (headMd5 != null && resolvedSize != null) {
                    val source = if (payloadMd5 != null) GuangyaMd5Source.METADATA else GuangyaMd5Source.DOWNLOAD_HEADER
                    return ResolvedGuangyaFile(headMd5, resolvedSize, source, urls)
                }
                if (resolvedSize == 0L) {
                    return ResolvedGuangyaFile(ZERO_BYTE_MD5, 0L, GuangyaMd5Source.ZERO_BYTE, urls)
                }
            }
        }

        // 仅当接口详情或 HEAD 明确证实长度为 0 时直接按空文件处理，无需拉流
        val confirmedZeroSize = resolvedSize == 0L || (
            file.size == 0L && detailSize == 0L && (downloadInfo.knownSize == null || downloadInfo.knownSize == 0L)
        )
        if (confirmedZeroSize) {
            return ResolvedGuangyaFile(ZERO_BYTE_MD5, 0L, GuangyaMd5Source.ZERO_BYTE, urls)
        }

        // 4) 仅元数据 / 响应头无法拿到 32 位 MD5 时，若允许流式计算，通过直链在内存中边读边算 MD5（不写大临时文件）
        if (!allowStreamHash || urls.isEmpty()) {
            return null
        }

        var lastError: Exception? = null
        for (url in urls) {
            currentCoroutineContext().ensureActive()
            try {
                val streamResult = transport.streamAndDigestMd5(
                    url = url,
                    expectedSize = resolvedSize ?: -1L,
                    onProgress = onStreamProgress,
                )
                return ResolvedGuangyaFile(
                    md5Hex = streamResult.md5Hex,
                    size = streamResult.size,
                    md5Source = streamResult.md5Source,
                    downloadUrls = urls,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                lastError = error
            }
        }
        if (lastError != null) throw ApiException("读取光鸭文件「$relativePath」计算 MD5 失败：${lastError.message ?: "请稍后重试"}")
        return null
    }

    private suspend fun ensure123Folders(
        rootParentId: String,
        folderSegments: List<String>,
        folderCache: MutableMap<Pair<String, String>, String>,
        loadedParents: MutableSet<String>,
    ): String {
        var currentParentId = rootParentId
        for (segment in folderSegments) {
            currentCoroutineContext().ensureActive()
            OrganizeNaming.requireOutput(segment)
            val key = currentParentId to segment
            val cached = folderCache[key]
            if (cached != null) {
                currentParentId = cached
                continue
            }
            if (loadedParents.add(currentParentId)) {
                val existing = target123.listAll(currentParentId).filter { it.isFolder }
                for (folder in existing) {
                    folderCache.putIfAbsent(currentParentId to folder.name, folder.id)
                }
            }
            val foundAfterLoad = folderCache[key]
            if (foundAfterLoad != null) {
                currentParentId = foundAfterLoad
                continue
            }
            val createdId = try {
                target123.mkdir(currentParentId, segment)
            } catch (error: ApiException) {
                if (fastlinkMkdirFailureIsDefinite(error)) {
                    val refreshed = target123.listAll(currentParentId).firstOrNull { it.isFolder && it.name == segment }
                    if (refreshed != null) {
                        refreshed.id
                    } else {
                        throw error
                    }
                } else {
                    throw error
                }
            }
            folderCache[key] = createdId
            currentParentId = createdId
        }
        return currentParentId
    }

    companion object {
        fun sanitizeFolderSegment(name: String): String? {
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed.length > 255) return null
            if ('/' in trimmed || '\\' in trimmed || trimmed.any { it.isISOControl() }) return null
            return trimmed
        }

        /** 仅接受 32 位十六进制 MD5；绝不把 40 位 GCID 或分片 ETag (`xxx-4`) 误认作 MD5。 */
        fun normalizeMd5Hex(raw: String?): String? {
            val text = raw?.trim()?.trim('"')?.trim().orEmpty()
            if (!MD5_HEX_REGEX.matches(text)) return null
            return text.lowercase(Locale.ROOT)
        }

        /** 解析 Base64 编码的 16 字节 Content-MD5 或 32 位十六进制字符串。 */
        fun decodeContentMd5(raw: String?): String? {
            val text = raw?.trim()?.trim('"')?.trim().orEmpty()
            if (text.isEmpty()) return null
            normalizeMd5Hex(text)?.let { return it }
            val bytes = runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: return null
            if (bytes.size != 16) return null
            return bytes.joinToString("") { "%02x".format(it) }
        }

        /**
         * 从 HTTP HEAD/GET 响应头中安全提取整文件 MD5：
         * 1. `Content-MD5`（OSS/S3 标准 Base64 16 字节）；
         * 2. 强 `ETag`（去引号后严格满足 32-hex，拒绝带 `-` 的分片 ETag 与 `W/` 弱 ETag）。
         */
        fun extractMd5FromHttpHeaders(headers: Map<String, String>): String? {
            if (headers.isEmpty()) return null
            val contentMd5 = headers.entries.firstOrNull { it.key.equals("content-md5", ignoreCase = true) }?.value
            decodeContentMd5(contentMd5)?.let { return it }
            val etag = headers.entries.firstOrNull { it.key.equals("etag", ignoreCase = true) }?.value?.trim().orEmpty()
            if (etag.startsWith("W/", ignoreCase = true) || '-' in etag) return null
            return normalizeMd5Hex(etag)
        }

        /** 从光鸭 JSON 响应中深度检索明确标记为 MD5/ETag 的 32 位校验值，跳过 GCID/SHA1 等非 MD5 哈希。 */
        fun extractExplicitMd5FromJson(element: JsonElement?): String? {
            return when (element) {
                is JsonObject -> {
                    for ((key, value) in element) {
                        if (value is JsonPrimitive && value !is JsonNull && MD5_KEY_REGEX.matches(key)) {
                            val content = value.contentOrNull
                            val parsed = if (key.contains("content", ignoreCase = true)) {
                                decodeContentMd5(content)
                            } else {
                                normalizeMd5Hex(content)
                            }
                            if (parsed != null) return parsed
                        }
                    }
                    for ((key, value) in element) {
                        if (key.equals("gcid", ignoreCase = true) || key.contains("sha", ignoreCase = true)) continue
                        extractExplicitMd5FromJson(value)?.let { return it }
                    }
                    null
                }
                is JsonArray -> {
                    for (child in element) {
                        extractExplicitMd5FromJson(child)?.let { return it }
                    }
                    null
                }
                else -> null
            }
        }

        /** 将已解析出 32 位 MD5 的条目导出为 123 云盘标准 `123FLCPV2$` 与 JSON 格式。 */
        fun formatAs123Fastlinks(entries: List<FastlinkEntry>): Pair<String, String> {
            val linkLines = entries.joinToString("\n") { entry ->
                "123FLCPV2\$%${hex32ToBase62(entry.etag)}#${entry.size}#${entry.path}"
            }
            val jsonBody = buildJsonObject {
                put("usesBase62EtagsInExport", false)
                put(
                    "files",
                    JsonArray(
                        entries.map { entry ->
                            buildJsonObject {
                                put("path", entry.path)
                                put("etag", entry.etag.lowercase(Locale.ROOT))
                                put("size", entry.size)
                            }
                        },
                    ),
                )
            }.toString()
            return linkLines to jsonBody
        }

        private fun hex32ToBase62(hex: String): String {
            val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
            var number = BigInteger(hex, 16)
            if (number == BigInteger.ZERO) return "0"
            val out = StringBuilder()
            val radix = BigInteger.valueOf(62)
            while (number > BigInteger.ZERO) {
                val (quotient, remainder) = number.divideAndRemainder(radix)
                out.append(alphabet[remainder.toInt()])
                number = quotient
            }
            return out.reverse().toString()
        }
    }
}

private class DefaultGuangyaTransferSource(
    private val guangyaFiles: GuangyaFileBackend,
    private val guangyaHttp: GuangyaHttpClient,
) : GuangyaTransferSource {
    override suspend fun listAll(folderId: String): List<PanFile> = guangyaFiles.listAll(folderId)

    override suspend fun inspectFileDetailJson(fileId: String): JsonObject? {
        return guangyaHttp.apiPost(
            "/nd.bizuserres.s/v1/file/get_file_detail",
            buildJsonObject { put("fileId", fileId) },
        )
    }

    override suspend fun requestDownloadInfo(file: PanFile): GuangyaDownloadProbeInfo {
        val raw = runCatching {
            guangyaHttp.apiPost(
                "/nd.bizuserres.s/v1/get_res_download_url",
                buildJsonObject { put("fileId", file.id) },
            )
        }.onFailure {
            if (it is CancellationException || it is AuthExpiredException) throw it
        }.getOrNull()
        fun normalizeRemoteUrl(url: String): String =
            if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url

        val directUrls = buildList {
            raw?.let(GuangyaMappers::extractDownloadUrl)?.let { add(normalizeRemoteUrl(it)) }
            JsonDeep.findString(raw, URL_EXTRACT_KEYS)
                ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                ?.let { add(normalizeRemoteUrl(it)) }
        }.distinct()
        val urls = if (directUrls.isNotEmpty()) {
            directUrls
        } else {
            runCatching { guangyaFiles.directDownloadUrls(file) }
                .onFailure { if (it is CancellationException || it is AuthExpiredException) throw it }
                .getOrNull()
                ?.filter { it.isNotBlank() }
                ?.distinct()
                .orEmpty()
        }
        val knownSize = JsonDeep.findLong(raw, listOf("fileSize", "file_size", "size", "resSize", "bytes"))
        return GuangyaDownloadProbeInfo(urls = urls, rawPayload = raw, knownSize = knownSize)
    }
}

private class DefaultCloud123TransferTarget(
    private val cloud123Files: CloudFileBackend,
    private val upload123Api: UploadApi,
) : Cloud123TransferTarget {
    override suspend fun listAll(folderId: String): List<PanFile> = cloud123Files.listAll(folderId)
    override suspend fun mkdir(parentId: String, name: String): String = cloud123Files.mkdir(parentId, name)
    override suspend fun requestUpload(
        name: String,
        parentId: String,
        size: Long,
        md5: String,
        duplicate: Int,
        overwriteOnDuplicate: Boolean,
    ): UploadSession = upload123Api.request(
        name = name,
        parentId = parentId,
        size = size,
        md5 = md5,
        duplicate = duplicate,
        overwriteOnDuplicate = overwriteOnDuplicate,
        notReuse = false,
    )
}

internal class OkHttpGuangyaByteTransport(
    private val client: OkHttpClient,
    private val uploadParts: UploadPartTransportClient,
    private val tempDirProvider: () -> File,
) : GuangyaByteTransport {

    override suspend fun head(url: String): HeadProbeResult? {
        val request = Request.Builder()
            .url(url)
            .head()
            .header("Referer", GuangyaConfig.SHARE_REFERER)
            .header("User-Agent", GuangyaConfig.USER_AGENT)
            .header("Accept-Encoding", "identity")
            .build()
        return try {
            CancellableHttp.use(client.newCall(request)) { response, _ ->
                val headerMap = buildMap {
                    for (name in response.headers.names()) {
                        put(name.lowercase(Locale.ROOT), response.headers[name].orEmpty())
                    }
                }
                val contentLength = response.headers["Content-Length"]?.trim()?.toLongOrNull()
                    ?.takeIf { it >= 0L }
                HeadProbeResult(response.code, headerMap, contentLength)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun streamAndDigestMd5(
        url: String,
        expectedSize: Long,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
    ): StreamMd5Result {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Referer", GuangyaConfig.SHARE_REFERER)
            .header("User-Agent", GuangyaConfig.USER_AGENT)
            .header("Accept-Encoding", "identity")
            .build()
        return CancellableHttp.use(client.newCall(request)) { response, job ->
            if (response.code !in 200..299) {
                throw ApiException("直链请求失败（HTTP ${response.code}）", response.code)
            }
            val encoding = response.header("Content-Encoding")
            if (!encoding.isNullOrBlank() && !encoding.equals("identity", ignoreCase = true)) {
                throw ApiException("直链返回了压缩编码（$encoding），无法安全计算 MD5")
            }
            val contentType = response.header("Content-Type").orEmpty()
            if (contentType.contains("text/html", ignoreCase = true) && expectedSize != 0L) {
                throw ApiException("光鸭直链返回了网页错误页而非文件数据")
            }
            val headerMap = buildMap {
                for (name in response.headers.names()) {
                    put(name.lowercase(Locale.ROOT), response.headers[name].orEmpty())
                }
            }
            val contentLength = response.body?.contentLength()?.takeIf { it >= 0L }
            val resolvedLength = contentLength ?: expectedSize.takeIf { it >= 0L }

            // 若 HEAD 被签名策略拦截，但 200 GET 响应头里带有权威 Content-MD5 且长度匹配，可免流量直接采信并结束连接
            val contentMd5Header = GuangyaTo123Transfer.decodeContentMd5(headerMap["content-md5"])
            if (response.code == 200 && contentMd5Header != null && resolvedLength != null) {
                if (expectedSize < 0 || contentLength == null || contentLength == expectedSize) {
                    return@use StreamMd5Result(
                        md5Hex = contentMd5Header,
                        size = resolvedLength,
                        md5Source = GuangyaMd5Source.DOWNLOAD_HEADER,
                    )
                }
            }

            val body = response.body ?: throw ApiException("下载响应体为空")
            val digest = MessageDigest.getInstance("MD5")
            val buffer = ByteArray(64 * 1024)
            var totalRead = 0L
            var lastTick = System.nanoTime()
            body.byteStream().use { input ->
                while (true) {
                    job.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    digest.update(buffer, 0, read)
                    totalRead += read
                    if (expectedSize >= 0L && totalRead > expectedSize) {
                        throw IOException("读取到的字节数超过光鸭文件长度")
                    }
                    val now = System.nanoTime()
                    if (now - lastTick >= 200_000_000L) {
                        onProgress(totalRead, resolvedLength ?: expectedSize.coerceAtLeast(0L))
                        lastTick = now
                    }
                }
            }
            if (expectedSize >= 0L && totalRead != expectedSize) {
                throw IOException("流式读取不完整（已读 $totalRead / 预期 $expectedSize 字节）")
            }
            onProgress(totalRead, totalRead)
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            StreamMd5Result(hex, totalRead, GuangyaMd5Source.STREAMED)
        }
    }

    override suspend fun streamTo123Upload(
        url: String,
        size: Long,
        md5Hex: String,
        session: UploadSession,
        onProgress: (bytesSent: Long, totalBytes: Long) -> Unit,
    ): UploadCompleteResult {
        val sliceSize = session.sliceSize.takeIf { it > 0L } ?: size.coerceAtLeast(1L)
        val isMultipart = session.uploadId.isNotBlank() && size > sliceSize
        if (UploadResumePlan.queryOnly(session.uploadFileStatus)) {
            return uploadParts.complete(session, multipart = isMultipart).also {
                UploadResumePlan.verifyEtag(md5Hex, it.etag)
            }
        }
        val totalParts = if (!isMultipart || size == 0L) 1 else ((size - 1L) / sliceSize + 1L).toInt()
        require(totalParts in 1..UploadPartWindow.MAX_PARTS) { "分片数量超出支持上限" }

        if (size == 0L && !isMultipart) {
            val auth = uploadParts.prepareSingle(session)
            val targetUrl = auth.urls["1"] ?: auth.urls.values.firstOrNull()
                ?: throw ApiException("123 上传预签名地址缺失")
            putBytesWithRetry(targetUrl, auth.headers, ByteArray(0), 0)
            onProgress(0L, 0L)
            return uploadParts.complete(session, multipart = false).also {
                UploadResumePlan.verifyEtag(md5Hex, it.etag)
            }
        }

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Referer", GuangyaConfig.SHARE_REFERER)
            .header("User-Agent", GuangyaConfig.USER_AGENT)
            .header("Accept-Encoding", "identity")
            .build()

        val complete = withContext(Dispatchers.IO) {
            coroutineScope {
                val job = currentCoroutineContext()[Job]!!
                val call = client.newCall(request)
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { call.cancel() }
                }
                try {
                    job.ensureActive()
                    call.execute().use { response ->
                        job.ensureActive()
                        if (response.code !in 200..299) {
                            throw ApiException("光鸭直链读取失败（HTTP ${response.code}）", response.code)
                        }
                        val encoding = response.header("Content-Encoding")
                        if (!encoding.isNullOrBlank() && !encoding.equals("identity", ignoreCase = true)) {
                            throw ApiException("光鸭直链返回了不支持的压缩响应（$encoding）")
                        }
                        val remoteLen = response.body?.contentLength()?.takeIf { it >= 0L }
                        if (remoteLen != null && remoteLen != size) {
                            throw ApiException("光鸭直链文件长度（$remoteLen）与预期（$size）不一致")
                        }
                        val bodyStream = response.body?.byteStream() ?: throw ApiException("光鸭响应流为空")
                        var sentBytes = 0L
                        val partUrls = mutableMapOf<Int, String>()
                        var sharedHeaders = emptyMap<String, String>()
                        val scratchDir = tempDirProvider().apply { mkdirs() }
                        val tempSliceFile = if (sliceSize > MEMORY_CHUNK_LIMIT_BYTES && size > MEMORY_CHUNK_LIMIT_BYTES) {
                            File.createTempFile("gy123_part_", ".bin", scratchDir)
                        } else {
                            null
                        }
                        try {
                            bodyStream.use { input ->
                                for (partIndex in 0 until totalParts) {
                                    job.ensureActive()
                                    val partNumber = partIndex + 1
                                    val partLength = if (!isMultipart) size else minOf(sliceSize, size - partIndex.toLong() * sliceSize)

                                    if (partNumber !in partUrls) {
                                        if (!isMultipart) {
                                            val singleAuth = uploadParts.prepareSingle(session)
                                            sharedHeaders = singleAuth.headers
                                            partUrls[1] = singleAuth.urls["1"] ?: singleAuth.urls.values.firstOrNull()
                                                ?: throw ApiException("123 单片预签名地址缺失")
                                        } else {
                                            val endExclusive = minOf(totalParts + 1, partNumber + UploadPartWindow.BATCH_SIZE)
                                            val batchAuth = uploadParts.prepareParts(session, partNumber, endExclusive)
                                            sharedHeaders = batchAuth.headers
                                            batchAuth.urls.forEach { (k, v) -> k.toIntOrNull()?.let { n -> partUrls[n] = v } }
                                        }
                                    }
                                    val putUrl = partUrls[partNumber]
                                        ?: throw ApiException("123 第 $partNumber 片预签名地址缺失")

                                    if (tempSliceFile != null && partLength > MEMORY_CHUNK_LIMIT_BYTES) {
                                        tempSliceFile.outputStream().use { out ->
                                            UploadStreams.copyExactly(input, partLength, { job.ensureActive() }) { buf, len ->
                                                out.write(buf, 0, len)
                                            }
                                        }
                                        putFileWithRetry(putUrl, sharedHeaders, tempSliceFile, partLength)
                                    } else {
                                        val bytes = ByteArray(partLength.toInt())
                                        var offset = 0
                                        UploadStreams.copyExactly(input, partLength, { job.ensureActive() }) { buf, len ->
                                            System.arraycopy(buf, 0, bytes, offset, len)
                                            offset += len
                                        }
                                        putBytesWithRetry(putUrl, sharedHeaders, bytes, offset)
                                    }
                                    sentBytes += partLength
                                    onProgress(sentBytes, size)
                                }
                            }
                            uploadParts.complete(session, multipart = isMultipart)
                        } finally {
                            tempSliceFile?.delete()
                        }
                    }
                } finally {
                    watcher.cancel()
                }
            }
        }
        UploadResumePlan.verifyEtag(md5Hex, complete.etag)
        return complete
    }

    private suspend fun putBytesWithRetry(
        url: String,
        headers: Map<String, String>,
        bytes: ByteArray,
        length: Int,
    ) {
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value?.toMediaTypeOrNull()
        val body = object : RequestBody() {
            override fun contentType() = contentType
            override fun contentLength(): Long = length.toLong()
            override fun writeTo(sink: BufferedSink) {
                sink.write(bytes, 0, length)
            }
        }
        putBodyWithRetry(url, headers, body)
    }

    private suspend fun putFileWithRetry(
        url: String,
        headers: Map<String, String>,
        file: File,
        length: Long,
    ) {
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value?.toMediaTypeOrNull()
        val body = object : RequestBody() {
            override fun contentType() = contentType
            override fun contentLength(): Long = length
            override fun writeTo(sink: BufferedSink) {
                file.source().use { source -> sink.writeAll(source) }
            }
        }
        putBodyWithRetry(url, headers, body)
    }

    private suspend fun putBodyWithRetry(
        url: String,
        headers: Map<String, String>,
        body: RequestBody,
    ) {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            currentCoroutineContext().ensureActive()
            val req = Request.Builder().url(url).put(body).apply {
                for ((k, v) in headers) {
                    if (!k.equals("Content-Type", ignoreCase = true) && !k.equals("Content-Length", ignoreCase = true)) {
                        header(k, v)
                    }
                }
            }.build()
            try {
                CancellableHttp.use(client.newCall(req)) { resp, _ ->
                    if (resp.code !in 200..299) {
                        throw ApiException("分片上传被存储节点拒绝（HTTP ${resp.code}）", resp.code)
                    }
                }
                return
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: ApiException) {
                if (error.code in 400..499) throw error
                lastError = error
            } catch (error: Exception) {
                lastError = error
            }
            if (attempt < 2) delay(500L)
        }
        throw lastError ?: ApiException("分片上传失败")
    }
}
