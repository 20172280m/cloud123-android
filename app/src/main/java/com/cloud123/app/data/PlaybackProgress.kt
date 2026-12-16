package com.cloud123.app.data

import com.cloud123.app.model.PanFile

/** Content identity for remembered player state; etag changes invalidate state even when FileId stays stable. */
internal data class PlaybackFileIdentity(
    val fileId: String,
    val etag: String,
    val fallbackSize: Long,
    val fallbackModifiedAt: Long,
)

internal fun playbackFileIdentity(file: PanFile): PlaybackFileIdentity =
    if (file.etag.isNotBlank()) PlaybackFileIdentity(file.id, file.etag, file.size, 0L)
    else PlaybackFileIdentity(file.id, "", file.size, file.modifiedAt)

/** 本次打开的起点固定，后续保存只参考当前播放位置和本次操作。 */
internal class PlaybackProgress(
    loaded: PlaybackRecord,
    /**
     * 起播是否直接跳过片头（自动跳过片头 + 立即跳过片头都开启时才为 true）。
     * 关掉任一开关后重播/新播都从头开始，不再被片头标记顶到片头之后。
     */
    skipIntroAtStart: Boolean = true,
) {
    val startMs: Long = loaded.positionMs.takeIf {
        !loaded.finished && it > 0 && (loaded.durationMs <= 0 || it < loaded.durationMs)
    } ?: (loaded.introSeconds.coerceAtLeast(0) * 1000L).takeIf {
        // 片头有开始时间时不能起播就跳到片头结束（会连片头前的正片一起跳掉），
        // 从头播、心跳到片头开始处再自动跳。
        skipIntroAtStart && loaded.introStartSeconds <= 0 &&
            (loaded.durationMs <= 0 || it < loaded.durationMs)
    } ?: 0L

    fun snapshot(
        previous: PlaybackRecord, positionMs: Long, durationMs: Long, completionPercent: Int,
        ready: Boolean, ended: Boolean, explicitSeek: Boolean = false,
    ): PlaybackRecord {
        // 首帧之前、刚打开尚未前进时不重判看完状态。用户主动拖到 0 仍应生效。
        val position = positionMs.coerceAtLeast(0)
        if (!ended && !explicitSeek && (!ready || position == startMs || position == 0L)) return previous
        val duration = durationMs.takeIf { it > 0 } ?: previous.durationMs
        val percent = completionPercent.coerceIn(50, 100)
        val threshold = duration / 100 * percent + (duration % 100 * percent + 99) / 100
        val finished = ended || (duration > 0 && position >= threshold)
        return previous.copy(durationMs = duration, positionMs = if (finished) 0L else position, finished = finished)
    }
}
