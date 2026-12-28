package com.cloud123.app.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** 不相信 Content-Length；读入前逐块检查上限，避免未知长度响应吃满堆。 */
internal object BoundedInput {
    fun read(input: InputStream, maximum: Long, checkActive: () -> Unit = {}): ByteArray {
        val out = ByteArrayOutputStream()
        copy(input, out, maximum, checkActive)
        return out.toByteArray()
    }

    fun copy(input: InputStream, out: OutputStream, maximum: Long, checkActive: () -> Unit = {}) {
        require(maximum in 1..Int.MAX_VALUE.toLong())
        var written = 0L
        val buffer = ByteArray(16 * 1024)
        while (true) {
            checkActive()
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), maximum - written + 1).toInt())
            if (n < 0) break
            if (n == 0) continue
            require(written + n <= maximum) { "文件超过内置预览大小上限，请下载后查看" }
            out.write(buffer, 0, n)
            written += n
        }
    }
}
