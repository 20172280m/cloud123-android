package com.cloud123.app.data

import java.io.InputStream
import java.io.IOException

/** 固定内存窗口的精确读写；skip() 返回 0 时仍能推进，EOF 不会静默截断上传。 */
object UploadStreams {
    fun skipFully(input: InputStream, offset: Long, checkActive: () -> Unit = {}) {
        require(offset >= 0)
        var left = offset
        while (left > 0) {
            checkActive()
            val skipped = input.skip(left)
            if (skipped > 0) left -= skipped
            else { if (input.read() < 0) throw IOException("文件不完整，无法定位分片"); left-- }
        }
    }
    fun copyExactly(input: InputStream, length: Long, checkActive: () -> Unit = {}, progress: (Long) -> Unit = {}, write: (ByteArray, Int) -> Unit) {
        require(length >= 0)
        val buffer = ByteArray(64 * 1024)
        var sent = 0L
        var sampledAt = System.nanoTime()
        while (sent < length) {
            checkActive()
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), length - sent).toInt())
            if (read < 0) throw IOException("文件内容发生变化或读取不完整")
            if (read == 0) continue
            write(buffer, read)
            sent += read
            val now = System.nanoTime()
            if (now - sampledAt >= 250_000_000 || sent == length) { progress(sent); sampledAt = now }
        }
    }
}
