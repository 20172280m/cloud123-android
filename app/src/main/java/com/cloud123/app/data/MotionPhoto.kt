package com.cloud123.app.data

import java.io.InputStream

/** JPEG/XMP Motion Photo：只认明确尾部视频长度，且视频起点必须是 ISO BMFF ftyp。 */
internal object MotionPhoto {
    const val HEADER_BYTES = 1024 * 1024
    const val MAX_VIDEO = 256L * 1024 * 1024
    data class Parts(val imageBytes: Long, val videoOffset: Long, val videoBytes: Long)

    fun inspect(header: ByteArray, size: Long): Parts? {
        if (size <= 16 || header.size < 4 || header[0] != 0xff.toByte() || header[1] != 0xd8.toByte()) return null
        // 仅解析 JPEG APP1 XMP，不把像素/压缩数据中的偶然字符串当元数据。
        var cursor = 2
        var xmp = ""
        while (cursor + 4 <= header.size) {
            if (header[cursor].toInt() and 255 != 255) break
            val marker = header[cursor + 1].toInt() and 255
            cursor += 2
            if (marker == 0xda || marker == 0xd9) break
            if (marker == 0x01 || marker in 0xd0..0xd7) continue
            val length = ((header[cursor].toInt() and 255) shl 8) or (header[cursor + 1].toInt() and 255)
            if (length < 2 || cursor > header.size - length) break
            if (marker == 0xe1) {
                val payload = header.copyOfRange(cursor + 2, cursor + length).toString(Charsets.ISO_8859_1)
                if (payload.startsWith("http://ns.adobe.com/xap/1.0/\u0000")) xmp += payload.substringAfter('\u0000')
            }
            cursor += length
        }
        if (xmp.isEmpty()) return null
        val offsets = Regex("(?:GCamera|Camera):MicroVideoOffset\\s*=\\s*[\"']([0-9]+)[\"']").findAll(xmp)
            .mapNotNull { it.groupValues[1].toLongOrNull() }.toSet()
        val container = Regex("<(?:Container:Item|rdf:li)\\b[^>]*>", RegexOption.DOT_MATCHES_ALL).findAll(xmp).mapNotNull { item ->
            val value = item.value
            if (!Regex("Item:Semantic\\s*=\\s*[\"']MotionPhoto[\"']").containsMatchIn(value) ||
                !Regex("Item:Mime\\s*=\\s*[\"']video/mp4[\"']").containsMatchIn(value)) null
            else Regex("Item:Length\\s*=\\s*[\"']([0-9]+)[\"']").find(value)?.groupValues?.get(1)?.toLongOrNull()
        }.toSet()
        val lengths = offsets + container
        if (lengths.size != 1) return null
        val video = lengths.single()
        if (video !in 16..MAX_VIDEO || video >= size - 4) return null
        // 此布局只支持无尾部附加块的尾置 MP4；异常布局不猜测裁切。
        val start = size - video
        return Parts(start, start, video)
    }

    fun validVideoHeader(bytes: ByteArray, length: Long): Boolean {
        if (bytes.size < 16 || length < 16) return false
        val box = (0..3).fold(0L) { n, i -> (n shl 8) or (bytes[i].toLong() and 255) }
        return box in 16..length && bytes.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp"
    }

    /** 区间流不能越界读取到相邻的图片/视频内容。 */
    fun bounded(input: InputStream, length: Long): InputStream = object : java.io.FilterInputStream(input) {
        private var remaining = length.also { require(it >= 0) }
        override fun read(): Int {
            if (remaining == 0L) return -1
            return super.read().also { if (it >= 0) remaining-- }
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (remaining == 0L) return -1
            return `in`.read(b, off, minOf(len.toLong(), remaining).toInt()).also { if (it > 0) remaining -= it }
        }
        override fun skip(n: Long): Long = `in`.skip(minOf(n.coerceAtLeast(0), remaining)).also { remaining -= it }
    }
}
