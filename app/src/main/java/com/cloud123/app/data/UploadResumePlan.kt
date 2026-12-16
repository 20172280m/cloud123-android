package com.cloud123.app.data

/** 服务器分片是续传事实来源；严格校验编号与实际长度，不能把本地“上传过”当作远端已存在。 */
data class RemoteUploadPart(val number: Int, val size: Long)
object UploadResumePlan {
    const val SESSION_TTL_MS = 7L * 24 * 3600 * 1000
    /** 合并已发起后仅查询，不受来源变动或普通七天上传TTL重建逻辑影响。 */
    fun queryOnly(uploadFileStatus: Int): Boolean = uploadFileStatus == 255
    fun validParts(size: Long, slice: Long, parts: List<RemoteUploadPart>): Set<Int> {
        require(size >= 0 && slice > 0)
        val count = if (size == 0L) 1L else (size - 1) / slice + 1
        require(count <= Int.MAX_VALUE)
        return parts.filter { part ->
            part.number.toLong() in 1..count && part.size == minOf(slice, size - (part.number - 1L) * slice)
        }.map { it.number - 1 }.toSet()
    }
    fun explicitlyExpired(message: String): Boolean =
        Regex("(?i)\\bNoSuchUpload\\b|(?:上传会话|分片会话)(?:已)?(?:过期|失效|不存在)").containsMatchIn(message)
    fun sessionValid(savedAt: Long, now: Long): Boolean = savedAt > 0 && now >= savedAt && now - savedAt <= SESSION_TTL_MS
    fun verifyEtag(expected: String, actual: String) {
        val normalized = actual.trim().trim('"')
        require(normalized.isEmpty() || normalized.equals(expected, true)) { "文件校验失败，请重试" }
    }
}
