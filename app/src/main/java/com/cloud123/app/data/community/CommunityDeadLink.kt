package com.cloud123.app.data.community

import com.cloud123.app.BuildConfig
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

data class CommunityDeadLinkStatus(
    val tid: String,
    val reports: Int,
    val lastReportedAt: Long,
    /** First 16 hex chars of the share-key hash; the Worker never returns the full hash. */
    val linkHashPrefix: String,
)

internal const val COMMUNITY_LINK_HASH_PREFIX_LENGTH = 16

internal fun communityLinkHashPrefix(linkHash: String): String =
    linkHash.take(COMMUNITY_LINK_HASH_PREFIX_LENGTH)

enum class DeadLinkErrorType(val wireValue: String) {
    EXPIRED("expired"),
    DELETED("deleted"),
    NOT_FOUND("not_found"),
}

/** Hashes only the share key; passwords, query parameters, paths, and host names are excluded. */
fun shareKeyHash(shareKey: String): String {
    require(shareKey.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "分享标识无效" }
    return MessageDigest.getInstance("SHA-256")
        .digest(shareKey.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

fun classifyDeadLinkError(message: String?, code: Int): DeadLinkErrorType? {
    if (code in setOf(401, 403, 408, 429) || code in 500..599) return null
    val text = message.orEmpty().trim().lowercase(Locale.ROOT)
    if (text.isEmpty() || listOf(
            "验证码", "验证", "captcha", "密码", "password", "passcode", "提取码", "账户", "认证", "授权",
            "权限", "无权", "登录", "访问受限", "access denied",
            "token", "session", "请求过于频繁", "频率限制", "rate limit", "rate-limit", "too many requests",
            "permission", "unauthorized", "forbidden", "authentication", "credential", "login", "sign in",
            "timeout", "timed out", "超时", "network", "网络", "connection", "connect", "socket", "dns",
            "ssl", "unreachable", "failed to fetch", "temporar", "unavailable", "稍后重试", "请重试",
            "服务器", "服务异常", "系统繁忙", "正在维护", "bad gateway", "gateway timeout",
        ).any(text::contains)
    ) return null

    return when {
        listOf("过期", "已失效", "超过有效期", "expired", "expiration").any(text::contains) -> DeadLinkErrorType.EXPIRED
        listOf("已删除", "被删除", "已移除", "deleted", "removed").any(text::contains) -> DeadLinkErrorType.DELETED
        listOf("不存在", "未找到", "找不到", "not found", "does not exist", "no such share").any(text::contains) -> DeadLinkErrorType.NOT_FOUND
        code == 410 -> DeadLinkErrorType.EXPIRED
        code == 404 -> DeadLinkErrorType.NOT_FOUND
        else -> null
    }
}

internal fun normalizeCommunityDeadLinkTids(tids: List<String>): List<String> {
    val unique = tids.distinct().take(MAX_COMMUNITY_DEAD_LINK_TIDS)
    require(unique.all { it.matches(Regex("[0-9]{1,20}")) }) { "帖子 ID 无效" }
    return unique
}

internal fun parseCommunityDeadLinkStatuses(payload: String, requestedTids: Set<String>): List<CommunityDeadLinkStatus> {
    val root = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return emptyList()
    val items = root["items"] as? JsonArray ?: return emptyList()
    val statuses = linkedMapOf<Pair<String, String>, CommunityDeadLinkStatus>()
    items.forEach { element ->
        val item = element as? JsonObject ?: return@forEach
        val tid = item.stringValue("tid") ?: return@forEach
        val reports = item.stringValue("reports")?.toIntOrNull() ?: return@forEach
        val lastReportedAt = item.stringValue("lastReportedAt")?.toLongOrNull() ?: return@forEach
        val hashPrefix = item.stringValue("linkHashPrefix") ?: return@forEach
        if (tid !in requestedTids || !tid.matches(Regex("[0-9]{1,20}")) || reports < MIN_DEAD_LINK_REPORTS ||
            lastReportedAt < 0 || !hashPrefix.matches(Regex("[a-f0-9]{16}")) ||
            item.stringValue("status") != "suspected_dead"
        ) return@forEach
        val status = CommunityDeadLinkStatus(tid, reports, lastReportedAt, hashPrefix)
        val key = tid to hashPrefix
        if (status.lastReportedAt > (statuses[key]?.lastReportedAt ?: -1L)) statuses[key] = status
    }
    return statuses.values.sortedWith(compareBy<CommunityDeadLinkStatus> { it.tid }.thenByDescending { it.lastReportedAt })
}

private fun JsonObject.stringValue(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** Clear only a warning for the exact link currently being checked. */
fun shouldClearDeadLink(status: CommunityDeadLinkStatus?, currentHash: String): Boolean =
    currentHash.matches(Regex("[a-f0-9]{64}")) &&
        status?.linkHashPrefix == communityLinkHashPrefix(currentHash)

/** A newly visible link proves older reported hashes on this thread were replaced. */
internal fun replacedDeadLinkHashPrefixes(
    statuses: List<CommunityDeadLinkStatus>,
    tid: String,
    currentHash: String,
): List<String> = if (!tid.matches(Regex("[0-9]{1,20}")) || !currentHash.matches(Regex("[a-f0-9]{64}"))) {
    emptyList()
} else {
    val currentPrefix = communityLinkHashPrefix(currentHash)
    statuses.asSequence().filter { it.tid == tid && it.linkHashPrefix != currentPrefix }
        .map { it.linkHashPrefix }.filter { it.matches(Regex("[a-f0-9]{16}")) }.distinct().toList()
}

fun formatCommunityDeadLinkDate(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneOffset.UTC).format(DateTimeFormatter.ISO_LOCAL_DATE)

private const val MAX_COMMUNITY_DEAD_LINK_TIDS = 50
private const val MIN_DEAD_LINK_REPORTS = 2
private const val MAX_WORKER_RESPONSE_BYTES = 16L * 1024
private const val COMMUNITY_DEAD_LINK_WORKER_URL = "https://cdl.942695.xyz"

/** Reports contain only a forum tid, a one-way share-key hash, and a classified error. */
object CommunityDeadLinkApi {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client by lazy {
        Http.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private sealed interface WorkerPostResult {
        data class Success(val body: JsonObject) : WorkerPostResult
        data class ClientRejected(val status: Int) : WorkerPostResult
        data object TransientFailure : WorkerPostResult
    }

    suspend fun queryStatuses(tids: List<String>): List<CommunityDeadLinkStatus> {
        if (!CommunitySessionStore.deadLinkSharingEnabled()) return emptyList()
        val validated = try { normalizeCommunityDeadLinkTids(tids) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return emptyList() }
        if (validated.isEmpty()) return emptyList()
        val payload = buildJsonObject { put("tids", JsonArray(validated.map { kotlinx.serialization.json.JsonPrimitive(it) })) }
        val response = when (val first = post("/v1/status", payload)) {
            is WorkerPostResult.Success -> first.body
            is WorkerPostResult.ClientRejected -> return emptyList()
            WorkerPostResult.TransientFailure ->
                (post("/v1/status", payload) as? WorkerPostResult.Success)?.body ?: return emptyList()
        }
        return parseCommunityDeadLinkStatuses(response.toString(), validated.toSet())
    }

    suspend fun reportDead(tid: String, shareKey: String, errorType: DeadLinkErrorType): Int? {
        if (!CommunitySessionStore.deadLinkSharingEnabled()) return null
        val validTid = try { normalizeCommunityDeadLinkTids(listOf(tid)).single() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return null }
        val hash = try { shareKeyHash(shareKey) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return null }
        val payload = buildJsonObject {
            put("tid", validTid)
            put("linkHash", hash)
            put("errorType", errorType.wireValue)
            put("appVersion", BuildConfig.VERSION_NAME)
        }
        val response = (post("/v1/report", payload) as? WorkerPostResult.Success)?.body ?: return null
        return response.stringValue("reports")?.toIntOrNull()
    }

    suspend fun reportAlive(tid: String, shareKey: String): Boolean {
        val hash = try { shareKeyHash(shareKey) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return false }
        return reportAliveHashPrefix(tid, communityLinkHashPrefix(hash))
    }

    /** Clears only a previously reported hash prefix, including a link replaced in the thread body. */
    suspend fun reportAliveHashPrefix(tid: String, linkHashPrefix: String): Boolean {
        if (!CommunitySessionStore.deadLinkSharingEnabled()) return false
        val validTid = try { normalizeCommunityDeadLinkTids(listOf(tid)).single() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return false }
        if (!linkHashPrefix.matches(Regex("[a-f0-9]{16}"))) return false
        val response = (post("/v1/alive", buildJsonObject {
            put("tid", validTid)
            put("linkHashPrefix", linkHashPrefix)
        }) as? WorkerPostResult.Success)?.body ?: return false
        return response.stringValue("ok") == "true" && response.stringValue("cleared") == "true"
    }

    suspend fun reportAliveHash(tid: String, linkHash: String): Boolean =
        reportAliveHashPrefix(tid, if (linkHash.length == 64) communityLinkHashPrefix(linkHash) else linkHash)

    private suspend fun post(path: String, payload: JsonObject): WorkerPostResult {
        if (COMMUNITY_DEAD_LINK_WORKER_URL.isBlank()) {
            currentCoroutineContext().ensureActive()
            return WorkerPostResult.ClientRejected(0)
        }
        return try {
            val request = Request.Builder()
                .url("$COMMUNITY_DEAD_LINK_WORKER_URL$path")
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            CancellableHttp.use(client.newCall(request)) { response, job ->
                val body = response.body?.byteStream()?.use { input ->
                    BoundedInput.read(input, MAX_WORKER_RESPONSE_BYTES) { job.ensureActive() }.toString(Charsets.UTF_8)
                }.orEmpty()
                when {
                    response.isSuccessful -> {
                        val parsed = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                        if (parsed != null) WorkerPostResult.Success(parsed) else WorkerPostResult.TransientFailure
                    }
                    response.code in 400..499 && response.code != 408 -> WorkerPostResult.ClientRejected(response.code)
                    else -> WorkerPostResult.TransientFailure
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            WorkerPostResult.TransientFailure
        }
    }
}

internal data class CommunityDeadLinkTransferContext(
    val tid: String,
    val replacedLinkHashes: Set<String>,
)

internal fun shouldReportDeadLinkFromDirectory(parentId: Long): Boolean = parentId == 0L

/** Ephemeral hand-off between community transfer and the shared-link screen; never persisted. */
object CommunityDeadLinkContext {
    private data class Pending(
        val tid: String,
        val linkHash: String,
        val replacedLinkHashes: Set<String>,
        val expiresAt: Long,
    )
    private var pending: Pending? = null

    @Synchronized
    fun remember(tid: String, shareKey: String, replacedLinkHashes: Set<String> = emptySet()) {
        if (runCatching { normalizeCommunityDeadLinkTids(listOf(tid)) }.isFailure) return
        val hash = runCatching { shareKeyHash(shareKey) }.getOrNull() ?: return
        val replaced = replacedLinkHashes
            .map { if (it.matches(Regex("[a-f0-9]{64}"))) communityLinkHashPrefix(it) else it }
            .filter { it.matches(Regex("[a-f0-9]{16}")) && it != communityLinkHashPrefix(hash) }
            .take(MAX_COMMUNITY_DEAD_LINK_TIDS)
            .toSet()
        pending = Pending(tid, hash, replaced, System.currentTimeMillis() + 2 * 60 * 1000)
    }

    @Synchronized
    internal fun consume(linkHash: String): CommunityDeadLinkTransferContext? {
        val current = pending
        pending = null
        if (current == null || current.expiresAt < System.currentTimeMillis() || current.linkHash != linkHash) return null
        return CommunityDeadLinkTransferContext(current.tid, current.replacedLinkHashes)
    }
}
