package com.cloud123.app.data

/** 只解析资源，不安装/加载 APK 代码；所有偏移与分配受输入长度约束。 */
object AndroidIconResources {
    data class Candidate(val path: String, val density: Int)
    private fun u16(b: ByteArray, p: Int) = ZipDirectory.u16(b, p)
    private fun u32(b: ByteArray, p: Int) = ZipDirectory.u32(b, p)
    private fun int(b: ByteArray, p: Int): Int {
        val n = u32(b, p); require(n <= Int.MAX_VALUE) { "资源偏移过大" }; return n.toInt()
    }
    private fun chunks(b: ByteArray, start: Int, end: Int, visit: (Int, Int, Int) -> Unit) {
        require(start >= 0 && end <= b.size && start <= end)
        var p = start
        while (p < end) {
            require(p <= end - 8) { "资源块截断" }
            val header = u16(b, p + 2); val size = int(b, p + 4)
            require(header >= 8 && size >= header && size <= end - p) { "资源块范围无效" }
            visit(p, header, size)
            p += size
        }
    }
    fun stringPool(b: ByteArray, p: Int): List<String> {
        require(u16(b, p) == 1)
        val header = u16(b, p + 2); val size = int(b, p + 4)
        require(header >= 28 && size >= header && size <= b.size - p)
        val count = int(b, p + 8); val flags = int(b, p + 16); val start = int(b, p + 20)
        require(count <= 200_000 && count.toLong() * 4 <= size - header && start in header..size)
        val end = p + size
        fun len8(at: Int): Pair<Int, Int> {
            require(at in p until end)
            val n = b[at].toInt() and 255
            return if (n and 128 == 0) n to (at + 1) else {
                require(at + 1 < end); (((n and 127) shl 8) or (b[at + 1].toInt() and 255)) to (at + 2)
            }
        }
        fun len16(at: Int): Pair<Int, Int> {
            require(at >= p && at <= end - 2)
            val n = u16(b, at)
            return if (n and 32768 == 0) n to (at + 2) else {
                require(at <= end - 4); (((n and 32767) shl 16) or u16(b, at + 2)) to (at + 4)
            }
        }
        var decoded = 0L
        return (0 until count).map { i ->
            val relative = int(b, p + header + i * 4)
            require(relative <= size - start)
            val at = p + start + relative
            val text = if (flags and 256 != 0) {
                val (_, next) = len8(at)
                val (length, data) = len8(next)
                require(length < end - data && b[data + length].toInt() == 0)
                b.copyOfRange(data, data + length).toString(Charsets.UTF_8)
            } else {
                val (length, data) = len16(at)
                require(length.toLong() * 2 + 2 <= end - data)
                b.copyOfRange(data, data + length * 2).toString(Charsets.UTF_16LE)
            }
            decoded += text.length
            require(decoded <= 16 * 1024 * 1024) { "资源字符串池过大" }
            text
        }
    }
    /** Binary AXML application/icon 或 adaptive-icon/foreground 的 reference。 */
    fun references(b: ByteArray, tag: String, attributes: Set<String>): List<Long> {
        require(u16(b, 0) == 3) { "不是 Android 二进制 XML" }
        val total = int(b, 4); require(total <= b.size)
        var strings = emptyList<String>(); val result = mutableListOf<Long>()
        chunks(b, u16(b, 2), total) { p, header, size ->
            if (u16(b, p) == 1) strings = stringPool(b, p)
            if (u16(b, p) == 0x102) {
                require(header >= 16 && size >= 36)
                val name = strings.getOrNull(int(b, p + 20))
                if (name == tag) {
                    val start = u16(b, p + 24); val width = u16(b, p + 26); val count = u16(b, p + 28)
                    require(width >= 20 && start >= 20 && 16L + start + count.toLong() * width <= size)
                    repeat(count) { i ->
                        val a = p + 16 + start + i * width
                        val attr = strings.getOrNull(int(b, a + 4))
                        val ns = u32(b, a)
                        val nsName = if (ns < strings.size.toLong()) strings[ns.toInt()] else ""
                        if (attr in attributes && nsName == "http://schemas.android.com/apk/res/android" && b[a + 15].toInt() == 1) result += u32(b, a + 16)
                    }
                }
            }
        }
        return result.distinct()
    }
    fun candidates(b: ByteArray, id: Long): List<Candidate> {
        require(u16(b, 0) == 2) { "不是 ARSC 资源表" }
        val size = int(b, 4); require(size <= b.size)
        var strings = emptyList<String>(); val result = mutableListOf<Candidate>()
        val references = mutableListOf<Long>()
        chunks(b, u16(b, 2), size) { p, header, length ->
            when (u16(b, p)) {
                1 -> strings = stringPool(b, p)
                0x200 -> {
                    require(header >= 284)
                    val packageId = u32(b, p + 8)
                    if (packageId == id ushr 24) {
                        val typeOffset = if (header >= 288) int(b, p + 284) else 0
                        chunks(b, p + header, p + length) { t, th, ts ->
                            if (u16(b, t) == 0x201) {
                                require(th >= 40)
                                val type = (b[t + 8].toInt() and 255) + typeOffset
                                if (type == (id ushr 16 and 255).toInt()) {
                                    val flags = b[t + 9].toInt() and 255
                                    val count = int(b, t + 12); val start = int(b, t + 16)
                                    val index = (id and 65535).toInt()
                                    require(start in th..ts)
                                    var offset: Long? = null
                                    if (flags and 1 != 0) {
                                        require(count.toLong() * 4 <= start - th)
                                        repeat(count) { i -> if (u16(b, t + th + i * 4) == index) offset = u16(b, t + th + i * 4 + 2) * 4L }
                                    } else if (index < count) {
                                        val width = if (flags and 2 != 0) 2 else 4
                                        require(count.toLong() * width <= start - th)
                                        val value = if (width == 2) u16(b, t + th + index * 2).toLong() else u32(b, t + th + index * 4)
                                        if (value != if (width == 2) 65535L else 0xffffffffL) offset = if (width == 2) value * 4 else value
                                    }
                                    offset?.let { off ->
                                        require(off <= ts - start - 8)
                                        val entry = t + start + off.toInt(); val entryFlags = u16(b, entry + 2)
                                        if (entryFlags and 1 == 0) {
                                            val dataType: Int; val data: Long
                                            if (entryFlags and 8 != 0) { dataType = entryFlags ushr 8; data = u32(b, entry + 4) }
                                            else {
                                                val entrySize = u16(b, entry)
                                                require(entrySize >= 8 && entrySize <= t + ts - entry - 8)
                                                val value = entry + entrySize
                                                dataType = b[value + 3].toInt() and 255; data = u32(b, value + 4)
                                            }
                                            if (dataType == 3 && data < strings.size) result += Candidate(strings[data.toInt()], u16(b, t + 34))
                                            if (dataType == 1) references += data
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 常见位图优先于 adaptive XML；引用交由调用方有界解析。
        return result.distinct().sortedWith(compareByDescending<Candidate> { it.path.substringAfterLast('.').lowercase() in setOf("png", "webp", "jpg", "jpeg") }.thenByDescending { if (it.density == 65535) -1 else it.density })
    }
}
