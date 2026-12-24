package com.cloud123.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class QrCodeEncoderTest {
    private val exp = IntArray(512)
    private val log = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            exp[i + 255] = x
            log[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11D
        }
    }

    // EC Level M: totalCodewords, ecPerBlock, g1Count, g1Data, g2Count, g2Data
    private val specs = arrayOf(
        intArrayOf(26, 10, 1, 16, 0, 0),
        intArrayOf(44, 16, 1, 28, 0, 0),
        intArrayOf(70, 26, 1, 44, 0, 0),
        intArrayOf(100, 18, 2, 32, 0, 0),
        intArrayOf(134, 24, 2, 43, 0, 0),
        intArrayOf(172, 16, 4, 27, 0, 0),
        intArrayOf(196, 18, 4, 31, 0, 0),
        intArrayOf(242, 22, 2, 38, 2, 39),
        intArrayOf(292, 22, 3, 36, 2, 37),
        intArrayOf(346, 26, 4, 43, 1, 44),
        intArrayOf(404, 30, 1, 50, 4, 51),
        intArrayOf(466, 22, 6, 36, 2, 37),
        intArrayOf(532, 22, 8, 37, 1, 38),
        intArrayOf(581, 24, 4, 40, 5, 41),
        intArrayOf(655, 24, 5, 41, 5, 42),
    )

    private val alignCenters = arrayOf(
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

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

    private fun bch(data: Int, poly: Int, shift: Int, bits: Int): Int {
        var rem = data shl shift
        for (i in (bits - 1) downTo 0) {
            if ((rem and (1 shl (i + shift))) != 0) {
                rem = rem xor (poly shl i)
            }
        }
        return ((data shl shift) or rem) and ((1 shl (bits + shift)) - 1)
    }

    private fun decodeAndVerify(payload: String, matrix: Array<BooleanArray>) {
        val n = matrix.size
        assertTrue("size=$n must satisfy 4*v+17", n >= 21 && (n - 17) % 4 == 0)
        val version = (n - 17) / 4

        // 1) Fixed dark module at (size - 8, 8) must ALWAYS be dark
        assertTrue("dark module must be true for v$version", matrix[n - 8][8])

        // 2) Format info copy 1 (top-left, MSB at (8,0) down to LSB at (0,8))
        var fmt1 = 0
        val copy1Coords = listOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8,
        )
        for ((r, c) in copy1Coords) {
            fmt1 = (fmt1 shl 1) or if (matrix[r][c]) 1 else 0
        }

        // Format info copy 2 (bottom-left vertical MSB 14..8, top-right horizontal 7..0)
        var fmt2 = 0
        for (r in (n - 1) downTo (n - 7)) {
            fmt2 = (fmt2 shl 1) or if (matrix[r][8]) 1 else 0
        }
        for (c in (n - 8) until n) {
            fmt2 = (fmt2 shl 1) or if (matrix[8][c]) 1 else 0
        }
        assertEquals("two format info copies must match for v$version", fmt1, fmt2)

        val expectedByMask = (0..7).associateBy { mask -> bch(mask, 0x537, 10, 5) xor 0x5412 }
        val mask = expectedByMask[fmt1]
        assertTrue("format bits 0x${fmt1.toString(16)} must be valid EC=M ISO-18004 format for v$version", mask != null)

        // 3) Alignment patterns (including edge patterns on row/col 6 for v7+)
        val reserved = Array(n) { BooleanArray(n) }
        for (r in 0..7) for (c in 0..7) reserved[r][c] = true
        for (r in 0..7) for (c in (n - 8) until n) reserved[r][c] = true
        for (r in (n - 8) until n) for (c in 0..7) reserved[r][c] = true
        for (i in 0 until n) {
            reserved[6][i] = true
            reserved[i][6] = true
        }
        val centers = alignCenters[version - 1]
        if (centers.isNotEmpty()) {
            val first = centers.first()
            val last = centers.last()
            for (cr in centers) {
                for (cc in centers) {
                    val hitsCorner = (cr == first && (cc == first || cc == last)) || (cr == last && cc == first)
                    if (hitsCorner) continue
                    for (dr in -2..2) {
                        for (dc in -2..2) {
                            val expectedDark = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
                            assertEquals("alignment ($cr,$cc)+($dr,$dc) v$version", expectedDark, matrix[cr + dr][cc + dc])
                            reserved[cr + dr][cc + dc] = true
                        }
                    }
                }
            }
        }
        for (i in 0..8) {
            reserved[8][i] = true
            reserved[i][8] = true
        }
        for (i in 0..7) {
            reserved[8][n - 1 - i] = true
            reserved[n - 1 - i][8] = true
        }
        if (version >= 7) {
            val expectedVer = bch(version, 0x1F25, 12, 6)
            var v1 = 0
            var v2 = 0
            for (i in 17 downTo 0) {
                val a = n - 11 + i % 3
                val b = i / 3
                v1 = (v1 shl 1) or if (matrix[a][b]) 1 else 0
                v2 = (v2 shl 1) or if (matrix[b][a]) 1 else 0
                reserved[a][b] = true
                reserved[b][a] = true
            }
            assertEquals("version info copy 1 v$version", expectedVer, v1)
            assertEquals("version info copy 2 v$version", expectedVer, v2)
        }

        // 4) Unmask and extract codewords
        val rawBits = ArrayList<Int>(n * n)
        var right = n - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until n) {
                val up = ((right + 1) and 2) == 0
                val r = if (up) n - 1 - vert else vert
                for (dx in 0..1) {
                    val c = right - dx
                    if (reserved[r][c]) continue
                    val masked = when (mask!!) {
                        0 -> (r + c) % 2 == 0
                        1 -> r % 2 == 0
                        2 -> c % 3 == 0
                        3 -> (r + c) % 3 == 0
                        4 -> (r / 2 + c / 3) % 2 == 0
                        5 -> (r * c) % 2 + (r * c) % 3 == 0
                        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
                        else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
                    }
                    val bit = (if (matrix[r][c]) 1 else 0) xor (if (masked) 1 else 0)
                    rawBits += bit
                }
            }
            right -= 2
        }

        val spec = specs[version - 1]
        val totalCw = spec[0]
        val ecLen = spec[1]
        val g1Count = spec[2]
        val g1Data = spec[3]
        val g2Count = spec[4]
        val g2Data = spec[5]
        val codewords = IntArray(totalCw) { idx ->
            var v = 0
            for (b in 0..7) v = (v shl 1) or rawBits[idx * 8 + b]
            v
        }

        // 5) Deinterleave blocks & verify RS syndromes are all zero
        val blockCount = g1Count + g2Count
        val dataBlocks = Array(blockCount) { i -> IntArray(if (i < g1Count) g1Data else g2Data) }
        val ecBlocks = Array(blockCount) { IntArray(ecLen) }
        var pos = 0
        val maxData = if (g2Count > 0) g2Data else g1Data
        for (i in 0 until maxData) {
            for (b in 0 until blockCount) {
                if (i < dataBlocks[b].size) dataBlocks[b][i] = codewords[pos++]
            }
        }
        for (i in 0 until ecLen) {
            for (b in 0 until blockCount) {
                ecBlocks[b][i] = codewords[pos++]
            }
        }
        assertEquals(totalCw, pos)
        for (b in 0 until blockCount) {
            val fullBlock = dataBlocks[b] + ecBlocks[b]
            for (sIdx in 0 until ecLen) {
                var syn = 0
                for (byte in fullBlock) syn = gfMul(syn, exp[sIdx]) xor byte
                assertEquals("RS syndrome must be 0 for v$version block $b idx $sIdx", 0, syn)
            }
        }

        // 6) Decode Byte-mode payload and assert exact round-trip equality
        val dataBits = ArrayList<Int>()
        for (b in 0 until blockCount) {
            for (byte in dataBlocks[b]) {
                for (i in 7 downTo 0) dataBits += (byte ushr i) and 1
            }
        }
        var cur = 0
        fun readBits(count: Int): Int {
            var v = 0
            repeat(count) { v = (v shl 1) or dataBits[cur++] }
            return v
        }
        assertEquals("Byte mode indicator", 0b0100, readBits(4))
        val len = readBits(if (version <= 9) 8 else 16)
        val decodedBytes = ByteArray(len) { readBits(8).toByte() }
        assertEquals(payload, String(decodedBytes, Charsets.UTF_8))
    }

    @Test
    fun encode_roundTripsAllVersionsAndRealLoginUrls() {
        val cases = listOf(
            "https://115.com",
            "https://yun.115.com/scan/dg-635fce2796afc34e2eb624de9092a10304a4e21f",
            "https://115.com/scan/dg-cc61b93617ef143af05e307b8c3103d6223cd896",
            "https://115.com/scan/dg-484ef9db93cc8f310288ea9379514ed210eaafb9",
            "https://account.guangyapan.com/oauth/device?user_code=ABCD-1234",
            "a".repeat(12),
            "b".repeat(24),
            "c".repeat(40),
            "d".repeat(60),
            "e".repeat(82),
            "f".repeat(104),
            "g".repeat(120),
            "h".repeat(150),
            "i".repeat(178),
            "j".repeat(210),
            "k".repeat(248),
            "m".repeat(284),
            "n".repeat(328),
            "p".repeat(359),
            "q".repeat(408),
        )
        val dumpDir = System.getProperty("qr.dump.dir")?.takeIf { it.isNotBlank() }?.let(::File)
        cases.forEachIndexed { idx, text ->
            val matrix = QrCodeEncoder.encode(text)
            decodeAndVerify(text, matrix)
            if (dumpDir != null) {
                dumpDir.mkdirs()
                val lines = matrix.joinToString("\n") { row ->
                    row.joinToString("") { if (it) "1" else "0" }
                }
                File(dumpDir, "case_${idx}.txt").writeText("$text\n$lines\n", Charsets.UTF_8)
            }
        }
        // Check timing & quiet separator spot check
        val m115 = QrCodeEncoder.encode("https://115.com/scan/dg-cc61b93617ef143af05e307b8c3103d6223cd896")
        assertEquals(37, m115.size)
        assertFalse(m115[7][7])
    }
}
