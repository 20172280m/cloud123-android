package com.cloud123.app.ui.resource

/** 首组和余下各行分别占用完整的一行，避免奇数张时在末尾留下半行空位。 */
internal class MagnetGrid(
    val columns: Int,
    val ratio: Float,
    val contentWidth: Float,
    private val leadCount: Int,
    private val leadSpan: Int,
    private val restSpan: Int,
) {
    fun span(index: Int) = if (index < leadCount) leadSpan else restSpan
}

internal fun magnetGrid(count: Int, width: Float, height: Float, gap: Float): MagnetGrid {
    val videoRatio = 16f / 9f
    if (count < 1 || width <= 0f) return MagnetGrid(1, videoRatio, width.coerceAtLeast(0f), 0, 1, 1)
    if (width > height && height > 0f) {
        if (count == 1) return MagnetGrid(1, videoRatio, minOf(width, height * videoRatio), 1, 1, 1)
        // 横屏先排双图行，再排三图行。例如 5 张为 2 + 3，7 张为 2 + 2 + 3。
        val paired = when (count % 3) { 1 -> 4; 2 -> 2; else -> 0 }
        val pairRows = paired / 2
        val tripleRows = (count - paired) / 3
        val rows = pairRows + tripleRows
        val available = height - gap * (rows - 1)
        // 每行单图宽度为 (总宽 + 间距) / 列数 - 间距。两行以内按高度反推居中宽度。
        val contentWidth = if (rows in 1..2 && available > 0f) {
            val fit = (available * videoRatio + gap * rows) / (pairRows / 2f + tripleRows / 3f) - gap
            minOf(width, fit.coerceAtLeast(240f))
        } else width
        return MagnetGrid(6, videoRatio, contentWidth, paired, 3, 2)
    }
    // 竖屏每次把一对拆成两张通栏图，最多三张。长列表默认双列，奇数时首图通栏。
    val base = count % 2
    val lead = minOf(count, base + 2)
    val pairs = (count - lead) / 2
    val available = height - gap * (lead + pairs - 1)
    val target = (available * videoRatio + pairs * gap / 2f) / (lead + pairs / 2f)
    // 4–6 张优先使用选定的拼图。更多图片只在能容下放大的首行时才展开。
    val minWidth = width * 0.86f
    val expand = count <= 6 || target >= minWidth
    val contentWidth = if (expand && available > 0f) target.coerceIn(minWidth, width) else width
    return MagnetGrid(2, videoRatio, contentWidth, if (expand) lead else base, 2, 1)
}
