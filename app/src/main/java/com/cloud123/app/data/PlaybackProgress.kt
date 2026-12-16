package com.cloud123.app.data

/** 本次打开的起点固定，后续保存只参考当前播放位置和本次操作。 */
internal class PlaybackProgress(loaded: PlaybackRecord) {
    val startMs: Long = loaded.positionMs.takeIf {
        !loaded.finished && it > 0 && (loaded.durationMs <= 0 || it < loaded.durationMs)
    } ?: (loaded.introSeconds.coerceAtLeast(0) * 1000L).takeIf {
        loaded.durationMs <= 0 || it < loaded.durationMs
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
