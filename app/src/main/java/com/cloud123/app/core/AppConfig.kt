package com.cloud123.app.core

/**
 * 传输常量：全部走官方 Android 客户端口径。
 * 宿主 https://api.123278.com/api、platform=android、app-version=3200、x-app-version=3.2.0、x-channel=1007；
 * 登录与业务同宿主（原生登录端点 /user/sign_in，参与 Android 签名）。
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

    const val PAGE_LIMIT = 100
    const val REQUEST_TIMEOUT_MS = 20_000L
    const val TOKEN_TTL_MS = 30L * 24 * 3600 * 1000
}
