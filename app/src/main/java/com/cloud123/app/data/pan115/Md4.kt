package com.cloud123.app.data.pan115

/**
 * 纯 Kotlin 实现 RFC 1320 MD4 消息摘要（兼容 Android minSdk 26 与 JVM 单元测试）。
 * 用于 eD2k 9,728,000 字节分块哈希计算，避免引入重型加密库。
 */
class Md4 {
    private val buffer = ByteArray(64)
    private var bufferOffset = 0
    private var byteCount = 0L
    private var a = 0x67452301
    private var b = 0xefcdab89.toInt()
    private var c = 0x98badcfe.toInt()
    private var d = 0x10325476
    private val words = IntArray(16)

    fun reset() {
        buffer.fill(0)
        bufferOffset = 0
        byteCount = 0L
        a = 0x67452301
        b = 0xefcdab89.toInt()
        c = 0x98badcfe.toInt()
        d = 0x10325476
    }

    fun update(input: ByteArray, offset: Int = 0, length: Int = input.size - offset) {
        if (length <= 0) return
        var pos = offset
        var remaining = length
        byteCount += length.toLong()
        while (remaining > 0) {
            val space = 64 - bufferOffset
            val copyLen = minOf(remaining, space)
            System.arraycopy(input, pos, buffer, bufferOffset, copyLen)
            bufferOffset += copyLen
            pos += copyLen
            remaining -= copyLen
            if (bufferOffset == 64) {
                compress(buffer, 0)
                bufferOffset = 0
            }
        }
    }

    fun digest(): ByteArray {
        val bitLen = byteCount shl 3
        val padLen = if (bufferOffset < 56) 56 - bufferOffset else 120 - bufferOffset
        val pad = ByteArray(padLen + 8)
        pad[0] = 0x80.toByte()
        for (i in 0 until 8) {
            pad[padLen + i] = ((bitLen ushr (i * 8)) and 0xffL).toByte()
        }
        update(pad, 0, pad.size)
        val out = ByteArray(16)
        writeIntLE(a, out, 0)
        writeIntLE(b, out, 4)
        writeIntLE(c, out, 8)
        writeIntLE(d, out, 12)
        reset()
        return out
    }

    private fun compress(block: ByteArray, offset: Int) {
        for (i in 0 until 16) {
            val idx = offset + i * 4
            words[i] = (block[idx].toInt() and 0xff) or
                ((block[idx + 1].toInt() and 0xff) shl 8) or
                ((block[idx + 2].toInt() and 0xff) shl 16) or
                ((block[idx + 3].toInt() and 0xff) shl 24)
        }
        var aa = a
        var bb = b
        var cc = c
        var dd = d

        // Round 1
        aa = r1(aa, bb, cc, dd, 0, 3); dd = r1(dd, aa, bb, cc, 1, 7)
        cc = r1(cc, dd, aa, bb, 2, 11); bb = r1(bb, cc, dd, aa, 3, 19)
        aa = r1(aa, bb, cc, dd, 4, 3); dd = r1(dd, aa, bb, cc, 5, 7)
        cc = r1(cc, dd, aa, bb, 6, 11); bb = r1(bb, cc, dd, aa, 7, 19)
        aa = r1(aa, bb, cc, dd, 8, 3); dd = r1(dd, aa, bb, cc, 9, 7)
        cc = r1(cc, dd, aa, bb, 10, 11); bb = r1(bb, cc, dd, aa, 11, 19)
        aa = r1(aa, bb, cc, dd, 12, 3); dd = r1(dd, aa, bb, cc, 13, 7)
        cc = r1(cc, dd, aa, bb, 14, 11); bb = r1(bb, cc, dd, aa, 15, 19)

        // Round 2
        aa = r2(aa, bb, cc, dd, 0, 3); dd = r2(dd, aa, bb, cc, 4, 5)
        cc = r2(cc, dd, aa, bb, 8, 9); bb = r2(bb, cc, dd, aa, 12, 13)
        aa = r2(aa, bb, cc, dd, 1, 3); dd = r2(dd, aa, bb, cc, 5, 5)
        cc = r2(cc, dd, aa, bb, 9, 9); bb = r2(bb, cc, dd, aa, 13, 13)
        aa = r2(aa, bb, cc, dd, 2, 3); dd = r2(dd, aa, bb, cc, 6, 5)
        cc = r2(cc, dd, aa, bb, 10, 9); bb = r2(bb, cc, dd, aa, 14, 13)
        aa = r2(aa, bb, cc, dd, 3, 3); dd = r2(dd, aa, bb, cc, 7, 5)
        cc = r2(cc, dd, aa, bb, 11, 9); bb = r2(bb, cc, dd, aa, 15, 13)

        // Round 3
        aa = r3(aa, bb, cc, dd, 0, 3); dd = r3(dd, aa, bb, cc, 8, 9)
        cc = r3(cc, dd, aa, bb, 4, 11); bb = r3(bb, cc, dd, aa, 12, 15)
        aa = r3(aa, bb, cc, dd, 2, 3); dd = r3(dd, aa, bb, cc, 10, 9)
        cc = r3(cc, dd, aa, bb, 6, 11); bb = r3(bb, cc, dd, aa, 14, 15)
        aa = r3(aa, bb, cc, dd, 1, 3); dd = r3(dd, aa, bb, cc, 9, 9)
        cc = r3(cc, dd, aa, bb, 5, 11); bb = r3(bb, cc, dd, aa, 13, 15)
        aa = r3(aa, bb, cc, dd, 3, 3); dd = r3(dd, aa, bb, cc, 11, 9)
        cc = r3(cc, dd, aa, bb, 7, 11); bb = r3(bb, cc, dd, aa, 15, 15)

        a += aa
        b += bb
        c += cc
        d += dd
    }

    private fun r1(x: Int, y: Int, z: Int, w: Int, k: Int, s: Int): Int {
        val f = (y and z) or (y.inv() and w)
        return rotl(x + f + words[k], s)
    }

    private fun r2(x: Int, y: Int, z: Int, w: Int, k: Int, s: Int): Int {
        val g = (y and z) or (y and w) or (z and w)
        return rotl(x + g + words[k] + 0x5a827999, s)
    }

    private fun r3(x: Int, y: Int, z: Int, w: Int, k: Int, s: Int): Int {
        val h = y xor z xor w
        return rotl(x + h + words[k] + 0x6ed9eba1, s)
    }

    private fun rotl(value: Int, shift: Int): Int =
        (value shl shift) or (value ushr (32 - shift))

    private fun writeIntLE(value: Int, dest: ByteArray, offset: Int) {
        dest[offset] = (value and 0xff).toByte()
        dest[offset + 1] = ((value ushr 8) and 0xff).toByte()
        dest[offset + 2] = ((value ushr 16) and 0xff).toByte()
        dest[offset + 3] = ((value ushr 24) and 0xff).toByte()
    }

    companion object {
        fun digest(data: ByteArray): ByteArray = Md4().apply { update(data) }.digest()

        fun toHexUpper(bytes: ByteArray): String {
            val chars = "0123456789ABCDEF"
            val out = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xff
                out[i * 2] = chars[v ushr 4]
                out[i * 2 + 1] = chars[v and 0x0f]
            }
            return String(out)
        }
    }
}
