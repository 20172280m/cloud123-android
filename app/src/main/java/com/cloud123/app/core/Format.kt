package com.cloud123.app.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 大小格式化，与鸿蒙端 common/Format.formatSize 完全一致。 */
fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.size - 1) {
        value /= 1024
        index += 1
    }
    if (index == 0) return "${Math.round(value)}B"
    return String.format(Locale.US, "%.2f%s", value, units[index])
}

/** 紧凑时间：当年只留 MM-dd HH:mm，跨年补年份。 */
fun formatShortDateTime(timestamp: Long): String {
    if (timestamp <= 0) return "时间未知"
    val date = Date(timestamp)
    val year = SimpleDateFormat("yyyy", Locale.getDefault()).format(date)
    val currentYear = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
    val pattern = if (year == currentYear) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(date)
}

/** 传输速度：B/s 走整数，其它按 1024 进位保留两位，与容量口径一致。 */
fun formatSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0) return "0B/s"
    return formatSize(bytesPerSecond) + "/s"
}
