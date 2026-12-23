package com.cloud123.app.data.pan115

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

/**
 * 115 客户端 m115 混合加密编解码（用于 `proapi.115.com/app/chrome/downurl` 与 `lixianssp/?ac=add_task_urls`）。
 * 算法与公开参考实现（115driver / elevengo / 115drive-webdav）逐字节对齐，纯 JVM 实现兼容 minSdk 26 与单测。
 */
internal object Pan115Crypto {
    private val random = SecureRandom()

    private val RSA_N = BigInteger(
        "8686980c0f5a24c4b9d43020cd2c22703ff3f450756529058b1cf88f09b86021" +
            "36477198a6e2683149659bd122c33592fdb5ad47944ad1ea4d36c6b172aad633" +
            "8c3bb6ac6227502d010993ac967d1aef00f0c8e038de2e4d3bc2ec368af2e9f1" +
            "0a6f1eda4f7262f136420c07c331b871bf139f74f3010e3c4fe57df3afb71683",
        16,
    )
    private val RSA_E = BigInteger("10001", 16)
    private val KEY_LENGTH = RSA_N.bitLength() / 8 // 128

    private val XOR_KEY_SEED = intArrayOf(
        0xf0, 0xe5, 0x69, 0xae, 0xbf, 0xdc, 0xbf, 0x8a,
        0x1a, 0x45, 0xe8, 0xbe, 0x7d, 0xa6, 0x73, 0xb8,
        0xde, 0x8f, 0xe7, 0xc4, 0x45, 0xda, 0x86, 0xc4,
        0x9b, 0x64, 0x8b, 0x14, 0x6a, 0xb4, 0xf1, 0xaa,
        0x38, 0x01, 0x35, 0x9e, 0x26, 0x69, 0x2c, 0x86,
        0x00, 0x6b, 0x4f, 0xa5, 0x36, 0x34, 0x62, 0xa6,
        0x2a, 0x96, 0x68, 0x18, 0xf2, 0x4a, 0xfd, 0xbd,
        0x6b, 0x97, 0x8f, 0x4d, 0x8f, 0x89, 0x13, 0xb7,
        0x6c, 0x8e, 0x93, 0xed, 0x0e, 0x0d, 0x48, 0x3e,
        0xd7, 0x2f, 0x88, 0xd8, 0xfe, 0xfe, 0x7e, 0x86,
        0x50, 0x95, 0x4f, 0xd1, 0xeb, 0x83, 0x26, 0x34,
        0xdb, 0x66, 0x7b, 0x9c, 0x7e, 0x9d, 0x7a, 0x81,
        0x32, 0xea, 0xb6, 0x33, 0xde, 0x3a, 0xa9, 0x59,
        0x34, 0x66, 0x3b, 0xaa, 0xba, 0x81, 0x60, 0x48,
        0xb9, 0xd5, 0x81, 0x9c, 0xf8, 0x6c, 0x84, 0x77,
        0xff, 0x54, 0x78, 0x26, 0x5f, 0xbe, 0xe8, 0x1e,
        0x36, 0x9f, 0x34, 0x80, 0x5c, 0x45, 0x2c, 0x9b,
        0x76, 0xd5, 0x1b, 0x8f, 0xcc, 0xc3, 0xb8, 0xf5,
    ).map { it.toByte() }.toByteArray()

    private val XOR_CLIENT_KEY = byteArrayOf(
        0x78, 0x06, 0xad.toByte(), 0x4c, 0x33, 0x86.toByte(), 0x5d, 0x18,
        0x4c, 0x01, 0x3f, 0x46,
    )

    fun generateKey(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    fun encode(input: ByteArray, key: ByteArray): String {
        require(key.size == 16) { "m115 密钥长度必须为 16 字节" }
        val payload = input.copyOf()
        xorTransform(payload, xorDeriveKey(key, 4))
        payload.reverse()
        xorTransform(payload, XOR_CLIENT_KEY)
        val buf = ByteArray(16 + payload.size)
        System.arraycopy(key, 0, buf, 0, 16)
        System.arraycopy(payload, 0, buf, 16, payload.size)
        return Base64.getEncoder().encodeToString(rsaEncrypt(buf))
    }

    fun decode(input: String, key: ByteArray): ByteArray {
        require(key.size == 16) { "m115 密钥长度必须为 16 字节" }
        val decoded = rsaDecrypt(Base64.getDecoder().decode(input.trim()))
        require(decoded.size > 16) { "115 响应解密数据异常" }
        val serverKey = decoded.copyOfRange(0, 16)
        val output = decoded.copyOfRange(16, decoded.size)
        xorTransform(output, xorDeriveKey(serverKey, 12))
        output.reverse()
        xorTransform(output, xorDeriveKey(key, 4))
        return output
    }

    internal fun xorDeriveKey(seed: ByteArray, size: Int): ByteArray {
        val key = ByteArray(size)
        for (i in 0 until size) {
            val added = ((seed[i].toInt() and 0xff) + (XOR_KEY_SEED[size * i].toInt() and 0xff)) and 0xff
            val mask = XOR_KEY_SEED[size * (size - i - 1)].toInt() and 0xff
            key[i] = (added xor mask).toByte()
        }
        return key
    }

    internal fun xorTransform(data: ByteArray, key: ByteArray) {
        val dataSize = data.size
        val keySize = key.size
        val mod = dataSize % 4
        for (i in 0 until mod) {
            data[i] = ((data[i].toInt() and 0xff) xor (key[i % keySize].toInt() and 0xff)).toByte()
        }
        for (i in mod until dataSize) {
            data[i] = ((data[i].toInt() and 0xff) xor (key[(i - mod) % keySize].toInt() and 0xff)).toByte()
        }
    }

    internal fun rsaEncrypt(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val maxSlice = KEY_LENGTH - 11
        var offset = 0
        while (offset < input.size) {
            val sliceLen = minOf(maxSlice, input.size - offset)
            val padSize = KEY_LENGTH - sliceLen - 3
            val block = ByteArray(KEY_LENGTH)
            block[0] = 0
            block[1] = 2
            val padBytes = ByteArray(padSize).also { random.nextBytes(it) }
            for (i in 0 until padSize) {
                block[2 + i] = (((padBytes[i].toInt() and 0xff) % 0xff) + 1).toByte()
            }
            block[padSize + 2] = 0
            System.arraycopy(input, offset, block, padSize + 3, sliceLen)
            val enc = BigInteger(1, block).modPow(RSA_E, RSA_N).toByteArray()
            writeFixedBlock(out, enc, KEY_LENGTH)
            offset += sliceLen
        }
        return out.toByteArray()
    }

    internal fun rsaDecrypt(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var offset = 0
        while (offset < input.size) {
            val sliceLen = minOf(KEY_LENGTH, input.size - offset)
            val slice = input.copyOfRange(offset, offset + sliceLen)
            val raw = BigInteger(1, slice).modPow(RSA_E, RSA_N).toByteArray()
            val stripped = if (raw.size > 1 && raw[0].toInt() == 0) raw.copyOfRange(1, raw.size) else raw
            val sep = stripped.indexOfFirst { it.toInt() == 0 }
            if (sep > 0 && sep + 1 < stripped.size) {
                out.write(stripped, sep + 1, stripped.size - sep - 1)
            }
            offset += sliceLen
        }
        return out.toByteArray()
    }

    private fun writeFixedBlock(out: ByteArrayOutputStream, bytes: ByteArray, size: Int) {
        val clean = if (bytes.size > size && bytes[0].toInt() == 0) bytes.copyOfRange(1, bytes.size) else bytes
        if (clean.size < size) {
            out.write(ByteArray(size - clean.size))
        }
        out.write(clean, 0, minOf(clean.size, size))
    }
}
