package com.cloud123.app.ui.preview

import kotlin.math.floor
import kotlin.math.sqrt

/** 只用于预览缩略页，不以不受控的 PDF 宽高创建位图。 */
internal object PdfRenderPlan {
    const val MAX_PIXELS_PER_PAGE = 2_000_000L
    const val MAX_TOTAL_BYTES = 32L * 1024 * 1024
    data class Size(val width: Int, val height: Int) { val bytes: Long get() = width.toLong() * height * 4 }
    fun size(width: Int, height: Int): Size {
        require(width > 0 && height > 0) { "PDF 页面尺寸无效" }
        val factor = minOf(1080.0 / width, 2048.0 / height, sqrt(MAX_PIXELS_PER_PAGE.toDouble() / width / height))
        val w = floor(width * factor).toInt().coerceIn(1, 1080)
        val h = floor(height * factor).toInt().coerceIn(1, 2048)
        return Size(w, h)
    }
}
