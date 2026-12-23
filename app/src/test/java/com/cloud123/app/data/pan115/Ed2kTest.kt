package com.cloud123.app.data.pan115

import org.junit.Assert.assertEquals
import org.junit.Test

class Ed2kTest {
    @Test
    fun md4_matchesRfc1320Vectors() {
        val vectors = listOf(
            "" to "31D6CFE0D16AE931B73C59D7E0C089C0",
            "a" to "BDE52CB31DE33E46245E05FBDBD6FB24",
            "abc" to "A448017AAF21D8525FC10AE87AA6729D",
            "message digest" to "D9130A8164549FE818874806E1C7014B",
            "abcdefghijklmnopqrstuvwxyz" to "D79E1C308AA5BBCDEEA8ED63DF412DA9",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789" to "043F8582F241DB351CE627E153E7F0E4",
            "1234567890".repeat(8) to "E33B4DDC9C38F2199C3E7B164FCC0536",
        )
        vectors.forEach { (input, expected) ->
            val actual = Md4.toHexUpper(Md4.digest(input.toByteArray(Charsets.US_ASCII)))
            assertEquals("MD4 vector failed for '$input'", expected, actual)
        }
    }

    @Test
    fun ed2k_handlesEmptySingleBoundaryAndMultiChunk() {
        // 0 字节
        assertEquals("31D6CFE0D16AE931B73C59D7E0C089C0", Ed2kGenerator.computeHash(ByteArray(0)))

        // 单块（< 9,728,000）直接等于 MD4
        val small = "hello world".toByteArray(Charsets.UTF_8)
        assertEquals(Md4.toHexUpper(Md4.digest(small)), Ed2kGenerator.computeHash(small))

        // 恰好等于 9,728,000：eMule 规范必须追加空块 MD4 再做 MD4
        val exact = ByteArray(Ed2kGenerator.CHUNK_SIZE) { 0x41 }
        val emptyHash = Md4.digest(ByteArray(0))
        val expectedExact = Md4.toHexUpper(Md4.digest(Md4.digest(exact) + emptyHash))
        assertEquals(expectedExact, Ed2kGenerator.computeHash(exact))

        // 大于 9,728,000：两块 MD4 拼接后再做 MD4
        val multi = ByteArray(Ed2kGenerator.CHUNK_SIZE + 5) { 0x42 }
        val firstChunk = multi.copyOfRange(0, Ed2kGenerator.CHUNK_SIZE)
        val secondChunk = multi.copyOfRange(Ed2kGenerator.CHUNK_SIZE, multi.size)
        val expectedMulti = Md4.toHexUpper(Md4.digest(Md4.digest(firstChunk) + Md4.digest(secondChunk)))
        assertEquals(expectedMulti, Ed2kGenerator.computeHash(multi))
    }

    @Test
    fun formatLink_sanitizesSeparatorsAndFormatsStandardUri() {
        val link = Ed2kGenerator.formatLink("Demo|Movie\n2026.mkv", 123456L, "abcd1234")
        assertEquals("ed2k://|file|Demo_Movie 2026.mkv|123456|ABCD1234|/", link)
    }
}
