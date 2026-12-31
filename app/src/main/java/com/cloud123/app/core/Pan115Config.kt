package com.cloud123.app.core

/** 115 网盘网页/浏览器端接口配置与凭据模型（遵循 115driver / 115drive-webdav 口径）。 */
object Pan115Config {
    const val USER_AGENT = "Mozilla/5.0 115Browser/23.9.3.2"
    const val REFERER = "https://115.com/"
    const val ORIGIN = "https://115.com"

    // 扫码登录与会话校验
    const val API_QRCODE_TOKEN_FMT = "https://qrcodeapi.115.com/api/1.0/%s/1.0/token"
    const val API_QRCODE_URL_FMT = "https://yun.115.com/scan/dg-%s"
    const val API_QRCODE_STATUS = "https://qrcodeapi.115.com/get/status/"
    const val API_QRCODE_LOGIN_FMT = "https://passportapi.115.com/app/1.0/%s/1.0/login/qrcode"
    const val API_STATUS_CHECK = "https://my.115.com/?ct=guide&ac=status"
    const val API_USER_NAV = "https://my.115.com/?ct=ajax&ac=nav"
    const val API_SPACE_INFO = "https://webapi.115.com/files/index_info"

    // 文件与目录
    const val API_FILES = "https://webapi.115.com/files"
    const val API_FILE_TOP = "https://webapi.115.com/files/top"
    const val API_FILE_STAR = "https://webapi.115.com/files/star"
    const val API_SPACE_SUMMARY = "https://webapi.115.com/user/space_summury"
    const val API_FILES_SEARCH = "https://webapi.115.com/files/search"
    const val API_FILE_INFO = "https://webapi.115.com/files/get_info"
    const val API_DIR_ADD = "https://webapi.115.com/files/add"
    const val API_FILE_MOVE = "https://webapi.115.com/files/move"
    const val API_FILE_COPY = "https://webapi.115.com/files/copy"
    const val API_FILE_RENAME = "https://webapi.115.com/files/batch_rename"
    const val API_FILE_DELETE = "https://webapi.115.com/rb/delete"
    const val API_CATEGORY_GET = "https://webapi.115.com/category/get"

    // 回收站
    const val API_RECYCLE_LIST = "https://webapi.115.com/rb"
    const val API_RECYCLE_REVERT = "https://webapi.115.com/rb/revert"
    const val API_RECYCLE_CLEAN = "https://webapi.115.com/rb/clean"

    // 直链下载/播放
    const val API_CHROME_DOWNURL = "https://proapi.115.com/app/chrome/downurl"

    // 离线下载
    const val API_OFFLINE_LIST = "https://lixian.115.com/lixian/?ct=lixian&ac=task_lists"
    const val API_OFFLINE_WEB_LIST = "https://clouddownload.115.com/web/?ac=task_lists"
    const val API_OFFLINE_ADD_URLS = "https://lixian.115.com/lixianssp/?ac=add_task_urls"
    const val API_OFFLINE_DEL = "https://lixian.115.com/lixian/?ct=lixian&ac=task_del"
    const val API_OFFLINE_QUOTA = "https://lixian.115.com/lixian/?ct=lixian&ac=get_quota_info"
    const val API_OFFLINE_SPACE = "https://115.com/?ct=offline&ac=space"
    const val API_OFFLINE_ADD_WEB = "https://115.com/web/lixian/?ct=lixian&ac=add_task_url"

    // 分享与转存
    const val API_SHARE_LIST = "https://webapi.115.com/share/slist"
    const val API_SHARE_SEND = "https://webapi.115.com/share/send"
    const val API_SHARE_UPDATE = "https://webapi.115.com/share/updateshare"
    const val API_SHARE_SNAP = "https://115cdn.com/webapi/share/snap"
    const val API_SHARE_RECEIVE = "https://webapi.115.com/share/receive"

    // 老乡（https://115.com/chat）
    const val CHAT_REFERER = "https://115.com/chat"
    const val PMSG_BASE = "https://pmsg.115.com"
    const val MSG_BASE = "https://msg.115.com"
    const val HOME_BASE = "https://home.115.com/"
    const val API_CHAT_CONTACTS = "$PMSG_BASE/api/1.0/web/2.0/contact/ls"
    const val API_CHAT_FRIENDS = "$PMSG_BASE/api/1.0/web/26.0/friend/list"
    const val API_CHAT_FRIEND_SEARCH = "$PMSG_BASE/api/1.0/web/26.0/friend/search"
    const val API_CHAT_FRIEND_ADD_REQ = "$PMSG_BASE/api/1.0/web/2.0/friend/add_friend_request"
    const val API_CHAT_FRIEND_ACCEPT = "$PMSG_BASE/api/1.0/web/2.0/friend/add_friend"
    const val API_CHAT_FRIEND_CHECK_LIST = "$PMSG_BASE/api/1.0/web/26.0/friend/check_list"
    const val API_CHAT_GROUP_LIST = "$PMSG_BASE/api/1.0/web/26.0/round_table/list"
    const val API_CHAT_HISTORY = "$PMSG_BASE/api/1.0/web/1.0/chat_history/ls"
    const val API_CHAT_SEARCH = "$PMSG_BASE/api/1.0/web/26.0/message_history/search"
    const val API_CHAT_SEND = "$PMSG_BASE/api/1.0/web/1.0/chat/send"
    const val API_CHAT_FORWARD = "$PMSG_BASE/api/1.0/web/26.0/chat/m_send"
    const val API_CHAT_RECEIVE_FILES = "$PMSG_BASE/api/1.0/web/26.0/chat_history/receive_files"
    const val API_CHAT_SET_READ = "$PMSG_BASE/api/1.0/web/1.0/chat/set_read"
    const val API_CHAT_RECALL = "$PMSG_BASE/api/1.0/web/2.0/chat_history/take_back"
    const val API_CHAT_DELETE_HISTORY = "$PMSG_BASE/api/1.0/web/1.0/chat_history/delete"
    const val API_CHAT_NOTICE_CHANNELS = "$PMSG_BASE/api/1.0/web/26.0/notice/channels"
    const val API_CHAT_SYSTEM_NOTICES = "$MSG_BASE/"
    const val API_CHAT_NOTICES_GETS = "${HOME_BASE}api/1.0/web/1.0/notices/gets"

    const val OFFLINE_APP_VER = "27.0.0.7"
    const val MIN_REQUEST_INTERVAL_MS = 120L

    fun shareReferer(shareCode: String, receiveCode: String): String =
        "https://115cdn.com/s/$shareCode?password=$receiveCode&"
}

/** 115 扫码登录端分组。 */
enum class Pan115QrGroup(val label: String) {
    RECOMMENDED("网页与小程序（推荐）"),
    TV("电视大屏"),
    MANAGE("115 管理（独立通道）"),
    MOBILE("手机与平板"),
    DESKTOP("桌面客户端"),
}

/**
 * 扫码登录对应的客户端类型（完整覆盖 115 官方现行 20 个可用登录端，口径同 p115client AVAILABLE_APPS）。
 * 选择不同端可避免与手机/网页等常用会话互相顶号。
 */
enum class Pan115QrApp(
    val key: String,
    val label: String,
    val group: Pan115QrGroup,
    val officialName: String,
) {
    // 网页与小程序（推荐）
    WEB("web", "网页端", Pan115QrGroup.RECOMMENDED, "115生活_网页端"),
    ALIPAY_MINI("alipaymini", "支付宝小程序", Pan115QrGroup.RECOMMENDED, "115生活_支付宝小程序"),
    WECHAT_MINI("wechatmini", "微信小程序", Pan115QrGroup.RECOMMENDED, "115生活_微信小程序端"),

    // 电视大屏
    TV("tv", "安卓TV", Pan115QrGroup.TV, "115生活_安卓电视端"),
    APPLE_TV("apple_tv", "Apple TV", Pan115QrGroup.TV, "115生活_苹果电视端"),

    // 115 管理（独立通道）
    QANDROID("qandroid", "管理·安卓", Pan115QrGroup.MANAGE, "115管理_安卓端"),
    QIOS("qios", "管理·iOS", Pan115QrGroup.MANAGE, "115管理_苹果端"),
    QIPAD("qipad", "管理·iPad", Pan115QrGroup.MANAGE, "115管理_苹果平板端"),
    QHARMONY("qharmony", "管理·鸿蒙", Pan115QrGroup.MANAGE, "115管理_鸿蒙端"),

    // 手机与平板
    ANDROID("android", "安卓端", Pan115QrGroup.MOBILE, "115生活_安卓端"),
    APP_115_ANDROID("115android", "115·安卓", Pan115QrGroup.MOBILE, "115_安卓端"),
    IOS("ios", "iOS端", Pan115QrGroup.MOBILE, "115生活_苹果端"),
    APP_115_IOS("115ios", "115·iOS", Pan115QrGroup.MOBILE, "115_苹果端"),
    IPAD("ipad", "iPad端", Pan115QrGroup.MOBILE, "115生活_苹果平板端"),
    APP_115_IPAD("115ipad", "115·iPad", Pan115QrGroup.MOBILE, "115_苹果平板端"),
    HARMONY("harmony", "鸿蒙端", Pan115QrGroup.MOBILE, "115_鸿蒙端"),

    // 桌面客户端
    OS_WINDOWS("os_windows", "Windows", Pan115QrGroup.DESKTOP, "115生活_Windows端"),
    OS_MAC("os_mac", "macOS", Pan115QrGroup.DESKTOP, "115生活_macOS端"),
    OS_LINUX("os_linux", "Linux", Pan115QrGroup.DESKTOP, "115生活_Linux端"),
    OS_HARMONY("os_harmony", "鸿蒙电脑", Pan115QrGroup.DESKTOP, "115生活_鸿蒙电脑端");

    companion object {
        fun fromKey(raw: String?): Pan115QrApp =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: WEB
    }
}

/** 115 Cookie 核心凭据：UID、CID、SEID 必填，KID 可选（兼容旧 Cookie）。 */
data class Pan115Credential(
    val uid: String = "",
    val cid: String = "",
    val seid: String = "",
    val kid: String = "",
) {
    val isValid: Boolean get() = uid.isNotBlank() && cid.isNotBlank() && seid.isNotBlank()

    /** 从 UID 中提取纯数字用户 ID（形如 `123456_A1_1700000000`）。 */
    val numericUserId: String get() = uid.substringBefore('_').filter(Char::isDigit)

    fun toCookieHeader(): String = buildList {
        if (uid.isNotBlank()) add("UID=$uid")
        if (cid.isNotBlank()) add("CID=$cid")
        if (seid.isNotBlank()) add("SEID=$seid")
        if (kid.isNotBlank()) add("KID=$kid")
    }.joinToString("; ")

    companion object {
        /** 宽容解析完整浏览器 Cookie 串、分号/换行分隔片段或去前缀字符串。 */
        fun fromCookieString(raw: String): Pan115Credential? {
            val cleaned = raw.trim()
                .removePrefix("Cookie:")
                .removePrefix("cookie:")
                .trim()
            if (cleaned.isEmpty()) return null
            val map = mutableMapOf<String, String>()
            cleaned.split(';', '\n', '\r').forEach { segment ->
                val part = segment.trim()
                if (part.isEmpty()) return@forEach
                val eq = part.indexOf('=')
                if (eq <= 0 || eq >= part.lastIndex) return@forEach
                val key = part.substring(0, eq).trim().uppercase()
                val value = part.substring(eq + 1).trim()
                if (value.isNotEmpty()) map[key] = value
            }
            val uid = map["UID"].orEmpty()
            val cid = map["CID"].orEmpty()
            val seid = map["SEID"].orEmpty()
            val kid = map["KID"].orEmpty()
            if (uid.isBlank() || cid.isBlank() || seid.isBlank()) return null
            return Pan115Credential(uid = uid, cid = cid, seid = seid, kid = kid)
        }
    }
}
