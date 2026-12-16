package com.cloud123.app.core

/**
 * 传输常量：默认走官方 Android 客户端口径。
 * 宿主 https://api.123278.com/api、platform=android、app-version=3200、x-app-version=3.2.0、x-channel=1007；
 * 登录与业务同宿主（原生登录端点 /user/sign_in，参与 Android 签名）。
 * 网页口径代码保留作备份（见 USE_WEB_API_BACKUP），默认不启用。
 */
object AppConfig {
    const val API_BASE = "https://api.123278.com/api"
    const val API_PATH = "/api"
    const val PLATFORM = "android"
    const val SIGN_VERSION = "3200"
    const val APP_VERSION = "3.2.0"
    const val CHANNEL = "1007"
    const val ORIGIN = "https://api.123278.com"
    const val REFERER = "https://api.123278.com/"

    /**
     * 网页口径备份开关：默认 false，全部走安卓口径。
     * 改 true 后，登录、云解压、挂载、离线提交、文件复制、文件夹统计、
     * 播放直链、分享内搜索切回原网页口径（webApi/webDetail/登录中心），
     * 安卓口径出问题时可一键切回，无需恢复已删代码。
     */
    const val USE_WEB_API_BACKUP = false

    // 网页口径备份：登录走登录中心（鸿蒙逆向规格 + 我们旧版实测口径）：user.123pan.cn + web/3 + 动态签名。
    const val LOGIN_BASE = "https://user.123pan.cn/api"
    const val LOGIN_PLATFORM = "web"
    const val LOGIN_VERSION = "3"
    const val LOGIN_ORIGIN = "https://www.123pan.com"
    const val LOGIN_REFERER = "https://www.123pan.com/"

    const val PAGE_LIMIT = 100
    const val REQUEST_TIMEOUT_MS = 20_000L
    const val TOKEN_TTL_MS = 30L * 24 * 3600 * 1000
}
