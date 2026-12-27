package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.CloudSharedLinkBackend
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.SharedLinkPage
import com.cloud123.app.data.SharedLinkRef
import io.github.nihildigit.pikpak.ShareInfo
import io.github.nihildigit.pikpak.ShareStatus
import io.github.nihildigit.pikpak.ShareUnavailableException
import io.github.nihildigit.pikpak.awaitTasks
import io.github.nihildigit.pikpak.getShareInfo
import io.github.nihildigit.pikpak.listShareFiles
import io.github.nihildigit.pikpak.restoreShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.ConcurrentHashMap

/** PikPak 他人分享解析与转存后端（复用 pikpak-kotlin 的 getShareInfo / listShareFiles / restoreShare）。 */
class PikPakSharedLinkBackend(
    private val auth: PikPakAuthRepository,
) : CloudSharedLinkBackend {

    private data class CachedShare(
        val passCodeToken: String,
        val info: ShareInfo,
        val ancestorByFolderId: ConcurrentHashMap<String, List<String>> = ConcurrentHashMap(),
        val pageTokenByKey: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
    )

    private val shareCache = ConcurrentHashMap<String, CachedShare>()

    fun clearSession() {
        shareCache.clear()
    }

    override fun isSavePending(shareKey: String, account: String): Boolean = false
    override fun clearSavePending(shareKey: String, account: String): Boolean = false

    private fun cacheKey(ref: SharedLinkRef): String = "${ref.shareKey.trim()}|${ref.sharePwd.trim()}"

    private suspend fun ensureShare(ref: SharedLinkRef, forceRefresh: Boolean = false): CachedShare {
        val key = cacheKey(ref)
        if (!forceRefresh) {
            shareCache[key]?.let { return it }
        }
        val info = auth.client().getShareInfo(ref.shareKey.trim(), ref.sharePwd.trim())
        val cached = CachedShare(passCodeToken = info.passCodeToken, info = info)
        info.files.forEach { entry ->
            cached.ancestorByFolderId[entry.id] = if (entry.isFolder) listOf(entry.id) else emptyList()
        }
        if (shareCache.size >= MAX_SHARE_CACHE) {
            shareCache.keys.take(shareCache.size - MAX_SHARE_CACHE + 1).forEach { shareCache.remove(it) }
        }
        shareCache[key] = cached
        return cached
    }

    override suspend fun info(ref: SharedLinkRef): SharedLinkInfo = try {
        val cached = ensureShare(ref, forceRefresh = true)
        val info = cached.info
        val exp = info.expirationAt.trim()
        val expirationText = if (exp.isEmpty() || exp == "-1") "" else exp
        SharedLinkInfo(
            shareName = info.title.ifBlank { "PikPak 分享" },
            sharerName = info.owner.nickname,
            sharerAvatar = info.owner.avatar,
            hasPwd = false,
            expired = info.shareStatus.isNotEmpty() && info.shareStatus != ShareStatus.OK,
            expiration = expirationText,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: ShareUnavailableException) {
        if (error.needsPassCode) {
            SharedLinkInfo(
                shareName = "PikPak 加密分享",
                sharerName = "",
                sharerAvatar = "",
                hasPwd = true,
                expired = false,
                expiration = "",
            )
        } else {
            throw ApiException(PikPakMappers.friendlyError(error))
        }
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun list(
        ref: SharedLinkRef,
        parentFileId: String,
        page: Int,
        limit: Int,
    ): SharedLinkPage = try {
        val cached = ensureShare(ref, forceRefresh = false)
        val apiParent = PikPakConfig.toApiParentId(parentFileId)
        val safePage = page.coerceAtLeast(1)
        val keyPrefix = apiParent
        if (safePage == 1) {
            cached.pageTokenByKey.keys.removeAll { it.startsWith("$keyPrefix|") }
        }
        val token = if (safePage == 1) "" else cached.pageTokenByKey["$keyPrefix|$safePage"].orEmpty()
        if (safePage > 1 && token.isEmpty()) {
            return SharedLinkPage(files = emptyList(), nextPage = 0)
        }
        val resp = auth.client().listShareFiles(
            shareId = ref.shareKey.trim(),
            passCodeToken = cached.passCodeToken,
            parentId = apiParent,
            pageToken = token,
        )
        val currentAncestors = if (apiParent.isEmpty()) emptyList() else cached.ancestorByFolderId[apiParent].orEmpty()
        resp.files.forEach { child ->
            cached.ancestorByFolderId[child.id] = if (child.isFolder) currentAncestors + child.id else currentAncestors
        }
        if (resp.nextPageToken.isNotEmpty()) {
            cached.pageTokenByKey["$keyPrefix|${safePage + 1}"] = resp.nextPageToken
        }
        SharedLinkPage(
            files = resp.files.map(PikPakMappers::toSharedLinkFile),
            nextPage = if (resp.nextPageToken.isNotEmpty()) safePage + 1 else 0,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun listAll(ref: SharedLinkRef, parentFileId: String): List<SharedLinkFile> {
        val collected = mutableListOf<SharedLinkFile>()
        var page = 1
        repeat(50) {
            currentCoroutineContext().ensureActive()
            val res = list(ref, parentFileId, page, limit = 100)
            collected += res.files
            if (res.nextPage <= 0) return collected
            page = res.nextPage
        }
        return collected
    }

    override suspend fun searchAll(ref: SharedLinkRef, keyword: String): List<SharedLinkFile> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return listAll(ref, "0")
        // 复用 list() 进行 BFS 递归遍历，确保子目录文件的 ancestorIds 一并写入缓存以便直接转存。
        return searchShareTreeBfs(
            rootParentId = "0",
            keyword = kw,
            maxDirs = MAX_SEARCH_DIRS,
            maxResults = MAX_SEARCH_RESULTS,
        ) { dirId -> listAll(ref, dirId) }
    }

    private companion object {
        const val MAX_SHARE_CACHE = 32
        const val MAX_SEARCH_DIRS = 200
        const val MAX_SEARCH_RESULTS = 500
    }

    override suspend fun normalizeSelection(ref: SharedLinkRef, items: List<SharedLinkFile>): List<SharedLinkFile> =
        items.distinctBy { it.id }

    override suspend fun save(
        ref: SharedLinkRef,
        items: List<SharedLinkFile>,
        targetParentId: String,
        account: String,
    ): String {
        require(items.isNotEmpty()) { "请选择要转存的文件" }
        return try {
            val cached = ensureShare(ref, forceRefresh = false)
            val cli = auth.client()
            val toParentId = PikPakConfig.toApiParentId(targetParentId)
            val groups = items.distinctBy { it.id }.groupBy { item ->
                val storedAncestors = cached.ancestorByFolderId[item.id].orEmpty()
                if (item.isFolder && storedAncestors.isNotEmpty()) {
                    storedAncestors.dropLast(1)
                } else {
                    storedAncestors
                }
            }
            val taskIds = mutableListOf<String>()
            for ((parentAncestors, groupItems) in groups) {
                currentCoroutineContext().ensureActive()
                val result = cli.restoreShare(
                    shareId = ref.shareKey.trim(),
                    passCodeToken = cached.passCodeToken,
                    fileIds = groupItems.map { it.id },
                    toParentId = toParentId,
                    ancestorIds = parentAncestors,
                )
                if (result.restoreTaskId.isNotBlank()) {
                    taskIds += result.restoreTaskId
                }
            }
            taskIds.joinToString(",")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun awaitSave(taskId: String) {
        val ids = taskId.split(',').map(String::trim).filter(String::isNotEmpty)
        if (ids.isEmpty()) return
        try {
            auth.client().awaitTasks(ids, pollIntervalMs = 500L, timeoutMs = 60_000L)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }
}

/** 通用 BFS 分享目录递归搜索：防循环、限目录数与结果数，根目录错误上抛、子目录异常跳过。 */
internal suspend fun searchShareTreeBfs(
    rootParentId: String,
    keyword: String,
    maxDirs: Int = 200,
    maxResults: Int = 500,
    listDir: suspend (parentId: String) -> List<SharedLinkFile>,
): List<SharedLinkFile> {
    val kw = keyword.trim()
    if (kw.isEmpty()) return listDir(rootParentId)
    val queue = ArrayDeque<String>()
    val visited = HashSet<String>()
    val matches = LinkedHashMap<String, SharedLinkFile>()
    queue.add(rootParentId)
    visited.add(rootParentId)
    var visitedDirs = 0

    while (queue.isNotEmpty() && visitedDirs < maxDirs && matches.size < maxResults) {
        currentCoroutineContext().ensureActive()
        val currentDir = queue.removeFirst()
        visitedDirs++
        val entries = try {
            listDir(currentDir)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            if (visitedDirs == 1) throw error
            continue
        }
        for (entry in entries) {
            if (entry.name.contains(kw, ignoreCase = true) && matches.size < maxResults) {
                matches.putIfAbsent(entry.id, entry)
            }
            if (entry.isFolder && entry.id.isNotBlank() && visited.size < maxDirs && visited.add(entry.id)) {
                queue.add(entry.id)
            }
        }
    }
    return matches.values.sortedWith(
        compareByDescending<SharedLinkFile> { it.isFolder }.thenBy { it.name.lowercase() },
    )
}
