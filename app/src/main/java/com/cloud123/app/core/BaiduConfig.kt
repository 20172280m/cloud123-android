package com.cloud123.app.core

/** 百度网盘网页/客户端 Cookie 协议接口配置与凭据模型。 */
object BaiduConfig {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val DOWNLOAD_USER_AGENT =
        "netdisk;P2SP;3.0.0.8;netdisk;11.12.3;ANG-AN00;android-android;10.0;JSbridge4.4.0;jointBridge;1.1.0;"
    const val MOBILE_USER_AGENT = "netdisk;13.40.5;iPhone;ios-iphone;18.7;zh-Hans_CN"
    const val PAN_USER_AGENT = "pan.baidu.com"
    const val REFERER = "https://pan.baidu.com/disk/main"
    const val DLINK_REFERER = "https://pan.baidu.com/"
    const val ORIGIN = "https://pan.baidu.com"
    const val APP_ID = "250528"

    // 扫码登录与通行证换票
    const val API_QRCODE_GET = "https://passport.baidu.com/v2/api/getqrcode"
    const val API_QRCODE_POLL = "https://passport.baidu.com/channel/unicast"
    const val API_QRCODE_LOGIN = "https://passport.baidu.com/v3/login/main/qrbdusslogin"
    const val API_PASSPORT_AUTH = "https://passport.baidu.com/v3/login/api/auth/"
    const val API_DISK_HOME = "https://pan.baidu.com/disk/main"
    const val API_TEMPLATE_VAR = "https://pan.baidu.com/api/gettemplatevariable"

    // 用户与容量
    const val API_USER_INFO = "https://pan.baidu.com/rest/2.0/xpan/nas"
    const val API_QUOTA = "https://pan.baidu.com/api/quota"
    const val API_PCS_QUOTA = "https://pcs.baidu.com/rest/2.0/pcs/quota"

    // 文件与目录
    const val API_LIST = "https://pan.baidu.com/api/list"
    const val API_CATEGORY_LIST = "https://pan.baidu.com/api/categorylist"
    const val API_SEARCH = "https://pan.baidu.com/api/search"
    const val API_CREATE = "https://pan.baidu.com/api/create"
    const val API_FILEMANAGER = "https://pan.baidu.com/api/filemanager"
    const val API_FILEMETAS = "https://pan.baidu.com/rest/2.0/xpan/multimedia"
    const val API_WEB_FILEMETAS = "https://pan.baidu.com/api/filemetas"

    // 回收站
    const val API_RECYCLE_LIST = "https://pan.baidu.com/api/recycle/list"
    const val API_RECYCLE_RESTORE = "https://pan.baidu.com/api/recycle/restore"
    const val API_RECYCLE_DELETE = "https://pan.baidu.com/api/recycle/delete"
    const val API_RECYCLE_CLEAR = "https://pan.baidu.com/api/recycle/clear"

    // 下载与流媒体播放
    const val API_PCS_FILE = "https://pcs.baidu.com/rest/2.0/pcs/file"
    const val API_PCS_DOWNLOAD = "https://d.pcs.baidu.com/rest/2.0/pcs/file"
    const val API_STREAMING = "https://pan.baidu.com/api/streaming"

    // 分享管理与他人分享转存
    const val API_SHARE_RECORD = "https://pan.baidu.com/share/record"
    const val API_SHARE_SET = "https://pan.baidu.com/share/set"
    const val API_SHARE_CANCEL = "https://pan.baidu.com/share/cancel"
    const val API_SHARE_VERIFY = "https://pan.baidu.com/share/verify"
    const val API_SHARE_LIST = "https://pan.baidu.com/share/list"
    const val API_SHARE_TRANSFER = "https://pan.baidu.com/share/transfer"
    const val API_SHARE_SUBSCRIBE = "https://pan.baidu.com/share/subscribe"
    const val API_TRANSFER_LIST = "https://pan.baidu.com/transfer/list"
    const val API_TRANSFER_CARD = "https://pan.baidu.com/transfer/card"
    const val API_SHARE_PAGE_FMT = "https://pan.baidu.com/s/%s"

    const val MIN_REQUEST_INTERVAL_MS = 100L

    fun sharePageUrl(shortUrl: String): String {
        val normalized = normalizeShareKey(shortUrl)
        return API_SHARE_PAGE_FMT.format(normalized)
    }

    /** 百度网页分享链接常带首位 `1`（如 `1abcDEF`），`share/verify` 与 `share/list` 的 `surl/shorturl` 通常去掉首位 `1`。 */
    fun toApiSurl(shareKey: String): String {
        val clean = shareKey.trim()
        return if (clean.length > 1 && clean.startsWith("1")) clean.substring(1) else clean
    }

    /** 完整分享码统一补齐首位 `1`，用于拼装规范的 `https://pan.baidu.com/s/1xxx` 链接。 */
    fun normalizeShareKey(shareKey: String): String {
        val clean = shareKey.trim()
        return when {
            clean.isEmpty() -> ""
            clean.startsWith("1") -> clean
            else -> "1$clean"
        }
    }
}

/** 百度网盘 Cookie 核心凭据：BDUSS 必填，STOKEN 推荐（缺失时自动通过通行证接口补换）。 */
data class BaiduCredential(
    val bduss: String = "",
    val stoken: String = "",
    val baiduid: String = "",
    val ptoken: String = "",
) {
    val isValid: Boolean get() = bduss.isNotBlank()

    fun toCookieHeader(extraCookies: Map<String, String> = emptyMap()): String = buildList {
        if (bduss.isNotBlank()) add("BDUSS=$bduss")
        if (stoken.isNotBlank()) add("STOKEN=$stoken")
        if (baiduid.isNotBlank()) add("BAIDUID=$baiduid")
        if (ptoken.isNotBlank()) add("PTOKEN=$ptoken")
        extraCookies.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) add("$k=$v")
        }
    }.joinToString("; ")

    companion object {
        /**
         * 宽容解析完整浏览器 Cookie 串、分号/换行分隔片段，或直接粘贴的裸 BDUSS 值。
         */
        fun fromCookieString(raw: String): BaiduCredential? {
            val cleaned = raw.trim()
                .removePrefix("Cookie:")
                .removePrefix("cookie:")
                .trim()
            if (cleaned.isEmpty()) return null
            if (!cleaned.contains('=')) {
                val bare = cleaned.trim('"', '\'', ' ')
                return if (bare.length >= 32 && bare.none { it.isWhitespace() || it == ';' }) {
                    BaiduCredential(bduss = bare)
                } else {
                    null
                }
            }
            val map = mutableMapOf<String, String>()
            cleaned.split(';', '\n', '\r').forEach { segment ->
                val part = segment.trim()
                if (part.isEmpty()) return@forEach
                val eq = part.indexOf('=')
                if (eq <= 0 || eq >= part.lastIndex) return@forEach
                val key = part.substring(0, eq).trim().uppercase()
                val value = part.substring(eq + 1).trim()
                if (value.isNotEmpty() && key !in map) {
                    map[key] = value
                }
            }
            val bduss = map["BDUSS"].orEmpty()
            if (bduss.isBlank()) return null
            return BaiduCredential(
                bduss = bduss,
                stoken = map["STOKEN"].orEmpty(),
                baiduid = map["BAIDUID"].orEmpty(),
                ptoken = map["PTOKEN"].orEmpty(),
            )
        }
    }
}
