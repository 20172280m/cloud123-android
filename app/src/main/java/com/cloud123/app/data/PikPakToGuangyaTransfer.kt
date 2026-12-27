package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.data.guangya.GuangyaFastTransferBackend
import com.cloud123.app.data.guangya.GuangyaFastTransferEntry
import com.cloud123.app.data.guangya.GuangyaFastTransferOptions
import com.cloud123.app.data.guangya.GuangyaHashes
import com.cloud123.app.data.pikpak.PikPakFileBackend
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

private val PIKPAK_GCID_HEX_REGEX = Regex("^[0-9a-fA-F]{40}$")
private const val MAX_PIKPAK_TRANSFER_ITEMS = 1_000
private const val MAX_PIKPAK_FOLDER_DEPTH = 32
private const val MAX_CID_PROBE_URL_CANDIDATES = 3

enum class PikPakToGuangyaDuplicatePolicy(val skipExisting: Boolean, val label: String) {
    SKIP(true, "跳过重名"),
    RENAME(false, "保留两者"),
}

enum class PikPakToGuangyaOutcome(val label: String) {
    FAST_HIT("秒传命中"),
    READY_EXPORT("已解析"),
    MISS("光鸭未命中"),
    SKIPPED_DUPLICATE("跳过重名"),
    MISSING_GCID("缺少 GCID"),
    UNKNOWN("结果待核对"),
    FAILED("失败"),
}

data class PikPakToGuangyaOptions(
    val includeCidProbe: Boolean = true,
    val duplicatePolicy: PikPakToGuangyaDuplicatePolicy = PikPakToGuangyaDuplicatePolicy.SKIP,
    val concurrency: Int = 3,
)

data class PikPakToGuangyaPlannedFile(
    val relativePath: String,
    val file: PanFile,
)

data class PikPakToGuangyaPlan(
    val entries: List<PikPakToGuangyaPlannedFile>,
    val skippedInvalid: Int = 0,
)

data class PikPakToGuangyaProgress(
    val phase: String,
    val processed: Int,
    val total: Int,
    val currentPath: String = "",
)

data class PikPakToGuangyaItemResult(
    val path: String,
    val size: Long,
    val gcid: String = "",
    val cid: String = "",
    val outcome: PikPakToGuangyaOutcome,
    val message: String,
    val sourceFile: PanFile? = null,
)

data class PikPakToGuangyaResult(
    val total: Int,
    val items: List<PikPakToGuangyaItemResult>,
    val resolvedEntries: List<GuangyaFastTransferEntry> = emptyList(),
    val abortedReason: String = "",
) {
    val fastHitCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.FAST_HIT }
    val readyExportCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.READY_EXPORT }
    val missCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.MISS }
    val skippedDuplicateCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.SKIPPED_DUPLICATE }
    val missingGcidCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.MISSING_GCID }
    val unknownCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.UNKNOWN }
    val failedCount: Int get() = items.count { it.outcome == PikPakToGuangyaOutcome.FAILED }
}

interface PikPakTransferSource {
    suspend fun listAll(folderId: String): List<PanFile>
    suspend fun info(fileId: String): PanFile?
    suspend fun directDownloadUrls(file: PanFile): List<String>
}

fun interface PikPakCidProber {
    suspend fun computeCid(url: String, size: Long): String
}

interface GuangyaFlashImportTarget {
    suspend fun importEntries(
        entries: List<GuangyaFastTransferEntry>,
        targetFolderId: String,
        options: GuangyaFastTransferOptions,
        onProgress: (done: Int, total: Int, name: String) -> Unit,
    ): FastlinkImportResult

    fun buildExportJson(entries: List<GuangyaFastTransferEntry>): String
}

/**
 * PikPak 秒传到光鸭云盘：
 * - PikPak 文件原生携带 40 位 GCID（Mapped 至 `PanFile.etag`），免去整文件下载算哈希；
 * - 可选通过 HTTP Range 只采样 60KB（头/中/尾各 20KB）计算光鸭 CID，显著提升光鸭秒传命中率；
 * - 写入阶段直接复用 [GuangyaFastTransferBackend.importParsedEntries] 的 GCID(+CID) 双通道与自动建目录/改名/配额回退逻辑。
 */
class PikPakToGuangyaTransfer(
    private val pikpakSource: PikPakTransferSource,
    private val guangyaTarget: GuangyaFlashImportTarget,
    private val cidProber: PikPakCidProber,
    private val ensureGuangyaSessionValid: suspend () -> Unit = {},
) {
    constructor(
        pikpakFiles: PikPakFileBackend,
        guangyaFastTransfer: GuangyaFastTransferBackend,
        ensureGuangyaSessionValid: suspend () -> Unit = {},
        httpClient: OkHttpClient = Http.client,
    ) : this(
        pikpakSource = DefaultPikPakTransferSource(pikpakFiles),
        guangyaTarget = DefaultGuangyaFlashImportTarget(guangyaFastTransfer),
        cidProber = OkHttpPikPakCidProber(httpClient),
        ensureGuangyaSessionValid = ensureGuangyaSessionValid,
    )

    /** 展开选中的 PikPak 文件/目录，生成相对路径清单（不触发光鸭写入）。 */
    suspend fun planSelection(targets: List<PanFile>): PikPakToGuangyaPlan {
        val uniqueRoots = targets.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val entries = mutableListOf<PikPakToGuangyaPlannedFile>()
        var skippedInvalid = 0
        val visitedFolders = mutableSetOf<String>()

        suspend fun collect(prefix: List<String>, file: PanFile, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (entries.size >= MAX_PIKPAK_TRANSFER_ITEMS) {
                throw ApiException("单次最多支持跨网盘秒传 $MAX_PIKPAK_TRANSFER_ITEMS 个文件，请分批选择")
            }
            if (!file.isFolder) {
                val relPath = cleanImportPath((prefix + file.name).joinToString("/"))
                if (relPath == null) {
                    skippedInvalid++
                    return
                }
                entries += PikPakToGuangyaPlannedFile(relPath, file)
                return
            }
            if (depth >= MAX_PIKPAK_FOLDER_DEPTH) {
                throw ApiException("文件夹层级超过 $MAX_PIKPAK_FOLDER_DEPTH 层，已停止扫描")
            }
            if (!visitedFolders.add(file.id)) return
            val seg = sanitizeSegment(file.name)
            if (seg == null) {
                skippedInvalid++
                return
            }
            val nextPrefix = prefix + seg
            val children = pikpakSource.listAll(file.id)
            for (child in children) {
                collect(nextPrefix, child, depth + 1)
            }
        }

        for (root in uniqueRoots) {
            collect(emptyList(), root, 0)
        }
        return PikPakToGuangyaPlan(entries, skippedInvalid)
    }

    /** 收集 GCID（可选 Range 采样 60KB 算 CID），并导入光鸭目标目录或仅返回可导出的光鸭秒传条目。 */
    suspend fun executePlan(
        plan: PikPakToGuangyaPlan,
        targetParentId: String,
        options: PikPakToGuangyaOptions = PikPakToGuangyaOptions(),
        requiresGuangyaTarget: Boolean = true,
        onProgress: (PikPakToGuangyaProgress) -> Unit = {},
    ): PikPakToGuangyaResult {
        if (requiresGuangyaTarget) {
            ensureGuangyaSessionValid()
        }
        val total = plan.entries.size
        val preItems = mutableListOf<PikPakToGuangyaItemResult>()
        val resolvedEntries = mutableListOf<GuangyaFastTransferEntry>()
        val entryMeta = mutableListOf<Triple<GuangyaFastTransferEntry, PanFile, String>>()

        for ((index, planned) in plan.entries.withIndex()) {
            currentCoroutineContext().ensureActive()
            val raw = planned.file
            onProgress(
                PikPakToGuangyaProgress(
                    phase = if (options.includeCidProbe) "正在读取 GCID 并采样 CID" else "正在读取 PikPak GCID",
                    processed = index,
                    total = total,
                    currentPath = planned.relativePath,
                ),
            )
            val detail = if (PIKPAK_GCID_HEX_REGEX.matches(raw.etag.trim())) {
                raw
            } else {
                try {
                    pikpakSource.info(raw.id) ?: raw
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    raw
                }
            }
            val gcid = detail.etag.trim().takeIf { PIKPAK_GCID_HEX_REGEX.matches(it) }?.uppercase(Locale.ROOT).orEmpty()
            val size = detail.size.coerceAtLeast(0L)
            val cleanPath = cleanImportPath(planned.relativePath) ?: planned.relativePath
            if (gcid.isEmpty()) {
                preItems += PikPakToGuangyaItemResult(
                    path = cleanPath,
                    size = size,
                    outcome = PikPakToGuangyaOutcome.MISSING_GCID,
                    message = "PikPak 文件未返回有效的 40 位 GCID",
                    sourceFile = detail,
                )
                continue
            }

            var cid = ""
            var probeNote = ""
            if (options.includeCidProbe) {
                if (size == 0L) {
                    cid = GuangyaHashes.EMPTY_SHA1_HEX_UPPER
                } else {
                    val urls = try {
                        pikpakSource.directDownloadUrls(detail).take(MAX_CID_PROBE_URL_CANDIDATES)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        probeNote = "直链获取失败（${error.message ?: "网络异常"}），仅用 GCID"
                        emptyList()
                    }
                    if (urls.isEmpty() && probeNote.isEmpty()) {
                        probeNote = "无可用直链采样 CID，仅用 GCID"
                    }
                    for (url in urls) {
                        currentCoroutineContext().ensureActive()
                        try {
                            cid = cidProber.computeCid(url, size).uppercase(Locale.ROOT)
                            probeNote = ""
                            break
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            probeNote = "CID 采样失败（${error.message ?: "网络异常"}），仅用 GCID"
                        }
                    }
                }
            }

            val entry = GuangyaFastTransferEntry(
                path = cleanPath,
                size = size,
                gcid = gcid,
                cid = cid,
            )
            resolvedEntries += entry
            entryMeta += Triple(entry, detail, probeNote)
        }

        if (!requiresGuangyaTarget) {
            val exportItems = preItems + entryMeta.map { (entry, file, probeNote) ->
                val channel = if (entry.cid.isNotBlank()) "GCID+CID" else "GCID"
                val msg = if (probeNote.isNotBlank()) "已解析 $channel · $probeNote" else "已解析 $channel"
                PikPakToGuangyaItemResult(
                    path = entry.path,
                    size = entry.size,
                    gcid = entry.gcid,
                    cid = entry.cid,
                    outcome = PikPakToGuangyaOutcome.READY_EXPORT,
                    message = msg,
                    sourceFile = file,
                )
            }
            return PikPakToGuangyaResult(
                total = total,
                items = exportItems,
                resolvedEntries = resolvedEntries,
            )
        }

        if (resolvedEntries.isEmpty()) {
            return PikPakToGuangyaResult(total = total, items = preItems, resolvedEntries = emptyList())
        }

        val readyByKey = entryMeta.associateBy { (entry, _, _) -> "${entry.path}\u0000${entry.size}" }
        val importResult = try {
            onProgress(
                PikPakToGuangyaProgress(
                    phase = "正在写入光鸭云盘",
                    processed = 0,
                    total = resolvedEntries.size,
                ),
            )
            guangyaTarget.importEntries(
                entries = resolvedEntries,
                targetFolderId = targetParentId,
                options = GuangyaFastTransferOptions(
                    createDirectories = true,
                    skipExisting = options.duplicatePolicy.skipExisting,
                    concurrency = options.concurrency.coerceIn(1, 8),
                ),
                onProgress = { done, count, name ->
                    onProgress(
                        PikPakToGuangyaProgress(
                            phase = "正在写入光鸭云盘",
                            processed = done,
                            total = count,
                            currentPath = name,
                        ),
                    )
                },
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            return PikPakToGuangyaResult(
                total = total,
                items = preItems,
                resolvedEntries = resolvedEntries,
                abortedReason = expired.message ?: "光鸭登录已过期，请切回光鸭重新登录后重试",
            )
        } catch (error: Exception) {
            return PikPakToGuangyaResult(
                total = total,
                items = preItems,
                resolvedEntries = resolvedEntries,
                abortedReason = error.message ?: "光鸭秒传写入失败",
            )
        }

        val mappedItems = importResult.items.map { item ->
            val key = "${item.entry.path}\u0000${item.entry.size}"
            val meta = readyByKey[key]
            val outcome = when (item.status) {
                FastlinkImportStatus.SUCCESS -> PikPakToGuangyaOutcome.FAST_HIT
                FastlinkImportStatus.MISS -> PikPakToGuangyaOutcome.MISS
                FastlinkImportStatus.SKIPPED -> PikPakToGuangyaOutcome.SKIPPED_DUPLICATE
                FastlinkImportStatus.UNKNOWN -> PikPakToGuangyaOutcome.UNKNOWN
                FastlinkImportStatus.FAILED -> PikPakToGuangyaOutcome.FAILED
            }
            val note = buildString {
                append(item.message)
                val probeNote = meta?.third.orEmpty()
                if (probeNote.isNotBlank() && outcome == PikPakToGuangyaOutcome.MISS) {
                    if (isNotEmpty()) append(" · ")
                    append(probeNote)
                }
            }
            PikPakToGuangyaItemResult(
                path = item.entry.path,
                size = item.entry.size,
                gcid = item.entry.gcid.ifBlank { meta?.first?.gcid.orEmpty() },
                cid = item.entry.cid.ifBlank { meta?.first?.cid.orEmpty() },
                outcome = outcome,
                message = note,
                sourceFile = meta?.second,
            )
        }
        return PikPakToGuangyaResult(
            total = total,
            items = preItems + mappedItems,
            resolvedEntries = resolvedEntries,
        )
    }

    fun buildExportJson(entries: List<GuangyaFastTransferEntry>): String =
        guangyaTarget.buildExportJson(entries)

    private fun sanitizeSegment(name: String): String? {
        val clean = cleanImportPath(name.trim()) ?: return null
        return clean.takeIf { !it.contains('/') && it != "." && it != ".." }
    }
}

private class DefaultPikPakTransferSource(
    private val backend: PikPakFileBackend,
) : PikPakTransferSource {
    override suspend fun listAll(folderId: String): List<PanFile> = backend.listAll(folderId)
    override suspend fun info(fileId: String): PanFile? = backend.info(fileId)
    override suspend fun directDownloadUrls(file: PanFile): List<String> = backend.directOriginalDownloadUrls(file)
}

private class DefaultGuangyaFlashImportTarget(
    private val backend: GuangyaFastTransferBackend,
) : GuangyaFlashImportTarget {
    override suspend fun importEntries(
        entries: List<GuangyaFastTransferEntry>,
        targetFolderId: String,
        options: GuangyaFastTransferOptions,
        onProgress: (done: Int, total: Int, name: String) -> Unit,
    ): FastlinkImportResult = backend.importParsedEntries(
        entries = entries,
        targetFolderId = targetFolderId,
        options = options,
        invalidCount = 0,
        onProgress = onProgress,
    )

    override fun buildExportJson(entries: List<GuangyaFastTransferEntry>): String =
        backend.buildExportJson(entries)
}

internal class OkHttpPikPakCidProber(
    private val httpClient: OkHttpClient,
) : PikPakCidProber {
    override suspend fun computeCid(url: String, size: Long): String {
        if (size <= 0L) return GuangyaHashes.EMPTY_SHA1_HEX_UPPER
        val ranges = GuangyaHashes.cidRangesFor(size)
        if (ranges.isEmpty()) return GuangyaHashes.EMPTY_SHA1_HEX_UPPER
        val digest = MessageDigest.getInstance("SHA-1")
        for (range in ranges) {
            val expected = (range.last - range.first + 1).toInt()
            val req = Request.Builder()
                .url(url)
                .header("Range", "bytes=${range.first}-${range.last}")
                .get()
                .build()
            val chunk = CancellableHttp.use(httpClient.newCall(req)) { response, job ->
                if (!response.isSuccessful) throw IOException("直链请求失败（HTTP ${response.code}）")
                if (range.first > 0L && response.code == 200) {
                    throw IOException("服务端不支持 Range 请求")
                }
                val stream = response.body?.byteStream() ?: throw IOException("响应内容为空")
                stream.use { input ->
                    val out = ByteArray(expected)
                    var offset = 0
                    while (offset < expected) {
                        job.ensureActive()
                        val n = input.read(out, offset, expected - offset)
                        if (n < 0) break
                        offset += n
                    }
                    if (offset != expected) {
                        throw IOException("Range 字节数不一致：期望 $expected，实际 $offset")
                    }
                    if (response.code == 206 && input.read() >= 0) {
                        throw IOException("Range 响应长度超出预期")
                    }
                    out
                }
            }
            digest.update(chunk)
        }
        return digest.digest().joinToString("") { "%02X".format(it) }
    }
}
