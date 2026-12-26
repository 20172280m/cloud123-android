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
        val rootFiles = listAll(ref, "0")
        return if (kw.isEmpty()) rootFiles else rootFiles.filter { it.name.contains(kw, ignoreCase = true) }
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
            val firstItem = items.first()
            val storedAncestors = cached.ancestorByFolderId[firstItem.id].orEmpty()
            val parentAncestors = if (firstItem.isFolder && storedAncestors.isNotEmpty()) {
                storedAncestors.dropLast(1)
            } else {
                storedAncestors
            }
            val result = auth.client().restoreShare(
                shareId = ref.shareKey.trim(),
                passCodeToken = cached.passCodeToken,
                fileIds = items.map { it.id }.distinct(),
                toParentId = PikPakConfig.toApiParentId(targetParentId),
                ancestorIds = parentAncestors,
            )
            result.restoreTaskId
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun awaitSave(taskId: String) {
        if (taskId.isBlank()) return
        try {
            auth.client().awaitTasks(listOf(taskId), pollIntervalMs = 500L, timeoutMs = 60_000L)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }
}
