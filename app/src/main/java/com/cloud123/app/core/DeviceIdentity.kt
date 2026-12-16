package com.cloud123.app.core

import android.os.Build

/**
 * 请求设备头，口径与官方 Android 端一致（Android profile 使用 Redmi 22101317C 的设备值）。
 * 真机取 Build 值，模拟器也能给出合理型号。
 */
object DeviceIdentity {
    private val model: String
        get() = Build.MODEL?.takeIf { it.isNotBlank() } ?: "22101317C"

    private val osVersion: String
        get() = "Android_${Build.VERSION.RELEASE}"

    fun headers(): Map<String, String> {
        val device = model
        val androidVersion = Build.VERSION.RELEASE ?: "12"
        return mapOf(
            "devicename" to "Redmi",
            "devicetype" to device,
            "devicemodel" to device,
            "osversion" to osVersion,
            "user-agent" to "Mozilla/5.0 (Linux; Android $androidVersion; $device) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        )
    }
}
