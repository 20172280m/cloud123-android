package com.cloud123.app.core

/**
 * 传输常量。2026-12-03 起按官方 Android 客户端口径走：
 * 宿主 https://api.123278.com/api、platform=android、app-version=3200、x-app-version=3.2.0、x-channel=1007。
 * 登录与业务同宿主（官方 Flutter 端 interface_config.json 的 login 即为 /api/user/sign_in）。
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

    // 登录走已实测的登录中心口径（鸿蒙逆向规格 + 我们旧版）：user.123pan.cn + web/3 + 动态签名。
    // 原作者版把登录发到业务宿主 api.123278.com 且不带签名，用户真机反馈登录不了，故改回此口径。
    const val LOGIN_BASE = "https://user.123pan.cn/api"
    const val LOGIN_PLATFORM = "web"
    const val LOGIN_VERSION = "3"
    const val LOGIN_ORIGIN = "https://www.123pan.com"
    const val LOGIN_REFERER = "https://www.123pan.com/"

    const val PAGE_LIMIT = 100
    const val REQUEST_TIMEOUT_MS = 20_000L
    const val TOKEN_TTL_MS = 30L * 24 * 3600 * 1000
}
