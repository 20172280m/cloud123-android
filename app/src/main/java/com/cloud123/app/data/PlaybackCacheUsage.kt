package com.cloud123.app.data

import java.io.Closeable

/** 播放器和下一集预加载共用同一目录，最后一个使用者退出后才能释放 Media3。 */
internal class PlaybackCacheUsage(
    private val disabled: () -> Boolean,
    private val scheduleCleanup: () -> Unit,
) {
    private var users = 0

    @Synchronized fun <T : Any> acquire(create: () -> T): Use<T>? {
        if (disabled()) return null
        val value = create()
        users++
        return Use(value) {
            synchronized(this) {
                users--
                if (users == 0 && disabled()) scheduleCleanup()
            }
        }
    }

    @Synchronized fun cleanIfDisabled(clean: () -> Unit) {
        // 排队期间可能重新启用磁盘缓存，需要再次核对。
        if (users == 0 && disabled()) clean()
    }

    class Use<T>(val value: T, private var release: (() -> Unit)?) : Closeable {
        @Synchronized override fun close() {
            val action = release
            release = null
            action?.invoke()
        }
    }
}
