package com.cloud123.app.data

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.MagnetFolder
import com.cloud123.app.core.MagnetMode
import com.cloud123.app.core.MagnetPlan
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock

internal data class MagnetTicket(
    val taskId: String = "",
    val fileId: String = "",
    val task: OfflineTask? = null,
    val verifiedRoot: PanFile? = null,
)

internal data class MagnetVideo(
    val provider: CloudProvider,
    val namespace: String,
    val file: PanFile,
    val source: MediaSource,
)

/** Each attempt owns its provider, account, folder and task. No global drive switch. */
internal interface MagnetDrive {
    val provider: CloudProvider
    val folder: MagnetFolder
    fun checkAccount()
    suspend fun tasks(taskId: String): List<OfflineTask>
    suspend fun submit(magnet: String): MagnetTicket
    suspend fun info(id: String): PanFile?
    suspend fun children(parentId: String): List<PanFile>
    suspend fun resolve(file: PanFile, siblings: List<PanFile>): MediaSource
}

internal class MagnetPlayback(
    private val driveFor: (CloudProvider) -> MagnetDrive,
    private val pollMillis: Long = 1200,
    private val replays: MagnetReplayStore = MagnetReplayStore(),
) {
    /** Only the consumer can open a player. A rejected startup leaves other candidates available. */
    suspend fun run(
        plan: MagnetPlan,
        magnet: String,
        report: (CloudProvider, String) -> Unit,
        play: suspend (MagnetVideo) -> Boolean,
    ): Boolean = coroutineScope {
        val hash = magnet.substringAfter('?', "").split('&').firstNotNullOfOrNull { field ->
            if (field.startsWith("xt=urn:btih:", true)) ResourceLinkTools.extractInfoHash(field)
                ?.takeIf { it.length == field.substringAfterLast(':').length } else null
        }
        require(magnet.startsWith("magnet:?", true) && hash != null && OfflineBatchRules.validUrl(magnet)) {
            "未获取到有效的磁力链接"
        }
        val providers = plan.providers.distinct().filter { it in MagnetPlan.supported }
        require(plan.mode != MagnetMode.MANUAL && providers.isNotEmpty()) { "请先选择播放网盘" }
        // 已验证的云端文件优先，避免另一个网盘在已能直接起播时仍创建离线任务。
        val targets = providers.associateWith { provider -> runCatching { driveFor(provider) } }
        val (known, remaining) = providers.partition { provider ->
            val drive = targets.getValue(provider).getOrNull()
            drive != null && replays.root(MagnetReplayStore.key(drive, hash)) != null
        }
        val results = Channel<MagnetVideo?>(providers.size)
        val playing = CompletableDeferred<Unit>()
        fun start(provider: CloudProvider) = launch {
            val status: (String) -> Unit = { report(provider, it) }
            val result = try {
                withTimeoutOrNull(plan.waitSeconds * 1000L) {
                    val drive = targets.getValue(provider).getOrThrow()
                    val key = MagnetReplayStore.key(drive, hash)
                    val ticket = replays.gate(key).withLock {
                        drive.submitOrReuse(magnet, hash, key, status)
                    }
                    // Allow parallel submissions to finish. A successful player only stops polling.
                    val polling = currentCoroutineContext().job
                    val stop = playing.invokeOnCompletion { polling.cancel() }
                    try {
                        drive.prepare(ticket, hash, key, status)
                    } finally {
                        stop.dispose()
                    }
                }.also { if (it == null) status("等待超时，可在离线列表查看") }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (playing.isCompleted) return@launch
                status(e.message?.take(80) ?: "网盘暂不可用")
                null
            }
            results.send(result)
        }
        val parallel = plan.mode == MagnetMode.PARALLEL
        for (group in listOf(known, remaining)) {
            if (parallel) group.forEach { start(it) }
            for (provider in group) {
                currentCoroutineContext().ensureActive()
                if (!parallel) start(provider)
                val video = results.receive() ?: continue
                currentCoroutineContext().ensureActive()
                if (play(video)) {
                    playing.complete(Unit)
                    return@coroutineScope true
                }
                report(video.provider, "起播失败")
            }
        }
        false
    }

    private suspend fun MagnetDrive.submitOrReuse(
        magnet: String, hash: String, key: String, status: (String) -> Unit,
    ): MagnetTicket {
        checkAccount()
        val previous = replays.root(key)
        if (previous != null) {
            status("检查已保存的文件")
            // 查询异常不能当成文件已不存在，避免断网或超时时消耗额度。
            val root = info(previous) ?: children(folder.id).singleOrNull { it.id == previous }
            checkAccount()
            if (root != null && root.live() && root.id == previous && root.parentId.ifBlank { "0" } == folder.id) {
                return MagnetTicket(fileId = previous, verifiedRoot = root)
            }
            replays.save(key, null)
        }
        replays.pending(key)?.let { return it }
        status("检查已有任务 · " + folder.name)
        val existing = try {
            val list = withTimeoutOrNull(2500) { tasks("") }
            if (list == null && provider == CloudProvider.GUANGYA) error("检查已有任务超时，请重试")
            list?.firstOrNull { task ->
                task.status != 1 && task.matches(hash, "", folder.id) &&
                    (previous == null || !task.success || task.fileId.isNotBlank() && task.fileId != previous)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (provider == CloudProvider.GUANGYA) throw error
            null
        }
        currentCoroutineContext().ensureActive()
        checkAccount()
        val ticket = if (existing != null) MagnetTicket(existing.id, task = existing) else {
            status("正在提交 · " + folder.name)
            submit(magnet)
        }
        replays.track(key, ticket)
        return ticket
    }

    private suspend fun MagnetDrive.prepare(
        ticket: MagnetTicket, hash: String, key: String, status: (String) -> Unit,
    ): MagnetVideo {
        var task = ticket.task
        var id = ticket.taskId.ifBlank { task?.id.orEmpty() }
        var first = true
        var emptyChecks = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            checkAccount()
            val current = task
            if (current?.status == 1) {
                replays.clearPending(key)
                error(current.failReason.ifBlank { "离线失败" })
            }
            if (ticket.fileId.isNotBlank() || current?.success == true) {
                status("正在定位视频")
                val fileId = ticket.fileId.ifBlank { current?.fileId.orEmpty() }
                val root = if (fileId.isNotBlank() && fileId != "0") {
                    check(fileId != folder.id) { "未返回独立的资源文件" }
                    ticket.verifiedRoot ?: info(fileId)?.takeIf { it.id == fileId }
                } else {
                    current?.let { taskFile(it, children(folder.id)) }
                }
                if (root != null && root.live()) {
                    check(root.parentId.ifBlank { "0" } == folder.id) { "文件不在指定目录" }
                    val located = locateVideo(root)
                    if (located == null && emptyChecks++ < 2) {
                        status("等待目录同步")
                        delay(pollMillis)
                        continue
                    }
                    val (video, siblings) = located ?: error("未找到可播放的视频")
                    checkAccount()
                    replays.save(key, root.id)
                    checkAccount()
                    status("获取播放地址")
                    val source = resolve(video, siblings)
                    check(source.allUrls().isNotEmpty()) { "暂无播放地址" }
                    checkAccount()
                    status("已就绪")
                    return MagnetVideo(provider, folder.namespace, video, source)
                }
                status("离线完成，等待文件出现")
            } else {
                status(if (current == null) "等待任务确认" else "${OfflineTaskActions.statusLabel(current)} · ${current.progress}%")
            }
            if (!first || current != null || ticket.fileId.isNotBlank()) delay(pollMillis)
            first = false
            if (ticket.fileId.isBlank() && current?.success != true) {
                val found = tasks(id).firstOrNull { it.matches(hash, id, folder.id) }
                if (found != null) {
                    id = found.id
                    task = found
                    replays.track(key, MagnetTicket(id, task = found))
                }
            }
        }
    }

    // A single-file torrent must never add unrelated videos in the destination to autoplay.
    private suspend fun MagnetDrive.locateVideo(root: PanFile): Pair<PanFile, List<PanFile>>? {
        if (!root.isFolder) {
            check(root.isVideo()) { "离线文件不是视频" }
            return root to listOf(root)
        }
        val queue = ArrayDeque<PanFile>()
        queue.add(root)
        val visited = mutableSetOf<String>()
        var best: Pair<PanFile, List<PanFile>>? = null
        while (queue.isNotEmpty() && visited.size < 16) {
            val dir = queue.removeFirst()
            if (!visited.add(dir.id)) continue
            checkAccount()
            val files = children(dir.id).filter { it.live() && it.parentId == dir.id }
            queue.addAll(files.filter { it.isFolder })
            val video = files.filter { it.isVideo() }.maxByOrNull { it.size } ?: continue
            if (video.size > (best?.first?.size ?: -1L)) best = video to files
        }
        return best
    }

    private fun PanFile.live() = !trashed && trashedAt == 0L && id.isNotBlank() && id != "0"
    private fun PanFile.isVideo() = !isFolder && fileCategoryOf(name) == FileCategory.VIDEO

    private fun taskFile(task: OfflineTask, files: List<PanFile>): PanFile? = files.singleOrNull {
        it.live() && it.name == task.name && task.name.isNotBlank() &&
            (it.isFolder || (task.size > 0 && it.size == task.size))
    }

    private fun OfflineTask.matches(hash: String, taskId: String, parent: String): Boolean {
        if (taskId.isNotBlank()) return id == taskId && (infoHash.isBlank() || infoHash.equals(hash, true))
        return infoHash.equals(hash, true) && parentFileId.ifBlank { "0" } == parent
    }
}
