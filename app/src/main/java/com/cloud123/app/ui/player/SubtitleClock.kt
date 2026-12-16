package com.cloud123.app.ui.player

/** Media3 的渲染时间单位为微秒。延后显示时，字幕渲染器读取更早的媒体位置。 */
internal class SubtitleClock(initialDelayMs: Int) {
    @Volatile private var offsetUs = initialDelayMs.coerceIn(-60_000, 60_000) * 1000L

    fun setDelay(delayMs: Int) {
        offsetUs = delayMs.coerceIn(-60_000, 60_000) * 1000L
    }

    fun positionUs(mediaPositionUs: Long): Long = mediaPositionUs - offsetUs
}
