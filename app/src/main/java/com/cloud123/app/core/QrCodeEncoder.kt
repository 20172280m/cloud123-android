package com.cloud123.app.core

/**
 * 纯 Kotlin ISO-18004 二维码矩阵生成（Byte 模式、EC 等级 M，支持 Version 1..15，最高约 412 字节）。
 * 专用于光鸭云盘 OAuth 与 115 网盘扫码登录二维码渲染，无外部依赖、可离线运行。
 */
internal object QrCodeEncoder {
    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x
            EXP[i + 255] = x
            LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11D
        }
    }

    // EC Level M tables for Versions 1..15:
    // totalCodewords, ecPerBlock, g1Count, g1Data, g2Count, g2Data
    private val VERSION_M_SPECS = arrayOf(
        intArrayOf(26, 10, 1, 16, 0, 0),       // v1  (max 14 bytes)
        intArrayOf(44, 16, 1, 28, 0, 0),       // v2  (max 26 bytes)
        intArrayOf(70, 26, 1, 44, 0, 0),       // v3  (max 42 bytes)
        intArrayOf(100, 18, 2, 32, 0, 0),      // v4  (max 62 bytes)
        intArrayOf(134, 24, 2, 43, 0, 0),      // v5  (max 84 bytes)
        intArrayOf(172, 16, 4, 27, 0, 0),      // v6  (max 106 bytes)
        intArrayOf(196, 18, 4, 31, 0, 0),      // v7  (max 122 bytes)
        intArrayOf(242, 22, 2, 38, 2, 39),     // v8  (max 152 bytes)
        intArrayOf(292, 22, 3, 36, 2, 37),     // v9  (max 180 bytes)
        intArrayOf(346, 26, 4, 43, 1, 44),     // v10 (max 213 bytes)
        intArrayOf(404, 30, 1, 50, 4, 51),     // v11 (max 251 bytes)
        intArrayOf(466, 22, 6, 36, 2, 37),     // v12 (max 287 bytes)
        intArrayOf(532, 22, 8, 37, 1, 38),     // v13 (max 331 bytes)
        intArrayOf(581, 24, 4, 40, 5, 41),     // v14 (max 362 bytes)
        intArrayOf(655, 24, 5, 41, 5, 42),     // v15 (max 412 bytes)
    )

    private val ALIGNMENT_CENTERS = arrayOf(
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50),
        intArrayOf(6, 30, 54),
        intArrayOf(6, 32, 58),
        intArrayOf(6, 34, 62),
        intArrayOf(6, 26, 46, 66),
        intArrayOf(6, 26, 48, 70),
    )

    fun encode(text: String): Array<BooleanArray> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val versionIndex = VERSION_M_SPECS.indexOfFirst { spec ->
            val version = VERSION_M_SPECS.indexOf(spec) + 1
            val countBits = if (version <= 9) 8 else 16
            val dataCodewords = spec[2] * spec[3] + spec[4] * spec[5]
            4 + countBits + bytes.size * 8 <= dataCodewords * 8
        }
        require(versionIndex >= 0) { "二维码内容过长（${bytes.size} 字节）" }
        val version = versionIndex + 1
        val spec = VERSION_M_SPECS[versionIndex]
        val size = version * 4 + 17
        val dataCodewords = spec[2] * spec[3] + spec[4] * spec[5]

        val bits = BitBuffer()
        bits.append(0b0100, 4) // Byte mode
        bits.append(bytes.size, if (version <= 9) 8 else 16)
        for (b in bytes) bits.append(b.toInt() and 0xFF, 8)
        val capacityBits = dataCodewords * 8
        bits.append(0, minOf(4, capacityBits - bits.length))
        while (bits.length % 8 != 0) bits.append(0, 1)
        var padByte = 0xEC
        while (bits.length < capacityBits) {
            bits.append(padByte, 8)
            padByte = if (padByte == 0xEC) 0x11 else 0xEC
        }

        val rawData = bits.toByteArray()
        val blocks = buildBlocks(rawData, spec)
        val codewords = interleave(blocks)

        val best = (0..7).minByOrNull { mask ->
            val candidate = buildMatrix(version, size, codewords, mask)
            penaltyScore(candidate)
        } ?: 0
        return buildMatrix(version, size, codewords, best)
    }

    private fun buildBlocks(data: ByteArray, spec: IntArray): List<Pair<IntArray, IntArray>> {
        val ecLen = spec[1]
        val result = mutableListOf<Pair<IntArray, IntArray>>()
        var offset = 0
        repeat(spec[2]) {
            val len = spec[3]
            val chunk = IntArray(len) { data[offset + it].toInt() and 0xFF }
            offset += len
            result += chunk to rsEncode(chunk, ecLen)
        }
        repeat(spec[4]) {
            val len = spec[5]
            val chunk = IntArray(len) { data[offset + it].toInt() and 0xFF }
            offset += len
            result += chunk to rsEncode(chunk, ecLen)
        }
        return result
    }

    private fun interleave(blocks: List<Pair<IntArray, IntArray>>): IntArray {
        val maxData = blocks.maxOf { it.first.size }
        val maxEc = blocks.maxOf { it.second.size }
        val out = ArrayList<Int>(blocks.sumOf { it.first.size + it.second.size })
        for (i in 0 until maxData) {
            for ((data, _) in blocks) if (i < data.size) out += data[i]
        }
        for (i in 0 until maxEc) {
            for ((_, ec) in blocks) if (i < ec.size) out += ec[i]
        }
        return out.toIntArray()
    }

    private fun rsGenerator(degree: Int): IntArray {
        var gen = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(gen.size + 1)
            val factor = EXP[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], factor)
            }
            gen = next
        }
        return gen
    }

    private fun rsEncode(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGenerator(ecLen)
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecLen) {
                    rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
                }
            }
        }
        return rem
    }

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    private fun buildMatrix(version: Int, size: Int, codewords: IntArray, mask: Int): Array<BooleanArray> {
        val modules = Array(size) { BooleanArray(size) }
        val reserved = Array(size) { BooleanArray(size) }

        fun setFixed(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                modules[r][c] = dark
                reserved[r][c] = true
            }
        }

        fun placeFinder(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = top + dr
                    val c = left + dc
                    if (r !in 0 until size || c !in 0 until size) continue
                    val dark = dr in 0..6 && dc in 0..6 && (
                        dr == 0 || dr == 6 || dc == 0 || dc == 6 ||
                            (dr in 2..4 && dc in 2..4)
                        )
                    setFixed(r, c, dark)
                }
            }
        }

        placeFinder(0, 0)
        placeFinder(0, size - 7)
        placeFinder(size - 7, 0)

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = i % 2 == 0
            setFixed(6, i, dark)
            setFixed(i, 6, dark)
        }

        // Alignment patterns (only skip the three corners overlapping finder patterns;
        // timing pattern at row/col 6 shares valid modules with v7+ edge alignment patterns)
        val centers = ALIGNMENT_CENTERS[version - 1]
        if (centers.isNotEmpty()) {
            val first = centers.first()
            val last = centers.last()
            for (r in centers) {
                for (c in centers) {
                    val hitsFinderCorner = (r == first && (c == first || c == last)) || (r == last && c == first)
                    if (hitsFinderCorner) continue
                    for (dr in -2..2) {
                        for (dc in -2..2) {
                            val dark = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
                            setFixed(r + dr, c + dc, dark)
                        }
                    }
                }
            }
        }

        // Dark module
        setFixed(size - 8, 8, true)

        // Format info placeholders (reserve both strips)
        for (i in 0..8) {
            if (i != 6) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in 0..7) {
            reserved[8][size - 1 - i] = true
            reserved[size - 1 - i][8] = true
        }

        // Version info (v >= 7)
        if (version >= 7) {
            val verBits = encodeBch(version, 0x1F25, 12, 6)
            for (i in 0 until 18) {
                val dark = ((verBits shr i) and 1) != 0
                val a = size - 11 + i % 3
                val b = i / 3
                setFixed(a, b, dark)
                setFixed(b, a, dark)
            }
        }

        // Data placement zig-zag
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val up = ((right + 1) and 2) == 0
                val r = if (up) size - 1 - vert else vert
                for (dx in 0..1) {
                    val c = right - dx
                    if (reserved[r][c]) continue
                    val rawBit = if (bitIdx < totalBits) {
                        val cw = codewords[bitIdx ushr 3]
                        ((cw ushr (7 - (bitIdx and 7))) and 1) != 0
                    } else false
                    bitIdx++
                    val masked = when (mask) {
                        0 -> (r + c) % 2 == 0
                        1 -> r % 2 == 0
                        2 -> c % 3 == 0
                        3 -> (r + c) % 3 == 0
                        4 -> (r / 2 + c / 3) % 2 == 0
                        5 -> (r * c) % 2 + (r * c) % 3 == 0
                        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
                        else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
                    }
                    modules[r][c] = rawBit xor masked
                }
            }
            right -= 2
        }

        // Format info: EC Level M = 00 -> data = (0b00 shl 3) or mask
        // ISO/IEC 18004 Figure 25: bit 0 (LSB) 位于 (0,8) 与 (8,size-1)，bit 14 (MSB) 位于 (8,0) 与 (size-1,8)，
        // 并保留 (size-8, 8) 固定暗模块不被格式信息覆盖。
        val fmtData = mask and 0x7
        val fmtBits = encodeBch(fmtData, 0x537, 10, 5) xor 0x5412
        for (i in 0 until 15) {
            val dark = ((fmtBits shr i) and 1) != 0
            // 副本 1（左上定位角外围）：i=0..5 -> (i,8), i=6 -> (7,8), i=7 -> (8,8), i=8 -> (8,7), i=9..14 -> (8,14-i)
            when {
                i < 6 -> modules[i][8] = dark
                i < 8 -> modules[i + 1][8] = dark
                i == 8 -> modules[8][7] = dark
                else -> modules[8][14 - i] = dark
            }
            // 副本 2（右上横条 + 左下竖条，避开固定暗模块 (size-8, 8)）
            if (i < 8) {
                modules[8][size - 1 - i] = dark
            } else {
                modules[size - 15 + i][8] = dark
            }
        }
        return modules
    }

    private fun encodeBch(data: Int, poly: Int, shift: Int, bits: Int): Int {
        var rem = data shl shift
        val topBit = 1 shl (bits + shift - 1)
        for (i in (bits - 1) downTo 0) {
            if ((rem and (1 shl (i + shift))) != 0) {
                rem = rem xor (poly shl i)
            }
        }
        return ((data shl shift) or rem) and ((topBit shl 1) - 1)
    }

    private fun penaltyScore(m: Array<BooleanArray>): Int {
        val n = m.size
        var score = 0
        // Rule 1 & 2 simplified cleanly
        for (r in 0 until n) {
            var runLen = 1
            var prev = m[r][0]
            for (c in 1 until n) {
                if (m[r][c] == prev) runLen++ else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    prev = m[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (c in 0 until n) {
            var runLen = 1
            var prev = m[0][c]
            for (r in 1 until n) {
                if (m[r][c] == prev) runLen++ else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    prev = m[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val v = m[r][c]
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) score += 3
            }
        }
        return score
    }

    private class BitBuffer {
        private val bytes = ArrayList<Int>()
        var length = 0
            private set

        fun append(value: Int, numBits: Int) {
            for (i in (numBits - 1) downTo 0) {
                val bit = (value ushr i) and 1
                if ((length and 7) == 0) bytes += 0
                if (bit == 1) {
                    val idx = length ushr 3
                    bytes[idx] = bytes[idx] or (1 shl (7 - (length and 7)))
                }
                length++
            }
        }

        fun toByteArray(): ByteArray = ByteArray(bytes.size) { bytes[it].toByte() }
    }
}
