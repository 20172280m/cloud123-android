package com.cloud123.app.data

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 123 回包字段可能是数字、数字字符串或 null，统一按「能解析就用」的口径取值。 */
fun JsonObject.longAny(vararg keys: String): Long {
    for (key in keys) {
        val element = this[key] ?: continue
        if (element is JsonNull) continue
        val primitive = element as? JsonPrimitive ?: continue
        primitive.longOrNull?.let { return it }
        primitive.contentOrNull?.toLongOrNull()?.let { return it }
        primitive.contentOrNull?.toDoubleOrNull()?.toLong()?.let { return it }
    }
    return 0L
}

fun JsonObject.intAny(vararg keys: String): Int = longAny(*keys).toInt()

fun JsonObject.stringAny(vararg keys: String): String {
    for (key in keys) {
        val element = this[key] ?: continue
        if (element is JsonNull) continue
        val primitive = element as? JsonPrimitive ?: continue
        return primitive.contentOrNull.orEmpty()
    }
    return ""
}

fun JsonObject.boolAny(vararg keys: String): Boolean {
    for (key in keys) {
        val element = this[key] ?: continue
        if (element is JsonNull) continue
        val primitive = element as? JsonPrimitive ?: continue
        primitive.intOrNull?.let { return it == 1 }
        when (primitive.contentOrNull?.lowercase()) {
            "true", "1" -> return true
            "false", "0" -> return false
        }
    }
    return false
}

private val SPACE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val MINUTE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 123 的时间字段可能是 ISO 字符串、`YYYY-MM-DD HH:mm:ss`、秒/毫秒时间戳字符串，
 * 或「刚刚 / N分钟前 / N小时前 / N天前」。
 */
fun parseDateTime(value: String): Long {
    val text = value.trim()
    if (text.isEmpty()) return 0L
    text.toLongOrNull()?.let { stamp ->
        return when (stamp.toString().length) {
            10 -> stamp * 1000
            13 -> stamp
            else -> stamp
        }
    }
    text.toDoubleOrNull()?.let { return (it * 1000).toLong() }
    if (text == "刚刚") return System.currentTimeMillis()
    val relative = Regex("^(\\d+)\\s*(秒|分钟|小时|天)前$").find(text)
    if (relative != null) {
        val amount = relative.groupValues[1].toLongOrNull() ?: 0L
        val unitMillis = when (relative.groupValues[2]) {
            "秒" -> 1000L
            "分钟" -> 60_000L
            "小时" -> 3_600_000L
            else -> 86_400_000L
        }
        return System.currentTimeMillis() - amount * unitMillis
    }
    runCatching { return Instant.parse(text).toEpochMilli() }
    runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
    val normalized = text.replace(" ", "T")
    runCatching { return LocalDateTime.parse(normalized).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    runCatching { return LocalDateTime.parse(text, SPACE_FORMAT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    runCatching { return LocalDateTime.parse(text, MINUTE_FORMAT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    // 「10-17 16:38」这类无年份写法按今年补全
    runCatching {
        val withYear = "${LocalDateTime.now().year}-$text"
        return LocalDateTime.parse(withYear.replace(" ", "T"))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    return 0L
}
