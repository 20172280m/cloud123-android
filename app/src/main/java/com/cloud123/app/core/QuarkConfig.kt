package com.cloud123.app.core

import java.security.MessageDigest

/** 夸克网盘网页/PC Cookie 协议接口配置与凭据模型。 */
object QuarkConfig {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val DOWNLOAD_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/3.14.2 Chrome/112.0.5615.165 Electron/24.6.3 Safari/537.36 Channel/pckk_other_ch"
    const val REFERER = "https://pan.quark.cn/"
    const val ORIGIN = "https://pan.quark.cn"
    const val WEB_HOME = "https://pan.quark.cn/"
    const val API_BASE = "https://drive-pc.quark.cn/1/clouddrive"
    const val CLIENT_ID = "532"

    // 扫码登录与账户校验（CAS）
    const val API_QR_TOKEN = "https://uop.quark.cn/cas/ajax/getTokenForQrcodeLogin"
    const val API_QR_QUERY = "https://uop.quark.cn/cas/ajax/getServiceTicketByQrcodeToken"
    const val API_ACCOUNT_INFO = "https://pan.quark.cn/account/info"
    const val QR_SCAN_URL_FMT =
        "https://su.quark.cn/4_eMHBJ?uc_param_str=&token=%s&client_id=532&ssb=weblogin&uc_biz_str=S%%3Acustom%%7COPT%%3ASAREA%%400%%7COPT%%3AIMMERSIVE%%401%%7COPT%%3ABACK_BTN_STYLE%%400"

    // 会员与容量
    const val API_MEMBER = "$API_BASE/member"
    const val API_CAPACITY = "$API_BASE/capacity/detail"

    // 文件与目录
    const val API_FILE_SORT = "$API_BASE/file/sort"
    const val API_FILE_CATEGORY = "$API_BASE/file/category"
    const val API_FILE_SEARCH = "$API_BASE/file/search"
    const val API_FILE_INFO = "$API_BASE/file/info"
    const val API_FILE_CREATE = "$API_BASE/file"
    const val API_FILE_RENAME = "$API_BASE/file/rename"
    const val API_FILE_MOVE = "$API_BASE/file/move"
    const val API_FILE_COPY = "$API_BASE/file/copy"
    const val API_FILE_DELETE = "$API_BASE/file/delete"

    // 回收站
    const val API_RECYCLE_LIST = "$API_BASE/file/recycle/list"
    const val API_RECYCLE_RESTORE = "$API_BASE/file/recycle/restore"
    const val API_RECYCLE_REMOVE = "$API_BASE/file/recycle/remove"

    // 下载、播放与异步任务
    const val API_FILE_DOWNLOAD = "$API_BASE/file/download"
    const val API_FILE_PLAY = "$API_BASE/file/v2/play"
    const val API_TASK = "$API_BASE/task"

    // 分享管理与他人分享转存
    const val API_SHARE_CREATE = "$API_BASE/share"
    const val API_SHARE_PASSWORD = "$API_BASE/share/password"
    const val API_SHARE_MY_LIST = "$API_BASE/share/mypage/detail"
    const val API_SHARE_DELETE = "$API_BASE/share/delete"
    const val API_SHARE_TOKEN = "$API_BASE/share/sharepage/token"
    const val API_SHARE_DETAIL = "$API_BASE/share/sharepage/detail"
    const val API_SHARE_SAVE = "$API_BASE/share/sharepage/save"
    const val API_SHARE_UPDATE_LIST = "$API_BASE/share/update_list"
    const val API_SHARE_UPDATE_DELETE = "$API_BASE/share/update_record/delete"
    const val API_SHARE_PAGE_FMT = "https://pan.quark.cn/s/%s"

    const val MIN_REQUEST_INTERVAL_MS = 100L

    fun sharePageUrl(pwdId: String): String = API_SHARE_PAGE_FMT.format(pwdId.trim())

    fun qrScanUrl(token: String): String = QR_SCAN_URL_FMT.format(token.trim())

    private val SHARE_URL_REGEX = Regex(
        """https?://(?:pan\.)?quark\.cn/s/([A-Za-z0-9]+)(?:[?#][^\s]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val PWD_QUERY_REGEX = Regex("""[?&#](?:pwd|passcode|password|code)=([A-Za-z0-9]{4,8})""", RegexOption.IGNORE_CASE)
    private val PWD_TEXT_REGEX = Regex("""(?:提取码|提取密码|访问码|密码|pwd|passcode)[：:\s=]*([A-Za-z0-9]{4,8})""", RegexOption.IGNORE_CASE)

    /** 解析文本中的夸克分享链接与可选提取码，返回 `(起始下标, pwdId, passcode)`。 */
    fun parseShareLinkMatch(text: String): Triple<Int, String, String>? {
        val match = SHARE_URL_REGEX.find(text) ?: return null
        val pwdId = match.groupValues[1].trim()
        if (pwdId.isEmpty()) return null
        val fullUrl = match.value.replace("&amp;", "&", ignoreCase = true)
        val pwdFromQuery = PWD_QUERY_REGEX.find(fullUrl)?.groupValues?.getOrNull(1).orEmpty()
        val pwd = pwdFromQuery.ifBlank {
            PWD_TEXT_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty()
        }
        return Triple(match.range.first, pwdId, pwd)
    }
}

/**
 * 夸克网盘 Cookie 凭据：
 * - 至少需要 `__pus` 或 `__puus`（官方网页/PC 登录后写入）；
 * - 保留完整附加 Cookie（如 `__kps`、`__uid`、`__kt`、`ctoken`），避免接口风控缺失会话项。
 */
data class QuarkCredential(
    val pus: String = "",
    val puus: String = "",
    val rawCookie: String = "",
) {
    val isValid: Boolean get() = pus.isNotBlank() || puus.isNotBlank()

    fun toCookieHeader(): String {
        val merged = linkedMapOf<String, String>()
        if (rawCookie.isNotBlank()) {
            parseCookiePairs(rawCookie).forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
            }
        }
        if (pus.isNotBlank()) merged["__pus"] = pus
        if (puus.isNotBlank()) merged["__puus"] = puus
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** 读取指定 Cookie 字段值（如 `__uid`、`__kps`），缺失时返回空串。 */
    fun cookieValue(name: String): String {
        if (name.isBlank()) return ""
        return parseCookiePairs(toCookieHeader())[name].orEmpty().trim()
    }

    /**
     * 当服务端 JSON 未显式返回 `uid` / `user_id` 时生成稳定且按账号隔离的标识：
     * - 优先返回真实 `__uid` Cookie；
     * - 否则对 `__kps` / `__pus` / `__puus` 做 SHA-256 摘要并加 `qk_` 前缀，避免把会话令牌明文写入本地分区键。
     */
    fun stableFallbackUid(): String {
        cookieValue("__uid").takeIf { it.isNotEmpty() }?.let { return it }
        val seed = cookieValue("__kps").ifBlank { pus }.ifBlank { puus }.trim()
        if (seed.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest("quark-uid:$seed".toByteArray(Charsets.UTF_8))
        return "qk_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /** 合并服务端响应的 Set-Cookie，更新刷新后的 `__puus` 等字段；识别 `Max-Age<=0` 或空值清除指令。 */
    fun mergeSetCookies(setCookies: List<String>): QuarkCredential {
        if (setCookies.isEmpty()) return this
        val merged = linkedMapOf<String, String>()
        parseCookiePairs(toCookieHeader()).forEach { (k, v) -> merged[k] = v }
        setCookies.forEach { header ->
            val segments = header.split(';')
            val first = segments.firstOrNull()?.trim().orEmpty()
            val eq = first.indexOf('=')
            if (eq <= 0) return@forEach
            val key = first.substring(0, eq).trim()
            val value = first.substring(eq + 1).trim()
            if (key.isEmpty()) return@forEach
            val expiredByMaxAge = segments.drop(1).any { attr ->
                val trimmed = attr.trim()
                val attrEq = trimmed.indexOf('=')
                if (attrEq <= 0) return@any false
                val attrName = trimmed.substring(0, attrEq).trim()
                val attrVal = trimmed.substring(attrEq + 1).trim().toLongOrNull()
                attrName.equals("Max-Age", ignoreCase = true) && attrVal != null && attrVal <= 0L
            }
            if (expiredByMaxAge || value.isEmpty() || value.equals("deleted", ignoreCase = true)) {
                merged.remove(key)
            } else {
                merged[key] = value
            }
        }
        val nextPus = merged["__pus"].orEmpty()
        val nextPuus = merged["__puus"].orEmpty()
        return QuarkCredential(
            pus = nextPus,
            puus = nextPuus,
            rawCookie = merged.entries.joinToString("; ") { "${it.key}=${it.value}" },
        )
    }

    companion object {
        fun parseCookiePairs(raw: String): Map<String, String> {
            val cleaned = raw.trim()
                .removePrefix("Cookie:")
                .removePrefix("cookie:")
                .trim()
            if (cleaned.isEmpty() || !cleaned.contains('=')) return emptyMap()
            val map = linkedMapOf<String, String>()
            cleaned.split(';', '\n', '\r').forEach { segment ->
                val part = segment.trim()
                if (part.isEmpty()) return@forEach
                val eq = part.indexOf('=')
                if (eq <= 0 || eq >= part.lastIndex) return@forEach
                val key = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (value.isNotEmpty() && key !in map) {
                    map[key] = value
                }
            }
            return map
        }

        fun fromCookieString(raw: String): QuarkCredential? {
            val pairs = parseCookiePairs(raw)
            if (pairs.isEmpty()) return null
            val pus = pairs["__pus"].orEmpty()
            val puus = pairs["__puus"].orEmpty()
            if (pus.isBlank() && puus.isBlank()) return null
            return QuarkCredential(
                pus = pus,
                puus = puus,
                rawCookie = pairs.entries.joinToString("; ") { "${it.key}=${it.value}" },
            )
        }
    }
}
