package com.cloud123.app.data.guangya

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal data class GuangyaFileHashes(
    val md5Base64: String,
    val md5Hex: String,
    val sha1HexUpper: String,
    val gcid: String,
    val cid: String,
)

/**
 * 光鸭上传散列与阿里云 OSS STS 签名算法，严格对齐 guangya_api.dart：
 * - chunkSize: <=128MB -> 256KB, <=256MB -> 512KB, <=512MB -> 1MB, >512MB -> 2MB
 * - GCID = SHA1(concat(chunkSha1Bytes)).toUpperCase()
 * - CID  = SHA1(concat(head20KB, mid20KB, tail20KB)).toUpperCase()（不足 60KB 时为全文件 SHA1）
 */
internal object GuangyaHashes {
    private const val SAMPLE_SIZE = 20_480
    private const val FULL_CID_THRESHOLD = 61_440L
    const val EMPTY_SHA1_HEX_UPPER = "DA39A3EE5E6B4B0D3255BFEF95601890AFD80709"

    fun cidRangesFor(fileSize: Long): List<LongRange> {
        require(fileSize >= 0) { "文件大小无效：$fileSize" }
        if (fileSize == 0L) return emptyList()
        if (fileSize < FULL_CID_THRESHOLD) return listOf(0L until fileSize)
        val s = SAMPLE_SIZE.toLong()
        val midStart = fileSize / 3L
        val tailStart = (fileSize - s).coerceAtLeast(0L)
        return listOf(
            0L until s,
            midStart until (midStart + s),
            tailStart until fileSize,
        )
    }

    /** 基于区间采样字节计算光鸭 CID；与全流式 `calculate` 使用完全相同的采样窗口。 */
    fun computeCidFromRanges(
        fileSize: Long,
        fetchRange: (start: Long, endInclusive: Long) -> ByteArray,
    ): String {
        val ranges = cidRangesFor(fileSize)
        if (ranges.isEmpty()) return EMPTY_SHA1_HEX_UPPER
        val digest = MessageDigest.getInstance("SHA-1")
        for (range in ranges) {
            val expectedLen = (range.last - range.first + 1).toInt()
            val bytes = fetchRange(range.first, range.last)
            require(bytes.size == expectedLen) {
                "Range ${range.first}-${range.last} 返回字节数不匹配：期望 $expectedLen，实际 ${bytes.size}"
            }
            digest.update(bytes)
        }
        return digest.digest().toHexUpper()
    }

    fun chunkSizeFor(fileSize: Long): Int = when {
        fileSize <= 128L * 1024 * 1024 -> 256 * 1024
        fileSize <= 256L * 1024 * 1024 -> 512 * 1024
        fileSize <= 512L * 1024 * 1024 -> 1024 * 1024
        else -> 2 * 1024 * 1024
    }

    fun calculate(fileSize: Long, openStream: () -> InputStream): GuangyaFileHashes {
        require(fileSize >= 0) { "文件大小无效：$fileSize" }
        val md5 = MessageDigest.getInstance("MD5")
        val fullSha1 = MessageDigest.getInstance("SHA-1")
        val gcidDigest = MessageDigest.getInstance("SHA-1")
        val chunkDigest = MessageDigest.getInstance("SHA-1")
        val chunkSize = chunkSizeFor(fileSize)

        val cidDigest = MessageDigest.getInstance("SHA-1")
        val midStart = (fileSize / 3L)
        val tailStart = (fileSize - SAMPLE_SIZE).coerceAtLeast(0L)

        var offset = 0L
        var chunkWritten = 0
        val buf = ByteArray(64 * 1024)
        openStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md5.update(buf, 0, read)
                fullSha1.update(buf, 0, read)

                // GCID 分块累计 SHA1
                var pos = 0
                while (pos < read) {
                    val take = minOf(chunkSize - chunkWritten, read - pos)
                    chunkDigest.update(buf, pos, take)
                    chunkWritten += take
                    pos += take
                    if (chunkWritten == chunkSize) {
                        gcidDigest.update(chunkDigest.digest())
                        chunkDigest.reset()
                        chunkWritten = 0
                    }
                }

                // CID 三段采样：全文件 < 61440 时与 fullSha1 一致，否则采集首/中/尾各 20480B
                if (fileSize >= FULL_CID_THRESHOLD) {
                    feedSampleWindow(cidDigest, buf, read, offset, 0L, SAMPLE_SIZE.toLong())
                    feedSampleWindow(cidDigest, buf, read, offset, midStart, midStart + SAMPLE_SIZE)
                    feedSampleWindow(cidDigest, buf, read, offset, tailStart, fileSize)
                }
                offset += read
            }
        }
        if (chunkWritten > 0 || fileSize == 0L) {
            gcidDigest.update(chunkDigest.digest())
        }
        val md5Bytes = md5.digest()
        val fullSha1Upper = fullSha1.digest().toHexUpper()
        val gcid = gcidDigest.digest().toHexUpper()
        val cid = if (fileSize < FULL_CID_THRESHOLD) fullSha1Upper else cidDigest.digest().toHexUpper()
        return GuangyaFileHashes(
            md5Base64 = Base64.getEncoder().encodeToString(md5Bytes),
            md5Hex = md5Bytes.toHexLower(),
            sha1HexUpper = fullSha1Upper,
            gcid = gcid,
            cid = cid,
        )
    }

    private fun feedSampleWindow(
        digest: MessageDigest,
        buf: ByteArray,
        read: Int,
        bufStart: Long,
        winStart: Long,
        winEnd: Long,
    ) {
        val bufEnd = bufStart + read
        val overlapStart = maxOf(bufStart, winStart)
        val overlapEnd = minOf(bufEnd, winEnd)
        if (overlapEnd > overlapStart) {
            digest.update(buf, (overlapStart - bufStart).toInt(), (overlapEnd - overlapStart).toInt())
        }
    }

    fun ossHttpDate(millis: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("GMT")
        return fmt.format(Date(millis))
    }

    fun ossAuthorization(
        accessKeyId: String,
        secretAccessKey: String,
        method: String,
        contentType: String,
        ossDate: String,
        canonicalizedOssHeaders: Map<String, String>,
        canonicalizedResource: String,
    ): String {
        val canonicalHeaders = canonicalizedOssHeaders.entries
            .map { (k, v) -> k.lowercase(Locale.ROOT) to v.trim() }
            .sortedBy { it.first }
            .joinToString("\n") { "${it.first}:${it.second}" }
        val stringToSign = buildString {
            append(method.uppercase(Locale.ROOT)).append('\n')
            append('\n') // Content-MD5
            append(contentType).append('\n')
            append(ossDate).append('\n')
            if (canonicalHeaders.isNotEmpty()) append(canonicalHeaders).append('\n')
            append(canonicalizedResource)
        }
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secretAccessKey.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(stringToSign.toByteArray(Charsets.UTF_8)))
        return "OSS $accessKeyId:$signature"
    }

    fun parseUploadIdFromXml(xml: String): String? =
        Regex("<UploadId>(.*?)</UploadId>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }

    private fun ByteArray.toHexUpper(): String = joinToString("") { "%02X".format(it) }
    private fun ByteArray.toHexLower(): String = joinToString("") { "%02x".format(it) }
}
