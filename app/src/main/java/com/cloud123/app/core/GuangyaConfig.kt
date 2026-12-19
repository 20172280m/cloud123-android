package com.cloud123.app.core

import com.cloud123.app.data.remote.JsonDeep
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.SecureRandom
import kotlin.random.Random

/** 光鸭云盘端点与设备请求参数配置，与 guangya_flutter AppConfig 对齐。 */
internal object GuangyaConfig {
    const val API_BASE = "https://api.guangyapan.com"
    const val ACCOUNT_BASE = "https://account.guangyapan.com"
    const val CLIENT_ID = "aMe-8VSlkrbQXpUR"
    const val SHARE_ORIGIN = "https://www.guangyapan.com"
    const val SHARE_REFERER = "https://www.guangyapan.com/"
    const val USER_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36"

    private val random = SecureRandom()

    fun generateTraceparent(): String {
        val part1 = randomHex(32)
        val part2 = randomHex(16)
        return "00-$part1-$part2-01"
    }

    fun randomHex(length: Int): String {
        val chars = "0123456789abcdef"
        return buildString(length) {
            repeat(length) { append(chars[random.nextInt(16)]) }
        }
    }

    fun shareUrl(shareId: String, code: String = ""): String {
        val cleanId = shareId.trim()
        val cleanCode = code.trim()
        return if (cleanCode.isEmpty()) {
            "$SHARE_ORIGIN/s/$cleanId"
        } else {
            "$SHARE_ORIGIN/s/$cleanId?code=$cleanCode"
        }
    }
}
