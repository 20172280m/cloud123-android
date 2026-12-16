package com.cloud123.app.data

import android.app.DownloadManager as DM
import com.cloud123.app.model.PanFile

/** 只合并同一版本的活动请求。完成、失败和暂停记录都不能挡住新下载。 */
internal object DownloadPolicy {
    fun active(status: Int) = status == DM.STATUS_PENDING || status == DM.STATUS_RUNNING

    fun sameRequest(old: PanFile, next: PanFile, status: Int): Boolean = active(status) &&
        old.id == next.id && old.isFolder == next.isFolder && old.name == next.name &&
        old.etag == next.etag && old.size == next.size && old.downloadSize == next.downloadSize &&
        old.liveSize == next.liveSize && (old.etag.isNotBlank() || old.modifiedAt == next.modifiedAt)

    enum class ExportRecovery { PUBLISH_TEMP, RECORD_SAVED }

    /** 上次保存中断时，只有一个可识别且内容完整的文档才能继续提交。 */
    fun recoverExport(
        temporary: Boolean, finalExists: Boolean, expectedSize: Long, expectedDigest: String,
        input: java.io.InputStream, checkActive: () -> Unit,
    ): ExportRecovery {
        require(temporary != finalExists) { "上次保存结果不明确，请核对保存目录，未覆盖文件" }
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        val size = DownloadProtocol.digestStream(input, hash, expectedSize, checkActive)
        require(size == expectedSize && hash.digest().joinToString("") { "%02x".format(it) } == expectedDigest) {
            "上次保存的内容已变化，请手动核对，未覆盖文件"
        }
        return if (temporary) ExportRecovery.PUBLISH_TEMP else ExportRecovery.RECORD_SAVED
    }

    data class Group(val status: Int, val message: String = "")

    /** 文件夹已建好后，所有文件（含动态照片伴随视频）都收到保存回执才算完成。 */
    fun folder(expected: Int, children: List<Int>): Group {
        val missing = (expected - children.size).coerceAtLeast(0)
        val failed = children.count { it == DM.STATUS_FAILED }
        val paused = children.count { it == DM.STATUS_PAUSED }
        val done = children.count { it == DM.STATUS_SUCCESSFUL }
        return when {
            children.any(::active) -> Group(DM.STATUS_RUNNING, "子文件已保存 $done/$expected，失败 $failed，缺少 $missing")
            children.size != expected -> Group(DM.STATUS_FAILED, "子任务缺失，请核对目录后重新下载")
            failed > 0 -> Group(DM.STATUS_FAILED, "$failed 个子文件失败，已保存 $done/$expected")
            paused > 0 -> Group(DM.STATUS_PAUSED, "$paused 个子文件暂停，已保存 $done/$expected")
            done == expected -> Group(DM.STATUS_SUCCESSFUL)
            else -> Group(DM.STATUS_FAILED, "子文件状态未确认")
        }
    }
}
