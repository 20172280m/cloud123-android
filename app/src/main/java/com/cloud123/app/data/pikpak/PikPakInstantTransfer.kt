package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.PikPakConfig
import io.github.nihildigit.pikpak.InstantContentUnavailableException
import io.github.nihildigit.pikpak.ResolvedFile
import io.github.nihildigit.pikpak.getOrCreateDeepFolderId
import io.github.nihildigit.pikpak.instantCreate
import io.github.nihildigit.pikpak.resolveMagnet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class PikPakInstantItem(
    val path: String,
    val name: String,
    val size: Long,
    val gcid: String?,
) {
    val canInstant: Boolean get() = !gcid.isNullOrBlank()
}

data class PikPakInstantPreview(
    val name: String,
    val files: List<PikPakInstantItem>,
    val truncated: Boolean,
) {
    val instantCount: Int get() = files.count { it.canInstant }
}

data class PikPakInstantResult(
    val createdFileIds: List<String>,
    val unavailableNames: List<String>,
    val failedMessages: List<String>,
) {
    val createdCount: Int get() = createdFileIds.size
}

/** 安全拆分磁力内相对路径为「相对目录」与「文件名」，过滤 `.`/`..` 与非法分隔符。 */
internal fun splitPikPakRelativeDirAndName(rawPath: String): Pair<String, String> {
    val segments = rawPath.replace('\\', '/')
        .split('/')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "." && it != ".." }
    if (segments.isEmpty()) return "" to "file"
    val fileName = segments.last()
    val dir = if (segments.size > 1) segments.dropLast(1).joinToString("/") else ""
    return dir to fileName
}

/**
 * PikPak 磁力免离线秒转后端：
 * - `resolvePreview` 调用 SDK `resolveMagnet` 毫秒级查询索引并列出可选文件树；
 * - `instantCreateSelected` 按相对目录自动建层并调用 `instantCreate` 零流量秒建文件；
 *   未收录或返回 [InstantContentUnavailableException] 的条目会安全归入 `unavailableNames` 供回退离线下载。
 */
class PikPakInstantTransfer(
    private val auth: PikPakAuthRepository,
) {
    suspend fun resolvePreview(magnet: String): PikPakInstantPreview? = try {
        val resource = auth.client().resolveMagnet(magnet.trim()) ?: return null
        val mapped = resource.files.map { rf ->
            PikPakInstantItem(
                path = rf.path,
                name = rf.name.ifBlank { splitPikPakRelativeDirAndName(rf.path).second },
                size = rf.size.coerceAtLeast(0L),
                gcid = rf.gcid?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        PikPakInstantPreview(
            name = resource.name,
            files = mapped,
            truncated = resource.truncated,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    suspend fun instantCreateSelected(
        items: List<PikPakInstantItem>,
        targetParentId: String,
        onProgress: ((done: Int, total: Int, name: String) -> Unit)? = null,
    ): PikPakInstantResult {
        val cli = auth.client()
        val baseParent = PikPakConfig.toApiParentId(targetParentId)
        val dirCache = HashMap<String, String>()
        dirCache[""] = baseParent
        val created = mutableListOf<String>()
        val unavailable = mutableListOf<String>()
        val failures = mutableListOf<String>()

        items.forEachIndexed { idx, item ->
            currentCoroutineContext().ensureActive()
            onProgress?.invoke(idx + 1, items.size, item.name)
            val gcid = item.gcid?.trim().orEmpty()
            if (gcid.isEmpty()) {
                unavailable += item.name
                return@forEachIndexed
            }
            val (relDir, fileName) = splitPikPakRelativeDirAndName(item.path.ifBlank { item.name })
            try {
                val parentId = dirCache[relDir] ?: cli.getOrCreateDeepFolderId(baseParent, relDir).also {
                    dirCache[relDir] = it
                }
                val fileId = cli.instantCreate(
                    file = ResolvedFile(path = item.path, size = item.size, gcid = gcid),
                    parentId = parentId,
                    name = fileName,
                )
                created += fileId
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: InstantContentUnavailableException) {
                unavailable += fileName
            } catch (error: Throwable) {
                failures += "$fileName：${PikPakMappers.friendlyError(error)}"
            }
        }
        return PikPakInstantResult(
            createdFileIds = created,
            unavailableNames = unavailable,
            failedMessages = failures,
        )
    }
}
