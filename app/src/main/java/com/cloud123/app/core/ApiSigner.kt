package com.cloud123.app.core

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.CRC32

/**
 * 123 请求签名，逐行对应鸿蒙端 core/ApiSigner.ets。
 *
 * 签名输入：`时间戳|随机数|实际 path|platform|signVersion|key`，
 * key = CRC32（北京时间 yyyyMMddHHmm 逐位映射到 MAPPER_APP3），
 * 最终以 `key=时间戳-随机数-签名` 追加到 query。
 *
 * Android profile 与网页端同族：随机数 0～9,999,999、时间戳允许毫秒小数；
 * ohos profile 是整数秒、随机数 100000～1,100,000。
 */
object ApiSigner {
    // 映射表按 app-version 分：web/3 用 MAPPER_WEB（鸿蒙规格 07），2/139 与 Android 3200 用 MAPPER_ALT。
    // 原作者版对所有版本都用 ALT，web profile 签名键因此算错。
    private const val MAPPER_WEB = "adefghlimjnoopkqrstubcvwsz"
    private const val MAPPER_ALT = "adefghlmyijnopkqrstubcvwsz"
    private val BEIJING: ZoneOffset = ZoneOffset.ofHours(8)
    private val MINUTE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US)

    data class SignedParam(val key: String, val value: String)

    fun signed(
        now: Long,
        random: Long,
        path: String,
        platform: String,
        signVersion: String,
        fractionalTimestamp: Boolean,
    ): SignedParam {
        val digits = MINUTE_FORMAT.format(Instant.ofEpochMilli(now).atOffset(BEIJING))
        val mapper = if (signVersion == "3") MAPPER_WEB else MAPPER_ALT
        val mapped = buildString(digits.length) {
            for (digit in digits) {
                append(mapper[digit - '0'])
            }
        }
        val key = crc32(mapped).toString()
        val seconds = now / 1000
        val millis = now % 1000
        val timestamp = if (fractionalTimestamp && millis != 0L) {
            val fraction = millis.toString().padStart(3, '0').trimEnd('0')
            "$seconds.$fraction"
        } else {
            seconds.toString()
        }
        val signature = crc32("$timestamp|$random|$path|$platform|$signVersion|$key").toString()
        return SignedParam(key, "$timestamp-$random-$signature")
    }

    /** 标准 CRC-32（0xEDB88320），与 ArkTS 手写表一致，输出无符号十进制。 */
    fun crc32(text: String): Long {
        val crc = CRC32()
        crc.update(text.toByteArray(Charsets.US_ASCII))
        return crc.value
    }

    /** 设备会话标识，格式与官方端一致。 */
    fun uuid(): String {
        val hex = "0123456789abcdef"
        val out = StringBuilder(36)
        for (index in 0 until 36) {
            when {
                index == 8 || index == 13 || index == 18 || index == 23 -> out.append('-')
                index == 14 -> out.append('4')
                else -> out.append(hex[(Math.random() * 16).toInt()])
            }
        }
        out.setCharAt(19, '8')
        return out.toString()
    }
}
