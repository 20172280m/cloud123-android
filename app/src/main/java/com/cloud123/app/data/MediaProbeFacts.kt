package com.cloud123.app.data

internal object MediaProbeFacts {
    /** MediaFormat duration是微秒；比较前先转换，不能拿微秒与累计毫秒比较。 */
    fun durationMs(previousMs: Long, trackUs: Long): Long = maxOf(previousMs.coerceAtLeast(0), trackUs.coerceAtLeast(0) / 1000)
    fun validatePrefixRange(value: String?, limit: Int) {
        require(limit > 0)
        val match = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(value.orEmpty()) ?: error("媒体探测范围响应无效")
        val a = match.groupValues[1].toLongOrNull()
        val z = match.groupValues[2].toLongOrNull()
        val total = match.groupValues[3].toLongOrNull()
        require(a == 0L && z != null && total != null && z >= 0 && z < total && z < limit) { "媒体探测范围偏移无效" }
    }
}
