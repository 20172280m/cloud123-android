package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.data.CloudShareBackend
import com.cloud123.app.data.SharePage
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.data.ShareResultItem
import com.cloud123.app.data.SharesFetchResult
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlin.random.Random

/** 百度网盘我的分享后端（`share/record` / `share/set` / `share/cancel`）。 */
class BaiduShareBackend(
    private val http: BaiduHttpClient,
    private val fileBackend: BaiduFileBackend,
) : CloudShareBackend {

    override suspend fun list(cursor: String, keyword: String, limit: Int): SharePage {
        val page = cursor.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val safeLimit = limit.coerceIn(1, 100)
        val resp = http.getJson(
            url = BaiduConfig.API_SHARE_RECORD,
            query = mapOf(
                "channel" to "chunlei",
                "page" to page.toString(),
                "limit" to safeLimit.toString(),
                "order" to "ctime",
                "desc" to "1",
                "web" to "1",
                "app_id" to BaiduConfig.APP_ID,
                "clienttype" to "0",
            ),
        )
        val rows = BaiduMappers.extractJsonObjects(resp["list"])
        val kw = keyword.trim().lowercase()
        val records = rows.mapNotNull(BaiduMappers::toShareRecord)
            .let { list ->
                if (kw.isEmpty()) list
                else list.filter { it.shareName.lowercase().contains(kw) || it.shareKey.lowercase().contains(kw) }
            }
        val hasMore = rows.size >= safeLimit
        return SharePage(
            records = records,
            nextCursor = if (hasMore) (page + 1).toString() else "",
            hasMore = hasMore,
        )
    }

    override suspend fun cancel(shareId: String) {
        val cleanId = shareId.trim()
        require(cleanId.isNotEmpty()) { "分享 ID 无效" }
        val bdstoken = http.ensureBdsToken()
        http.postForm(
            url = BaiduConfig.API_SHARE_CANCEL,
            query = buildMap {
                put("channel", "chunlei")
                put("web", "1")
                put("app_id", BaiduConfig.APP_ID)
                put("clienttype", "0")
                if (bdstoken.isNotBlank()) put("bdstoken", bdstoken)
            },
            form = buildCancelForm(cleanId),
        )
    }

    override suspend fun create(name: String, fileIds: List<String>, password: String): String {
        require(fileIds.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        val fsIds = resolveFsIds(fileIds)
        if (fsIds.isEmpty()) throw ApiException("未能解析百度网盘文件 fs_id，请刷新目录后重试")
        val pwd = normalizeSharePassword(password)
        val bdstoken = http.ensureBdsToken()
        val resp = http.postForm(
            url = BaiduConfig.API_SHARE_SET,
            query = buildMap {
                put("web", "1")
                put("app_id", BaiduConfig.APP_ID)
                put("clienttype", "0")
                if (bdstoken.isNotBlank()) put("bdstoken", bdstoken)
            },
            form = listOf(
                "fid_list" to BaiduFileBackend.formatIdListJson(fsIds),
                "schannel" to "4",
                "channel_list" to "[]",
                "period" to "0",
                "pwd" to pwd,
            ),
        )
        val link = JsonDeep.findString(resp, listOf("link", "shorturl")).orEmpty()
        if (link.isBlank()) throw ApiException("百度网盘创建分享未返回链接")
        val normalizedLink = if (link.startsWith("http://") || link.startsWith("https://")) {
            link
        } else {
            BaiduConfig.sharePageUrl(link)
        }
        return if (pwd.isNotBlank() && !normalizedLink.contains("pwd=")) {
            "$normalizedLink?pwd=$pwd"
        } else {
            normalizedLink
        }
    }

    override suspend fun createSharesForFiles(
        files: List<PanFile>,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onResult: ((ShareResultItem) -> Unit)?,
    ): List<ShareResultItem> {
        val results = mutableListOf<ShareResultItem>()
        files.forEachIndexed { idx, file ->
            val targetId = file.s3KeyFlag.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: file.id
            val url = create(file.name, listOf(targetId), "")
            val pwd = if (url.contains("pwd=")) url.substringAfter("pwd=").substringBefore('&') else ""
            val copyText = if (pwd.isNotBlank()) {
                "${file.name}\n链接：$url\n提取码：$pwd"
            } else {
                "${file.name}\n链接：$url"
            }
            val item = ShareResultItem(
                name = file.name,
                url = url,
                copyText = copyText,
                reused = false,
                fileId = file.id,
            )
            results += item
            onResult?.invoke(item)
            onProgress?.invoke(idx + 1, files.size)
        }
        return results
    }

    override suspend fun listAll(keyword: String): SharesFetchResult {
        val all = mutableListOf<ShareRecord>()
        var cursor = "1"
        var complete = true
        repeat(50) {
            try {
                val page = list(cursor = cursor, keyword = keyword, limit = 100)
                all += page.records
                if (!page.hasMore || page.nextCursor.isBlank()) return SharesFetchResult(all, complete)
                cursor = page.nextCursor
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                complete = false
                return SharesFetchResult(all, complete)
            }
        }
        return SharesFetchResult(all, complete)
    }

    private suspend fun resolveFsIds(fileIds: List<String>): List<String> =
        fileIds.mapNotNull { raw ->
            val trimmed = raw.trim()
            when {
                trimmed.isEmpty() -> null
                trimmed.all(Char::isDigit) -> trimmed
                else -> runCatching { fileBackend.info(trimmed)?.s3KeyFlag }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            }
        }.distinct()

    internal companion object {
        private const val PWD_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"

        internal fun buildCancelForm(cleanId: String): List<Pair<String, String>> =
            listOf("shareid_list" to BaiduFileBackend.formatIdListJson(listOf(cleanId)))

        internal fun normalizeSharePassword(password: String): String {
            val clean = password.trim().filter(Char::isLetterOrDigit)
            if (clean.length == 4) return clean.lowercase()
            return buildString(4) {
                repeat(4) { append(PWD_ALPHABET[Random.nextInt(PWD_ALPHABET.length)]) }
            }
        }
    }
}
