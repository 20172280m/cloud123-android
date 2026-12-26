package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.data.CloudShareBackend
import com.cloud123.app.data.SharePage
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.ShareResultItem
import com.cloud123.app.data.SharesFetchResult
import com.cloud123.app.model.PanFile
import io.github.nihildigit.pikpak.createShare
import io.github.nihildigit.pikpak.deleteShares
import io.github.nihildigit.pikpak.listMyShares
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** PikPak 我的分享后端（复用 pikpak-kotlin 的 listMyShares / createShare / deleteShares）。 */
class PikPakShareBackend(
    private val auth: PikPakAuthRepository,
) : CloudShareBackend {

    override suspend fun list(cursor: String, keyword: String, limit: Int): SharePage = try {
        val safeLimit = limit.coerceIn(1, 100)
        val resp = auth.client().listMyShares(pageToken = cursor, pageSize = safeLimit)
        val kw = keyword.trim().lowercase()
        val records = resp.shares
            .map(PikPakMappers::toShareRecord)
            .let { items ->
                if (kw.isEmpty()) items
                else items.filter {
                    it.shareName.lowercase().contains(kw) || it.shareKey.lowercase().contains(kw)
                }
            }
        val next = resp.nextPageToken
        SharePage(
            records = records,
            nextCursor = next,
            hasMore = next.isNotEmpty(),
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun cancel(shareId: String) {
        val clean = shareId.trim()
        require(clean.isNotEmpty()) { "分享 ID 无效" }
        try {
            auth.client().deleteShares(listOf(clean))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun create(name: String, fileIds: List<String>, password: String): String =
        createWithExpiry(name, fileIds, password, expirationDays = -1)

    /** 支持指定有效期天数（-1 为永久有效，正数为天数，如 1/7/14/30）。 */
    suspend fun createWithExpiry(
        name: String,
        fileIds: List<String>,
        password: String,
        expirationDays: Int = -1,
    ): String {
        require(fileIds.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        require(expirationDays == -1 || expirationDays > 0) { "分享有效期天数无效：$expirationDays" }
        val cleanPwd = password.trim()
        if (cleanPwd.isNotEmpty() && !cleanPwd.matches(Regex("^[A-Za-z0-9]{4,10}$"))) {
            throw ApiException("PikPak 提取码需为 4~10 位字母或数字")
        }
        return try {
            val created = auth.client().createShare(
                fileIds = fileIds,
                requirePassCode = cleanPwd.isNotEmpty(),
                customPassCode = cleanPwd,
                expirationDays = expirationDays,
            )
            val url = created.shareUrl.ifBlank { PikPakConfig.shareUrl(created.shareId) }
            if (created.passCode.isNotBlank()) "$url 提取码：${created.passCode}" else url
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            PikPakMappers.rethrowAsAppError(error)
        }
    }

    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> = createSharesForFilesWithExpiry(files, expirationDays = -1, onProgress = onProgress, onResult = onResult)

    override suspend fun createSharesForFilesWithExpiry(
        files: List<PanFile>,
        expirationDays: Int,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> {
        require(expirationDays == -1 || expirationDays > 0) { "分享有效期天数无效：$expirationDays" }
        val results = mutableListOf<ShareResultItem>()
        val allowReuse = expirationDays == -1
        val existing = if (allowReuse) runCatching { listAll().records }.getOrDefault(emptyList()) else emptyList()
        files.forEachIndexed { idx, file ->
            currentCoroutineContext().ensureActive()
            val reuse = if (allowReuse) {
                existing.firstOrNull { !it.expired && it.fileIds.size == 1 && it.fileIds.first() == file.id }
            } else {
                null
            }
            val item = if (reuse != null) {
                val url = reuse.plainUrl
                val copyText = if (reuse.sharePwd.isNotBlank()) "${file.name}\n$url 提取码：${reuse.sharePwd}" else "${file.name}\n$url"
                ShareResultItem(name = file.name, url = url, copyText = copyText, reused = true, fileId = file.id)
            } else {
                val created = try {
                    auth.client().createShare(
                        fileIds = listOf(file.id),
                        requirePassCode = false,
                        expirationDays = expirationDays,
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    PikPakMappers.rethrowAsAppError(error)
                }
                val url = created.shareUrl.ifBlank { PikPakConfig.shareUrl(created.shareId) }
                val copyText = if (created.passCode.isNotBlank()) "${file.name}\n$url 提取码：${created.passCode}" else "${file.name}\n$url"
                ShareResultItem(name = file.name, url = url, copyText = copyText, reused = false, fileId = file.id)
            }
            results += item
            onResult?.invoke(item)
            onProgress?.invoke(idx + 1, files.size)
        }
        return results
    }

    override suspend fun listAll(keyword: String): SharesFetchResult {
        val collected = mutableListOf<ShareRecord>()
        var cursor = ""
        val seen = HashSet<String>()
        var complete = true
        repeat(50) {
            currentCoroutineContext().ensureActive()
            val page = try {
                list(cursor = cursor, keyword = keyword, limit = 100)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                complete = false
                return SharesFetchResult(collected, complete = false)
            }
            collected += page.records
            if (!page.hasMore || page.nextCursor.isEmpty() || !seen.add(page.nextCursor)) {
                return SharesFetchResult(collected, complete = complete)
            }
            cursor = page.nextCursor
        }
        return SharesFetchResult(collected, complete = complete)
    }
}
