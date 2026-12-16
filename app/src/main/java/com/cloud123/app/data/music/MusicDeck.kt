package com.cloud123.app.data.music

import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.*
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.data.AudioTags
import com.cloud123.app.model.PanFile

internal enum class PlayOrder(val label: String) {
    LOOP("列表循环"), ONE("单曲循环"), RANDOM("随机播放"), SEQUENCE("顺序播放");

    fun next(index: Int, total: Int, step: Int, automatic: Boolean): Int? = when {
        total == 0 -> null
        automatic && this == SEQUENCE && index == total - 1 -> null
        automatic && this == ONE -> index
        this == RANDOM && total > 1 -> (index + kotlin.random.Random.nextInt(1, total)) % total
        else -> (index + total + step) % total
    }
}

/** 主线程上的队列。只在内存保留本次播放信息，临时下载地址不写入本机设置。 */
internal object MusicDeck {
    internal var service: MusicService? = null
    var queue by mutableStateOf<List<Song>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    val current get() = queue.getOrNull(index)
    var expanded by mutableStateOf(false)
    var order by mutableStateOf(PlayOrder.LOOP)
        private set
    private val preferences get() = AccountStorage.preferences(AppGraph.appContext, "cloud123_music")
    var playing by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf("")
    var tags by mutableStateOf(AudioTags())
    var lyrics by mutableStateOf<List<Lyric>>(emptyList())
    var readingLyrics by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var timer by mutableIntStateOf(0)
        private set
    var secondsLeft by mutableLongStateOf(0)
    private var deadline = 0L

    fun cycleOrder() {
        changeOrder(PlayOrder.entries[(order.ordinal + 1) % PlayOrder.entries.size])
    }

    private fun changeOrder(value: PlayOrder) {
        order = value
        preferences.edit().putString("playMode", value.name).apply()
    }

    fun scheduleStop(minutes: Int) {
        timer = minutes
        secondsLeft = maxOf(0, minutes) * 60L
        deadline = SystemClock.elapsedRealtime() + secondsLeft * 1000
    }

    fun tick() {
        if (timer <= 0) return
        secondsLeft = ((deadline - SystemClock.elapsedRealtime() + 999) / 1000).coerceAtLeast(0L)
        if (secondsLeft == 0L) {
            scheduleStop(0)
            pause()
        }
    }

    fun openFile(file: PanFile, siblings: List<PanFile>, folder: String): Boolean {
        val selection = musicPlaybackSelection(file, siblings, folder) ?: return false
        play(selection.songs, selection.index)
        return true
    }

    fun play(list: List<Song>, start: Int, shuffle: Boolean = false) {
        if (start !in list.indices) return
        queue = list
        if (shuffle) changeOrder(PlayOrder.RANDOM) else {
            val saved = preferences.getString("playMode", null)
            order = PlayOrder.entries.firstOrNull { it.name == saved } ?: PlayOrder.LOOP
        }
        // Show the player immediately, even if resolving the URL or starting the service fails.
        expanded = true
        select(start)
    }

    fun select(at: Int) {
        val song = queue.getOrNull(at) ?: return
        index = at
        loading = true
        error = ""
        position = 0
        duration = 0
        lyrics = emptyList()
        tags = AudioTags()
        readingLyrics = song.lrc != null
        playing = false
        try {
            val active = service
            if (active != null) active.load(song)
            else {
                val context = AppGraph.appContext
                context.startForegroundService(Intent(context, MusicService::class.java))
            }
        } catch (_: Exception) {
            loading = false
            readingLyrics = false
            error = "系统未能启动音乐服务，请回到前台重试"
        }
    }

    fun skip(step: Int, automatic: Boolean = false) {
        val next = order.next(index, queue.size, step, automatic)
        if (automatic && (timer == -1 || next == null)) {
            if (timer == -1) scheduleStop(0)
            pause()
        } else if (next != null) select(next)
    }

    fun remove(at: Int) {
        if (at !in queue.indices) return
        if (queue.size == 1) { close(); return }
        queue = queue.filterIndexed { i, _ -> i != at }
        when {
            at == index -> select(at.coerceAtMost(queue.lastIndex))
            at < index -> index--
        }
    }

    fun toggle() { if (playing) pause() else resume() }
    fun resume() {
        if (error.isNotBlank() || service == null) select(index) else service?.resumeTrack()
    }
    fun pause() { service?.pauseTrack() }
    fun seek(ms: Long) { service?.seekTrack(ms.coerceAtLeast(0)) }
    fun close() {
        expanded = false
        queue = emptyList()
        index = 0
        playing = false
        loading = false
        readingLyrics = false
        error = ""
        lyrics = emptyList()
        tags = AudioTags()
        position = 0
        duration = 0
        order = PlayOrder.LOOP
        scheduleStop(0)
        service?.finishPlayback()
    }
}

internal data class MusicPlaybackSelection(val songs: List<Song>, val index: Int)

/** A file click is independent of the scanned library; prefer the clicked row over stale siblings. */
internal fun musicPlaybackSelection(file: PanFile, siblings: List<PanFile>, folder: String): MusicPlaybackSelection? {
    // This function is called for a row the user can currently see and click. Some list responses
    // may still carry a stale TrashedAt/trashed marker; do not let that attached metadata hide the
    // selected, supported audio file. Normalize only this clicked row for playback selection.
    // Other rows retain their trash flags and MusicLibrary.songs continues to exclude them.
    if (file.isFolder || !MusicFormats.isAudio(file.name) || MusicFormats.isEncrypted(file.name)) return null
    val clicked = if (file.trashed || file.trashedAt > 0) file.copy(trashed = false, trashedAt = 0) else file
    val candidates = siblings.filter { it.parentId == file.parentId }
        .map { if (it.id == file.id) clicked else it }
        .let { if (it.any { sibling -> sibling.id == file.id }) it else it + clicked }
    val songs = MusicLibrary.songs(candidates, folder)
    val index = songs.indexOfFirst { it.id == file.id }
    return if (index >= 0) MusicPlaybackSelection(songs, index) else null
}
