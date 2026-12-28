package com.cloud123.app.data.music

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.model.FilePage
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/** 可注入只读分页，测试无需账号、Android 或真实网络。 */
internal class MusicScanner(
    private val listPage: suspend (String, Int) -> FilePage,
    private val checkSession: () -> Unit = {},
    private val limits: Limits = Limits(),
    private val retryDelay: suspend () -> Unit = { delay(300) },
) {
    data class Limits(
        val tracks: Int = 20_000,
        val folders: Int = 2_000,
        val pagesPerFolder: Int = 1_000,
        val entriesPerFolder: Int = 100_000,
        val totalPages: Int = 5_000,
        val parallelism: Int = 3,
    ) {
        init {
            require(tracks > 0 && folders > 0 && pagesPerFolder in 1..1000 &&
                entriesPerFolder > 0 && totalPages > 0 && parallelism in 1..8)
        }
    }

    private data class Folder(
        val items: List<PanFile>,
        val files: Int,
        val encrypted: Int,
        val limited: Boolean,
        val failed: Boolean,
    )

    suspend fun scan(
        id: String,
        name: String,
        progress: (Int, Int) -> Unit = { _, _ -> },
        onUpdate: (MusicLibrary.Scan) -> Unit = {},
    ): MusicLibrary.Scan = coroutineScope {
        require(id.toLongOrNull()?.takeIf { it >= 0 }?.toString() == id) { "音乐目录无效，请重新选择" }
        checkSession()
        val queue = ArrayDeque<Pair<String, String>>()
        val visited = mutableSetOf(id)
        val skipped = mutableSetOf<String>()
        val tracks = linkedMapOf<String, Song>()
        var folders = 0
        var failures = 0
        var files = 0
        var encrypted = 0
        var truncated = false
        // 各目录并行请求，但全局请求预算只在这个锁内递减。
        val budgetLock = Any()
        var pagesLeft = limits.totalPages
        fun takePage(): Boolean = synchronized(budgetLock) {
            if (pagesLeft == 0) false else { pagesLeft--; true }
        }
        fun snapshot() = MusicLibrary.Scan(
            tracks.values.toList(), folders, truncated, failures, files, encrypted, skipped.size,
        )
        var lastUpdate = System.nanoTime()
        var publishedTracks = 0
        queue.add(id to name)
        // 按目录顺序合并；网络完成顺序不会打乱播放队列。
        while (queue.isNotEmpty() && tracks.size < limits.tracks) {
            currentCoroutineContext().ensureActive()
            checkSession()
            val batch = List(minOf(limits.parallelism, queue.size)) { queue.removeFirst() }
            val contents = batch.map { (folderId, _) ->
                async(Dispatchers.IO) { folder(folderId, folderId == id, ::takePage) }
            }.awaitAll()
            // 目录聚合和歌词匹配随曲库增长，放到后台；只在调用方线程发布节流后的快照。
            val partial = withContext(Dispatchers.Default) {
                for ((index, page) in contents.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    checkSession()
                    folders++
                    files += page.files
                    encrypted += page.encrypted
                    if (page.failed) failures++
                    if (page.limited) truncated = true
                    for (child in page.items) {
                        if (!child.isFolder) continue
                        // 备份目录同样可能存放音乐，不能按 isSystem 一概跳过。保险箱仍需单独授权。
                        if (child.name == "保险箱" || child.isSystem && child.name != "我的123备份") {
                            skipped += child.id
                            continue
                        }
                        if (child.id in visited) continue
                        if (visited.size >= limits.folders) truncated = true
                        else { visited += child.id; queue.add(child.id to child.name) }
                    }
                    for (song in MusicLibrary.songs(page.items, batch[index].second)) {
                        if (song.id in tracks) continue
                        if (tracks.size >= limits.tracks) { truncated = true; break }
                        tracks[song.id] = song
                    }
                }
                val now = System.nanoTime()
                val publish = (publishedTracks == 0 && tracks.isNotEmpty()) || now - lastUpdate >= 500_000_000L
                if (publish && queue.isNotEmpty() && tracks.size < limits.tracks) {
                    lastUpdate = now
                    snapshot()
                } else null
            }
            if (partial != null) {
                checkSession()
                progress(folders, tracks.size)
                if (tracks.size != publishedTracks) {
                    publishedTracks = tracks.size
                    onUpdate(partial)
                }
            }
        }
        checkSession()
        truncated = truncated || queue.isNotEmpty()
        val result = withContext(Dispatchers.Default) { snapshot() }
        checkSession()
        progress(folders, tracks.size)
        onUpdate(result)
        result
    }

    /**
     * 保留前面已经成功读取的页；后续失败仅标记当前目录不完整，不再把已找到的歌曲清空。
     * 只保留音频、歌词和文件夹，非音乐文件不占据大目录扫描的结果内存。
     */
    private suspend fun folder(id: String, root: Boolean, takePage: () -> Boolean): Folder {
        val items = mutableListOf<PanFile>()
        val seen = mutableSetOf<String>()
        var page = 1
        var pages = 0
        var entries = 0
        var files = 0
        var encrypted = 0
        var failed = false
        fun result(limited: Boolean = false) = Folder(items, files, encrypted, limited, failed)
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                checkSession()
                if (pages >= limits.pagesPerFolder || !takePage()) return result(limited = true)
                val batch = read(id, page)
                pages++
                var fresh = 0
                for (file in batch.files) {
                    currentCoroutineContext().ensureActive()
                    if (entries >= limits.entriesPerFolder) return result(limited = true)
                    entries++
                    if (file.id.toLongOrNull()?.takeIf { it > 0 }?.toString() != file.id) { failed = true; continue }
                    if (!seen.add(file.id)) { failed = true; continue }
                    fresh++
                    // 不跟随跨层结果，防止扫描到所选目录以外的文件。
                    if (file.parentId != id) { failed = true; continue }
                    if (file.trashed || file.trashedAt > 0) continue
                    if (file.isFolder) items += file
                    else {
                        files++
                        if (MusicFormats.isEncrypted(file.name)) encrypted++
                        if (MusicFormats.isAudio(file.name) || file.name.trim().endsWith(".lrc", true)) items += file
                    }
                }
                if (batch.files.isNotEmpty() && fresh == 0) { failed = true; return result() }
                if (!batch.hasMore) return result()
                // 防止服务端返回空续页、倒退游标，或者反复返回同一页。
                if (batch.files.isEmpty() || batch.nextPage <= page || batch.nextPage > 1000) {
                    failed = true
                    return result()
                }
                if (entries >= limits.entriesPerFolder) return result(limited = true)
                page = batch.nextPage
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (failure: Exception) {
            checkSession()
            if (root && pages == 0) throw failure
            failed = true
            return result()
        }
    }

    private suspend fun read(id: String, page: Int): FilePage {
        checkSession()
        return try {
            listPage(id, page)
        } catch (network: IOException) {
            // 仅安全的只读请求重试一次；权限、分页和登录错误不重试。
            currentCoroutineContext().ensureActive()
            checkSession()
            retryDelay()
            listPage(id, page)
        }.also {
            currentCoroutineContext().ensureActive()
            checkSession()
        }
    }
}

/** 不把服务端原始报错（可能含 URL 或会话信息）直接显示在音乐页。 */
internal fun musicScanErrorMessage(failure: Exception): String = when (failure) {
    is AuthExpiredException -> "登录已过期，请重新登录后扫描"
    is IOException -> "网络连接失败，请检查网络后重新扫描"
    is ApiException -> when (failure.code) {
        401, 20101 -> "登录已过期，请重新登录后扫描"
        403 -> "没有读取此目录的权限，请重新选择目录"
        429 -> "云盘请求过于频繁，请稍后重新扫描"
        else -> "云盘目录读取失败，请重试或重新选择目录"
    }
    is IllegalArgumentException -> "音乐目录无效，请重新选择目录"
    else -> "读取音乐目录失败，请重试或重新选择目录"
}
