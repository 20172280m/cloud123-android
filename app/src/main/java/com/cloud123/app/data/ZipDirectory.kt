package com.cloud123.app.data

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset

/** ZIP / ZIP64 结构解析，不依赖 Android 或网络，便于针对损坏目录独立测试。 */
object ZipDirectory {
    data class Location(val count: Long, val size: Long, val offset: Long, val zip64: Boolean)
    fun u16(bytes: ByteArray, p: Int): Int {
        require(p >= 0 && p <= bytes.size - 2) { "ZIP 数据截断" }
        return (bytes[p].toInt() and 255) or ((bytes[p + 1].toInt() and 255) shl 8)
    }
    fun u32(bytes: ByteArray, p: Int): Long = u16(bytes, p).toLong() or (u16(bytes, p + 2).toLong() shl 16)
    fun u64(bytes: ByteArray, p: Int): Long {
        val high = u32(bytes, p + 4)
        require(high <= Int.MAX_VALUE) { "ZIP64 数值超过支持范围" }
        return u32(bytes, p) or (high shl 32)
    }
    fun endRecord(tail: ByteArray): Int {
        for (p in tail.size - 22 downTo 0) {
            if (u32(tail, p) == 0x06054b50L && p + 22 + u16(tail, p + 20) == tail.size) return p
        }
        throw IllegalArgumentException("未找到有效的 ZIP 目录尾记录")
    }
    fun location(tail: ByteArray, p: Int): Location {
        require(u16(tail, p + 4) == 0 && u16(tail, p + 6) == 0) { "不支持分卷 ZIP" }
        val count = u16(tail, p + 10).toLong()
        val size = u32(tail, p + 12)
        val offset = u32(tail, p + 16)
        return Location(count, size, offset, count == 65535L || size == 0xffffffffL || offset == 0xffffffffL)
    }
    fun zip64Location(record: ByteArray): Location {
        require(u32(record, 0) == 0x06064b50L && u64(record, 4) >= 44) { "ZIP64 目录记录无效" }
        require(u32(record, 16) == 0L && u32(record, 20) == 0L) { "不支持分卷 ZIP64" }
        return Location(u64(record, 32), u64(record, 40), u64(record, 48), true)
    }
    fun entries(cd: ByteArray, maxEntries: Int): RemoteZip.EntryListing {
        require(maxEntries in 1..100_000) { "目录条目上限无效" }
        val out = mutableListOf<RemoteZip.Entry>()
        var p = 0
        while (p < cd.size && out.size < maxEntries) {
            require(p <= cd.size - 46 && u32(cd, p) == 0x02014b50L) { "ZIP 中央目录损坏" }
            val flags = u16(cd, p + 8)
            val method = u16(cd, p + 10)
            var compressed = u32(cd, p + 20)
            var uncompressed = u32(cd, p + 24)
            val nameLen = u16(cd, p + 28)
            val extraLen = u16(cd, p + 30)
            val commentLen = u16(cd, p + 32)
            var offset = u32(cd, p + 42)
            val next = p.toLong() + 46 + nameLen + extraLen + commentLen
            require(next <= cd.size) { "ZIP 中央目录条目截断" }
            val nameBytes = cd.copyOfRange(p + 46, p + 46 + nameLen)
            var name = decodeName(nameBytes, flags and 0x800 != 0)
            var extra = p + 46 + nameLen
            val extraEnd = extra + extraLen
            while (extra + 4 <= extraEnd) {
                val type = u16(cd, extra)
                val len = u16(cd, extra + 2)
                val start = extra + 4
                require(start + len <= extraEnd) { "ZIP 扩展字段损坏" }
                if (type == 1) {
                    var field = start
                    fun readLong(): Long { require(field + 8 <= start + len) { "ZIP64 扩展字段截断" }; return u64(cd, field).also { field += 8 } }
                    if (uncompressed == 0xffffffffL) uncompressed = readLong()
                    if (compressed == 0xffffffffL) compressed = readLong()
                    if (offset == 0xffffffffL) offset = readLong()
                } else if (type == 0x7075 && len >= 5 && cd[start].toInt() == 1) {
                    val crc = java.util.zip.CRC32().apply { update(nameBytes) }.value
                    if (u32(cd, start + 1) == crc) name = cd.copyOfRange(start + 5, start + len).toString(Charsets.UTF_8)
                }
                extra = start + len
            }
            require(compressed != 0xffffffffL && uncompressed != 0xffffffffL && offset != 0xffffffffL) { "缺少 ZIP64 扩展字段" }
            if (name.isNotEmpty() && !name.endsWith('/')) out += RemoteZip.Entry(name, method, compressed, uncompressed, offset, flags and 1 != 0, u32(cd, p + 16))
            p = next.toInt()
        }
        val truncated = p < cd.size
        return RemoteZip.EntryListing(out, complete = !truncated, truncated = truncated)
    }
    private fun decodeName(bytes: ByteArray, utf8: Boolean): String {
        if (utf8) return bytes.toString(Charsets.UTF_8)
        return runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        }.recoverCatching {
            Charset.forName("GB18030").newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrElse { bytes.toString(Charset.forName("IBM437")) }
    }
}
