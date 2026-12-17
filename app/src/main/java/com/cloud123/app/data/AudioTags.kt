package com.cloud123.app.data

import java.nio.charset.Charset
import java.util.Base64

/** 有界容器标签读取，不解码音频；缺失或不完整字段不猜测。 */
data class AudioTags(
    val title: String = "", val artist: String = "", val album: String = "", val albumArtist: String = "",
    val track: String = "", val disc: String = "", val year: String = "", val genre: String = "",
    val cover: ByteArray? = null, val lyrics: String = "",
)
object AudioTagParser {
    const val WINDOW_BYTES = 2 * 1024 * 1024
    const val MAX_COVER_BYTES = 2 * 1024 * 1024
    private class Builder {
        val tags = linkedMapOf<String, String>()
        var cover: ByteArray? = null
        fun tag(key: String, value: String) {
            val field = when (key.uppercase()) {
                "TITLE", "TIT2", "TT2", "©NAM" -> "title"
                "ARTIST", "TPE1", "TP1", "©ART" -> "artist"
                "ALBUM", "TALB", "TAL", "©ALB" -> "album"
                "ALBUMARTIST", "ALBUM ARTIST", "TPE2", "TP2", "AART" -> "albumArtist"
                "TRACKNUMBER", "TRACK", "TRCK", "TRK" -> "track"
                "DISCNUMBER", "DISC", "TPOS", "TPA" -> "disc"
                "DATE", "YEAR", "TYER", "TDRC", "TYE", "©DAY" -> "year"
                "GENRE", "TCON", "TCO", "©GEN" -> "genre"
                "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "USLT", "ULT", "©LYR" -> "lyrics"
                else -> return
            }
            val text = value.trim('\u0000', ' ', '\n', '\r', '\t').take(if (field == "lyrics") 262_144 else 4096)
            if (text.isNotEmpty()) tags.putIfAbsent(field, if (field == "year") text.take(4) else text)
        }
        fun image(bytes: ByteArray, front: Boolean = false) {
            val png = bytes.size >= 8 && bytes.take(8).toByteArray().contentEquals(byteArrayOf(-119,80,78,71,13,10,26,10))
            val jpeg = bytes.size >= 3 && bytes[0] == (-1).toByte() && bytes[1] == (-40).toByte() && bytes[2] == (-1).toByte()
            val webp = bytes.size >= 12 && ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WEBP"
            if (bytes.size in 1..MAX_COVER_BYTES && (png || jpeg || webp) && (cover == null || front)) cover = bytes
        }
        fun result() = AudioTags(tags["title"].orEmpty(), tags["artist"].orEmpty(), tags["album"].orEmpty(), tags["albumArtist"].orEmpty(), tags["track"].orEmpty(), tags["disc"].orEmpty(), tags["year"].orEmpty(), tags["genre"].orEmpty(), cover, tags["lyrics"].orEmpty())
    }
    fun parse(head: ByteArray, tail: ByteArray = byteArrayOf()): AudioTags {
        require(head.size <= WINDOW_BYTES && tail.size <= WINDOW_BYTES) { "音频标签窗口过大" }
        val out = Builder()
        // 单个损坏标签不影响其它容器/字段的读取。
        runCatching { id3(head, out) }
        runCatching { flac(head, out) }
        runCatching { ogg(head, out) }
        runCatching { mp4(head, out) }
        if (tail.isNotEmpty()) runCatching { mp4(tail, out) }
        runCatching { id3v1(if (tail.isNotEmpty()) tail else head, out) }
        return out.result()
    }
    private fun ascii(b: ByteArray, p: Int, n: Int) = b.copyOfRange(p, p + n).toString(Charsets.ISO_8859_1)
    private fun u8(b: ByteArray, p: Int) = b[p].toInt() and 255
    private fun be(b: ByteArray, p: Int, n: Int): Long {
        require(p >= 0 && n in 1..8 && p <= b.size - n)
        var v = 0L
        repeat(n) { v = (v shl 8) or u8(b, p + it).toLong() }
        require(v >= 0); return v
    }
    private fun le32(b: ByteArray, p: Int): Int {
        val v = be(byteArrayOf(b[p+3], b[p+2], b[p+1], b[p]), 0, 4)
        require(v <= Int.MAX_VALUE); return v.toInt()
    }
    private fun sync(b: ByteArray, p: Int): Int {
        require(p >= 0 && p <= b.size - 4)
        var v = 0
        repeat(4) { require(u8(b,p+it) < 128); v = (v shl 7) or u8(b,p+it) }
        return v
    }
    private fun deunsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var p = 0
        while (p < b.size) { val v = b[p++]; out.write(v.toInt()); if (v == (-1).toByte() && p < b.size && b[p] == 0.toByte()) p++ }
        return out.toByteArray()
    }
    private fun text(b: ByteArray): String {
        if (b.isEmpty()) return ""
        val charset = when (u8(b,0)) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> return "" }
        return b.copyOfRange(1,b.size).toString(charset).trimEnd('\u0000').replace('\u0000','/')
    }
    private fun stringEnd(b: ByteArray, start: Int, utf16: Boolean): Int {
        var p = start
        while (p < b.size) {
            if (b[p] == 0.toByte() && (!utf16 || p + 1 < b.size && b[p+1] == 0.toByte())) return p + if (utf16) 2 else 1
            p += if (utf16) 2 else 1
        }
        return b.size
    }
    private fun id3(b: ByteArray, out: Builder) {
        if (b.size < 10 || ascii(b,0,3) != "ID3") return
        val version = u8(b,3); if (version !in 2..4) return
        val flags = u8(b,5)
        if (version == 2 && flags and 64 != 0) return // v2.2 compression
        val end = minOf(b.size, 10 + sync(b,6))
        var data = b.copyOfRange(10,end)
        if (flags and 128 != 0) data = deunsync(data)
        var p = 0
        if (version >= 3 && flags and 64 != 0) {
            p = if (version == 4) sync(data,0) else be(data,0,4).toInt() + 4
            require(p in 4..data.size)
        }
        val h = if (version == 2) 6 else 10
        while (p <= data.size - h) {
            val id = ascii(data,p,if (version == 2) 3 else 4)
            if (!id.matches(Regex("[A-Z0-9]{3,4}"))) break
            val size = if (version == 4) sync(data,p+4).toLong() else be(data,p + if (version == 2) 3 else 4,if (version == 2) 3 else 4)
            if (size <= 0 || size > data.size - p - h) break
            val f = if (version >= 3) u8(data,p+9) else 0
            val unsupported = if (version == 3) f and 0xe0 != 0 else if (version == 4) f and 0x4d != 0 else false
            if (!unsupported) {
                var frame = data.copyOfRange(p+h,p+h+size.toInt())
                if (version == 4 && flags and 128 == 0 && f and 2 != 0) frame = deunsync(frame)
                if (id.startsWith('T')) out.tag(id,text(frame))
                if (id == "USLT" || id == "ULT") runCatching {
                    // USLT: 编码字节 + 3 字节语言 + 描述符(终止符结尾) + 歌词正文
                    require(frame.size >= 5)
                    val encoding = u8(frame,0)
                    val start = stringEnd(frame,4,encoding == 1 || encoding == 2)
                    require(start < frame.size)
                    val body = byteArrayOf(frame[0]) + frame.copyOfRange(start,frame.size)
                    out.tag("USLT", text(body))
                }
                if (id == "APIC" || id == "PIC") runCatching {
                    require(frame.size >= 5)
                    val encoding = u8(frame,0)
                    var start = if (id == "PIC") 4 else stringEnd(frame,1,false)
                    require(start < frame.size)
                    val kind = u8(frame,start++)
                    start = stringEnd(frame,start,encoding == 1 || encoding == 2)
                    if (start < frame.size) out.image(frame.copyOfRange(start,frame.size),kind == 3)
                }
            }
            p += h + size.toInt()
        }
    }
    private fun id3v1(b: ByteArray, out: Builder) {
        if (b.size < 128) return
        val p = b.size-128; if (ascii(b,p,3) != "TAG") return
        listOf(Triple("TITLE",3,30),Triple("ARTIST",33,30),Triple("ALBUM",63,30),Triple("YEAR",93,4)).forEach { (k,off,n) -> out.tag(k,ascii(b,p+off,n)) }
        if (b[p+125] == 0.toByte() && u8(b,p+126) > 0) out.tag("TRACK",u8(b,p+126).toString())
    }
    private fun picture(b: ByteArray, out: Builder) {
        var p = 0
        val type = be(b,p,4); p += 4
        val mime = be(b,p,4); p += 4; require(mime <= b.size-p); p += mime.toInt()
        val desc = be(b,p,4); p += 4; require(desc <= b.size-p); p += desc.toInt()
        require(p <= b.size-20); p += 16
        val size = be(b,p,4); p += 4
        require(size in 1..MAX_COVER_BYTES.toLong() && size <= b.size-p)
        out.image(b.copyOfRange(p,p+size.toInt()),type == 3L)
    }
    private fun comments(b: ByteArray, start: Int, out: Builder) {
        var p = start
        val vendor = le32(b,p); p += 4; require(vendor <= b.size-p); p += vendor
        val count = le32(b,p); p += 4; require(count <= 10000)
        repeat(count) {
            val size = le32(b,p); p += 4; require(size <= b.size-p)
            val value = b.copyOfRange(p,p+size).toString(Charsets.UTF_8); p += size
            val key = value.substringBefore('='); val text = value.substringAfter('=',"")
            if (key.equals("METADATA_BLOCK_PICTURE",true) && text.length <= MAX_COVER_BYTES * 2) runCatching { picture(Base64.getDecoder().decode(text),out) }
            else out.tag(key,text)
        }
    }
    private fun flac(b: ByteArray, out: Builder) {
        if (b.size < 4 || ascii(b,0,4) != "fLaC") return
        var p = 4
        while (p <= b.size-4) {
            val type = u8(b,p); val size = be(b,p+1,3).toInt(); p += 4
            if (size > b.size-p) break
            val block = b.copyOfRange(p,p+size)
            runCatching { when(type and 127) { 4 -> comments(block,0,out); 6 -> picture(block,out) } }
            p += size; if (type and 128 != 0) break
        }
    }
    private fun ogg(b: ByteArray, out: Builder) {
        var p = 0; var serial: Long? = null
        val packet = java.io.ByteArrayOutputStream()
        while (p <= b.size-27 && ascii(b,p,4) == "OggS") {
            val segments = u8(b,p+26); require(segments <= b.size-p-27)
            val current = be(b,p+14,4); if (serial == null) serial = current
            val continuation = u8(b,p+5) and 1 != 0
            if (!continuation) packet.reset()
            val table = p+27; var data = table+segments
            repeat(segments) { i ->
                val n = u8(b,table+i); require(n <= b.size-data)
                if (current == serial) {
                    require(packet.size() + n <= WINDOW_BYTES)
                    packet.write(b,data,n)
                    if (n < 255) {
                        val bytes = packet.toByteArray()
                        if (bytes.size >= 8 && ascii(bytes,0,8) == "OpusTags") comments(bytes,8,out)
                        else if (bytes.size >= 7 && bytes[0] == 3.toByte() && ascii(bytes,1,6) == "vorbis") comments(bytes,7,out)
                        packet.reset()
                    }
                }
                data += n
            }
            p = data
        }
    }
    private fun mp4(b: ByteArray, out: Builder) {
        // 尾部窗口可能从 mdat 中部开始：仅定位通过严格范围检查的 moov 容器。
        fun walk(start: Int, end: Int, depth: Int, field: String = "") {
            if (depth > 8) return
            var p = start
            while (p <= end-8) {
                var size = be(b,p,4); val kind = ascii(b,p+4,4); var header = 8
                if (size == 1L) { if (p > end-16) return; size = be(b,p+8,8); header = 16 }
                if (size == 0L) size = (end-p).toLong()
                if (size < header || size > end-p) return
                val from = p+header; val to = p+size.toInt()
                when {
                    kind in setOf("moov","udta","ilst") -> walk(from,to,depth+1)
                    kind == "meta" && from+4 <= to -> walk(from+4,to,depth+1)
                    kind in setOf("©nam","©ART","aART","©alb","©day","©gen","©lyr","covr","trkn","disk") -> walk(from,to,depth+1,kind)
                    kind == "data" && from+8 <= to && field.isNotEmpty() -> {
                        val value = b.copyOfRange(from+8,to)
                        when(field) {
                            "covr" -> out.image(value)
                            "trkn","disk" -> if (value.size >= 6) {
                                val n = be(value,2,2); val total = be(value,4,2)
                                out.tag(if (field == "trkn") "TRACK" else "DISC", if (total > 0) "$n/$total" else n.toString())
                            }
                            else -> {
                                val encoding = be(b,from,4) and 0xffffff
                                if (encoding == 1L || encoding == 2L) out.tag(field,value.toString(if (encoding == 2L) Charsets.UTF_16BE else Charsets.UTF_8))
                            }
                        }
                    }
                }
                p = to
            }
        }
        walk(0,b.size,0)
        for (p in 0..b.size-8) if (b[p+4] == 109.toByte() && b[p+5] == 111.toByte() && b[p+6] == 111.toByte() && b[p+7] == 118.toByte()) {
            val size = be(b,p,4)
            if (size in 8..(b.size-p).toLong()) walk(p,p+size.toInt(),0)
        }
    }
}
