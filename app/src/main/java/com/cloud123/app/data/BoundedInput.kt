package com.cloud123.app.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 不相信 Content-Length；读入前逐块检查上限，避免未知长度响应吃满堆。 */
internal object BoundedInput {
    fun read(input: InputStream, maximum: Long, checkActive: () -> Unit = {}): ByteArray {
        require(maximum in 1..Int.MAX_VALUE.toLong())
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            checkActive()
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), maximum - out.size() + 1).toInt())
            if (n < 0) break
            if (n == 0) continue
            require(out.size().toLong() + n <= maximum) { "文件超过内置预览大小上限，请下载后查看" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
