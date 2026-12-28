package com.cloud123.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

enum class UploadPhase(val label: String) {
    WAITING("排队中"), HASHING("校验中"), REQUESTING("准备上传"), UPLOADING("上传中"),
    MERGING("合并中"), CONFLICT("同名冲突"), PAUSED("已暂停"), DONE("已完成"), ERROR("上传失败"),
}
enum class UploadConflictPolicy(val label: String, val duplicate: Int) {
    ASK("询问", 0), KEEP_BOTH("保留两者", 1), OVERWRITE("覆盖", 2), SKIP("跳过", 0),
}

/** Queue entries are persisted for process-death recovery, so every source needs durable read access. */
internal fun <T> acquirePersistableReadSources(
    sources: List<T>,
    hasReadGrant: (T) -> Boolean,
    take: (T) -> Unit,
    release: (T) -> Unit,
    allowTransient: Boolean = false,
): Boolean {
    val acquiredHere = mutableListOf<T>()
    try {
        sources.distinct().forEach { source ->
            val wasGranted = hasReadGrant(source)
            take(source)
            if (!wasGranted) acquiredHere += source
        }
        return true
    } catch (error: Exception) {
        acquiredHere.asReversed().forEach { source -> runCatching { release(source) } }
        if (allowTransient) return false
        throw IllegalArgumentException("所选文件来源不支持持久读取授权，未创建上传任务；请从系统文件选择器重新选择", error)
    }
}

data class UploadTask(
    val id: Long,
    val name: String,
    val size: Long,
    val parentId: String,
    val phase: UploadPhase = UploadPhase.WAITING,
    val bytes: Long = 0,
    val speed: Long = 0,
    val error: String = "",
    val fileId: String = "",
) {
    val progress: Float get() = if (size <= 0) 0f else (bytes.toFloat() / size).coerceIn(0f, 1f)
    val active: Boolean get() = phase in setOf(UploadPhase.WAITING, UploadPhase.HASHING, UploadPhase.REQUESTING, UploadPhase.UPLOADING, UploadPhase.MERGING)
}

/** 有界并发 + 流式分片；会话与已确认分片落盘，恢复时重新申请预签名，不保存临时 URL。 */
class UploadRepository(
    context: Context,
    private val provider: com.cloud123.app.core.CloudProvider = com.cloud123.app.core.CloudProvider.CLOUD123,
) {
    private val context = context.applicationContext
    private val prefs = com.cloud123.app.core.AccountStorage.preferences(this.context, "cloud123_uploads")
    private val api by lazy { UploadApi(com.cloud123.app.AppGraph.api) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val slots = Semaphore(2)
    private val jobs = mutableMapOf<Long, Job>()
    private val taskLocks = mutableMapOf<Long, kotlinx.coroutines.sync.Mutex>()
    private val sources = mutableMapOf<Long, Source>()
    private var sequence = System.currentTimeMillis()
    private data class Source(
        val uri: Uri,
        var md5: String = "",
        var session: UploadSession? = null,
        var completedParts: Int = 0,
        var policy: UploadConflictPolicy = UploadConflictPolicy.ASK,
        var savedAt: Long = 0,
        val detectMotion: Boolean = false,
        val videoUri: Uri? = null,
        var imageBytes: Long = 0,
        var videoOffset: Long = 0,
        var videoBytes: Long = 0,
        var videoMd5: String = "",
        var videoName: String = "",
        val durablePermission: Boolean = true,

    )

    var tasks by mutableStateOf<List<UploadTask>>(emptyList())
        private set
    var completedRevision by mutableStateOf(0)
        private set

    var storageError by mutableStateOf("")
        private set
    init { restore() }

    fun requireCapacity(count: Int) {
        if (provider == com.cloud123.app.core.CloudProvider.BAIDU) {
            throw com.cloud123.app.core.ApiException("百度网盘第一版暂未接入上传，请先使用 123、光鸭或 PikPak 上传")
        }
        if (provider == com.cloud123.app.core.CloudProvider.PAN115) {
            throw com.cloud123.app.core.ApiException("115网盘第一版暂未接入上传，请先使用 123、光鸭或 PikPak 上传")
        }
        if (provider == com.cloud123.app.core.CloudProvider.QUARK) {
            throw com.cloud123.app.core.ApiException("夸克网盘第一版暂未接入上传，请先使用 123、光鸭或 PikPak 上传")
        }
        check(storageError.isBlank()) { storageError }
        require(count >= 0 && tasks.size <= 10_000 - count) { "上传任务最多10000个，请先清理已完成记录或分批上传" }
    }

    fun enqueue(
        uri: Uri,
        parentId: String,
        detectMotion: Boolean = false,
        allowEphemeralSource: Boolean = false,
    ): Long {
        requireCapacity(1)
        val durablePermission = if (uri.scheme == "file") {
            val file = java.io.File(uri.path ?: error("上传文件路径无效"))
            require(file.isFile && file.canRead()) { "无法读取所选文件，请重新选择" }
            true
        } else acquirePersistableReadSources(
            listOf(uri),
            hasReadGrant = { source -> context.contentResolver.persistedUriPermissions.any { it.uri == source && it.isReadPermission } },
            take = { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) },
            release = { context.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) },
            allowTransient = allowEphemeralSource,
        )
        val (name, size) = queryMeta(uri)
        val id = ++sequence
        val initialPolicy = com.cloud123.app.core.ProviderPrefs.uploadConflictPolicy(context, provider)
        sources[id] = Source(uri, policy = initialPolicy, detectMotion = detectMotion, durablePermission = durablePermission)
        tasks = tasks + UploadTask(id, name.ifBlank { "upload_$id" }, size, parentId)
        try { persist(required = true) } catch (error: Exception) {
            update(id) { it.copy(phase = UploadPhase.ERROR, error = error.message.orEmpty()) }; throw error
        }
        start(id)
        return id
    }

    /** 用户明确选择一张照片及其短视频；不靠同名猜测配对。 */
    fun enqueuePair(image: Uri, video: Uri, parentId: String): Result<Long> = runCatching {
        if (provider != com.cloud123.app.core.CloudProvider.CLOUD123) {
            throw com.cloud123.app.core.ApiException("${provider.displayName}暂不支持动态照片配对上传")
        }
        requireCapacity(1)
        require(image != video) { "图片和视频不能是同一个文件" }
        val (name, size) = queryMeta(image)
        val (videoName, videoSize) = queryMeta(video)
        require(name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "heic", "heif", "png")) { "请选择 JPEG、HEIF 或 PNG 图片" }
        require(videoName.substringAfterLast('.', "").lowercase() in setOf("mp4", "mov", "m4v")) { "请选择 MP4 或 MOV 短视频" }
        acquirePersistableReadSources(
            listOf(image, video),
            hasReadGrant = { source -> context.contentResolver.persistedUriPermissions.any { it.uri == source && it.isReadPermission } },
            take = { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) },
            release = { context.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) },
        )
        val id = ++sequence
        val initialPolicy = com.cloud123.app.core.ProviderPrefs.uploadConflictPolicy(context, provider)
        sources[id] = Source(image, policy = initialPolicy, videoUri = video, videoName = videoName)
        tasks = tasks + UploadTask(id, name, (size + videoSize).coerceAtLeast(0), parentId)
        try { persist(required = true) } catch (error: Exception) {
            update(id) { it.copy(phase = UploadPhase.ERROR, error = error.message.orEmpty()) }; throw error
        }
        start(id); id
    }

    private fun start(id: Long) {
        check(storageError.isBlank()) { storageError }
        if (jobs[id]?.isActive == true || tasks.firstOrNull { it.id == id }?.phase == UploadPhase.DONE) return
        update(id) { it.copy(phase = UploadPhase.WAITING, error = "", speed = 0) }
        val service = runCatching { ContextCompat.startForegroundService(context, Intent(context, UploadService::class.java)) }
        if (service.isFailure) {
            update(id) { it.copy(phase = UploadPhase.PAUSED, error = "无法启动后台上传，请保持应用在前台后重试") }
            persist(); return
        }
        val gate = taskLocks.getOrPut(id) { kotlinx.coroutines.sync.Mutex() }
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try { gate.withLock { slots.withPermit { runUpload(id) } } }
            finally {
                val current = coroutineContext[Job]
                if (jobs[id] === current) jobs.remove(id)
                if (jobs[id] == null) clearRuntimeState(id)
            }
        }
        jobs[id] = job
        job.start()
    }

    fun pause(id: Long) {
        jobs.remove(id)?.cancel()
        update(id) { it.copy(phase = UploadPhase.PAUSED, speed = 0) }
        persist()
    }
    fun pauseAll() { tasks.filter { it.active }.map { it.id }.forEach(::pause) }
    fun cancel(id: Long) {
        pause(id)
        update(id) { it.copy(phase = UploadPhase.ERROR, error = "已取消") }
        persist()
    }
    fun canRetry(id: Long): Boolean = id in sources

    fun retry(id: Long) {
        if (tasks.firstOrNull { it.id == id }?.active == true || id !in sources) return
        start(id)
    }
    fun resolveConflict(id: Long, policy: UploadConflictPolicy) {
        val source = sources[id] ?: return
        source.policy = policy
        source.session = null
        source.completedParts = 0
        if (policy == UploadConflictPolicy.SKIP) {
            update(id) { it.copy(phase = UploadPhase.ERROR, error = "已跳过同名文件") }
            persist()
        } else start(id)
    }
    fun remove(id: Long) {
        val running = jobs.remove(id)
        running?.cancel()
        sources.remove(id)
        // 活动任务在 finally 中清理；未运行任务立即清理，避免已移除ID的状态表常驻。
        tasks = tasks.filterNot { it.id == id }
        if (running == null) clearRuntimeState(id)
        persist()
    }
    /** 等旧请求完全退出再允许重登。保留来源、已确认分片和只查询合并结果的状态。 */
    internal suspend fun pauseForSessionEnd() {
        val running = scope.coroutineContext[Job]!!.children.toList()
        running.forEach { it.cancel() }
        jobs.clear()
        val changed = tasks.any { it.active }
        tasks = tasks.map { if (it.active) it.copy(phase = UploadPhase.PAUSED, speed = 0) else it }
        running.joinAll()
        if (changed) persist(required = true)
    }

    /** 登出丢弃任务及会话，不触碰 SAF 来源或云端已上传文件。 */
    suspend fun resetSession() {
        check(storageError.isBlank()) { storageError }
        val running = scope.coroutineContext[Job]!!.children.toList()
        running.forEach { it.cancel() }
        jobs.clear(); sources.clear(); tasks = emptyList()
        running.joinAll()
        taskLocks.clear(); lastSampleAt.clear(); lastSampleBytes.clear()
        check(prefs.edit().clear().commit()) { "上传会话清理失败" }
    }

    fun clearFinished() {
        tasks.filter { it.phase in setOf(UploadPhase.DONE, UploadPhase.ERROR) }.map { it.id }.forEach(::remove)
    }

    private suspend fun runUpload(id: Long) {
        val source = sources[id] ?: return
        var task = tasks.firstOrNull { it.id == id } ?: return
        try {
            if (provider == com.cloud123.app.core.CloudProvider.PAN115) {
                throw com.cloud123.app.core.ApiException("115网盘第一版暂未接入上传，请先使用 123 或光鸭上传")
            }
            if (provider == com.cloud123.app.core.CloudProvider.BAIDU) {
                throw com.cloud123.app.core.ApiException("百度网盘第一版暂未接入上传，请先使用 123 或光鸭上传")
            }
            if (provider == com.cloud123.app.core.CloudProvider.QUARK) {
                throw com.cloud123.app.core.ApiException("夸克网盘第一版暂未接入上传，请先使用 123 或光鸭上传")
            }
            if (provider == com.cloud123.app.core.CloudProvider.PIKPAK) {
                update(id) { it.copy(phase = UploadPhase.HASHING, bytes = 0) }
                val fileId = com.cloud123.app.AppGraph.pikpakUploads.upload(
                    context = context,
                    uri = source.uri,
                    name = task.name,
                    size = task.size,
                    parentId = task.parentId,
                ) { uploaded, total ->
                    val phase = if (uploaded >= total && total > 0) UploadPhase.MERGING else UploadPhase.UPLOADING
                    update(id) { it.copy(phase = phase, bytes = uploaded) }
                }
                done(id, fileId, task.size)
                return
            }
            if (provider == com.cloud123.app.core.CloudProvider.GUANGYA) {
                update(id) { it.copy(phase = UploadPhase.HASHING, bytes = 0) }
                val fileId = com.cloud123.app.AppGraph.guangyaUploads.upload(
                    context = context,
                    uri = source.uri,
                    name = task.name,
                    size = task.size,
                    parentId = task.parentId,
                ) { uploaded, total ->
                    val phase = if (uploaded >= total && total > 0) UploadPhase.MERGING else UploadPhase.UPLOADING
                    update(id) { it.copy(phase = phase, bytes = uploaded) }
                }
                done(id, fileId, task.size)
                return
            }
            val pending = source.session?.takeIf { UploadResumePlan.queryOnly(it.uploadFileStatus) }
            if (pending != null) {
                // 已发送合并的旧来源即使已变动或权限失效，也必须先核对云端原会话，不能重建上传。
                update(id) { it.copy(phase = UploadPhase.MERGING) }
                val result = api.complete(pending, pending.size > (pending.sliceSize.takeIf { it > 0 } ?: pending.size.coerceAtLeast(1)))
                coroutineContext.ensureActive()
                UploadResumePlan.verifyEtag(source.md5, result.etag)
                done(id, result.fileId, task.size)
                return
            }
            // 每次运行重新读取两部分摘要，避免暂停期间 SAF 来源改变后拼接旧会话。
            update(id) { it.copy(phase = UploadPhase.HASHING, bytes = 0) }
            withContext(Dispatchers.IO) { prepareSource(source) }
            update(id) { it.copy(size = source.imageBytes + source.videoBytes, phase = UploadPhase.REQUESTING) }
            task = tasks.firstOrNull { it.id == id } ?: return
            if (!UploadResumePlan.sessionValid(source.savedAt, System.currentTimeMillis())) {
                source.session = null; source.completedParts = 0
            }
            persist(required = true)
            suspend fun requestSession(): UploadSession = api.request(
                task.name, task.parentId, source.imageBytes, source.md5, duplicate = source.policy.duplicate,
                live = if (source.videoBytes > 0) LiveUploadInfo(source.videoName, source.videoBytes, source.videoMd5) else null,
            ).also { fresh ->
                require(fresh.reuse || fresh.fileId.isNotBlank() && fresh.bucket.isNotBlank() && fresh.key.isNotBlank()) { "上传请求未返回存储参数" }
                source.session = fresh; source.savedAt = System.currentTimeMillis(); source.completedParts = 0; persist(required = true)
            }
            var session = source.session ?: requestSession()
            var rebuilt = false
            while (true) {
                coroutineContext.ensureActive()
                if (session.reuse) {
                    check(session.fileId.isNotBlank()) { "秒传未返回文件 ID" }
                    done(id, session.fileId, task.size)
                    return
                }
                if (session.uploadFileStatus == 255) break
                try {
                    transferContent(id, source, session, source.uri, 0, source.imageBytes, 0)
                    session.live?.let { video ->
                        transferContent(id, source, video, source.videoUri ?: source.uri, source.videoOffset, source.videoBytes, source.imageBytes)
                    }
                    break
                } catch (expired: ExpiredUploadSession) {
                    if (rebuilt) throw expired.cause ?: expired
                    rebuilt = true; source.session = null; source.completedParts = 0; persist(required = true)
                    lastSampleAt.remove(id); lastSampleBytes.remove(id)
                    update(id) { it.copy(bytes = 0, speed = 0) }
                    session = requestSession()
                }
            }
            val multipart = source.imageBytes > (session.sliceSize.takeIf { it > 0 } ?: source.imageBytes.coerceAtLeast(1))
            update(id) { it.copy(phase = UploadPhase.MERGING) }
            val submitMerge = !UploadResumePlan.queryOnly(session.uploadFileStatus)
            if (submitMerge) {
                // 合并请求的响应可能丢失；先落盘查询态，之后无论暂停/断线都不重复complete。
                source.session = session.copy(uploadFileStatus = 255)
                persist(required = true)
            }
            val result = api.complete(session, multipart)
            coroutineContext.ensureActive()
            UploadResumePlan.verifyEtag(source.md5, result.etag)
            done(id, result.fileId, task.size)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            coroutineContext.ensureActive()
            if (error is com.cloud123.app.core.AuthExpiredException) {
                update(id) { it.copy(phase = UploadPhase.PAUSED, speed = 0, error = "登录已过期，请重新登录后继续") }
                persist()
                return
            }
            val conflict = error is ApiException && error.code == 5060
            if (conflict && source.policy == UploadConflictPolicy.SKIP) {
                update(id) { it.copy(phase = UploadPhase.ERROR, speed = 0, error = "已跳过同名文件") }
                persist()
                return
            }
            // 网络/合并暂时失败保留会话；7天TTL过期或文件改变才新建，重试先向服务器对账。
            update(id) { it.copy(phase = if (conflict) UploadPhase.CONFLICT else UploadPhase.ERROR, speed = 0, error = if (error is ApiException && error.code == 5061) "当前账号需要完成实名认证后才能上传" else error.message?.takeIf(String::isNotBlank) ?: "上传失败") }
            persist()
        }
    }

    private class ExpiredUploadSession(cause: Throwable) : Exception(cause)

    private suspend fun transferContent(id: Long, source: Source, session: UploadSession, uri: Uri, offset: Long, size: Long, baseline: Long) {
        val runJob = coroutineContext[Job]!!
        val slice = session.sliceSize.takeIf { it > 0 } ?: size.coerceAtLeast(1)
        val multipart = size > slice
        val total = if (size == 0L) 1 else ((size - 1) / slice + 1).also {
            require(it <= UploadPartWindow.MAX_PARTS) { "分片数量超过支持上限" }
        }.toInt()
        val confirmed = try {
            if (multipart) UploadResumePlan.validParts(size, slice, api.listParts(session)) else emptySet()
        } catch (error: ApiException) {
            if (UploadResumePlan.explicitlyExpired(error.message.orEmpty())) throw ExpiredUploadSession(error)
            throw error
        }
        update(id) { it.copy(phase = UploadPhase.UPLOADING) }
        val tracker = UploadProgressTracker(size, slice, confirmed)
        var acceptedRevision = 0L
        fun report(sample: UploadProgressTracker.Sample) {
            if (runJob.isActive && jobs[id] === runJob && sample.revision > acceptedRevision) {
                acceptedRevision = sample.revision
                update(id) { if (it.phase == UploadPhase.UPLOADING) it.copy(bytes = baseline + sample.bytes) else it }
            }
        }
        report(tracker.snapshot())
        for (window in UploadPartWindow.windows(total, confirmed)) {
            coroutineContext.ensureActive()
            val initialAuth = if (multipart) api.prepareParts(session, window.start, window.endExclusive) else api.prepareSingle(session)
            coroutineScope {
                var next = 0
                List(minOf(UploadPartWindow.CONCURRENCY, window.indices.size)) {
                    launch {
                        while (next < window.indices.size) {
                            val index = window.indices[next++]
                            val start = index.toLong() * slice
                            val length = minOf(slice, size - start).coerceAtLeast(0)
                            val partJob = coroutineContext[Job]!!
                            val attemptToken = java.util.concurrent.atomic.AtomicInteger(0)
                            for (attempt in 0..3) {
                                val token = attemptToken.incrementAndGet()
                                report(tracker.progress(index, 0))
                                try {
                                    val auth = if (attempt == 0) initialAuth else if (multipart) api.prepareParts(session, index + 1, index + 2) else api.prepareSingle(session)
                                    val url = auth.urls[(index + 1).toString()]
                                        ?: if (!multipart && auth.urls.size == 1) auth.urls.values.single() else error("缺少第 ${index + 1} 片上传地址")
                                    putPart(url, auth.headers, uri, offset + start, length, partJob) { transferred ->
                                        if (partJob.isActive && attemptToken.get() == token) {
                                            val sample = tracker.progress(index, transferred)
                                            scope.launch { if (partJob.isActive && attemptToken.get() == token) report(sample) }
                                        }
                                    }
                                    break
                                } catch (error: IOException) {
                                    coroutineContext.ensureActive()
                                    if (attempt == 3) throw error
                                    kotlinx.coroutines.delay(600L * (attempt + 1))
                                }
                            }
                            attemptToken.incrementAndGet()
                            val sample = tracker.complete(index)
                            source.completedParts = sample.completed
                            report(sample); persist(required = true)
                        }
                    }
                }.joinAll()
            }
        }
    }

    private suspend fun prepareSource(source: Source) {
        val preparationJob = coroutineContext[Job]!!
        val previous = Triple(source.md5, source.videoMd5, source.imageBytes to source.videoBytes)
        val (wholeMd5, wholeSize) = digest(source.uri)
        var imageSize = wholeSize
        var videoOffset = 0L
        var videoSize = 0L
        var imageMd5 = wholeMd5
        var videoMd5 = ""
        var videoName = source.videoName
        if (source.videoUri != null) {
            val video = digest(source.videoUri)
            videoMd5 = video.first; videoSize = video.second
            require(videoSize in 16..MotionPhoto.MAX_VIDEO) { "动态照片视频大小应在 16 字节至 256MiB 之间" }
            val header = openStream(source.videoUri).use { it.readHeader(32) }
            require(MotionPhoto.validVideoHeader(header, videoSize)) { "动态照片视频不是可识别的 MP4/MOV 内容" }
        } else if (source.detectMotion) {
            val header = openStream(source.uri).use { it.readHeader(MotionPhoto.HEADER_BYTES) }
            val parts = MotionPhoto.inspect(header, wholeSize)
            if (parts != null) {
                val tailHeader = openStream(source.uri).use { stream ->
                    UploadStreams.skipFully(stream, parts.videoOffset - 2) { preparationJob.ensureActive() }
                    stream.readHeader(34)
                }
                // 裁切点前必须是 JPEG EOI，无法解释的填充/附加块保留原文件，不猜测。
                if (tailHeader.size >= 18 && tailHeader[0] == 0xff.toByte() && tailHeader[1] == 0xd9.toByte() &&
                    MotionPhoto.validVideoHeader(tailHeader.copyOfRange(2, tailHeader.size), parts.videoBytes)) {
                    imageSize = parts.imageBytes; videoOffset = parts.videoOffset; videoSize = parts.videoBytes
                    imageMd5 = digest(source.uri, 0, imageSize).first
                    videoMd5 = digest(source.uri, videoOffset, videoSize).first
                    videoName = queryMeta(source.uri).first.substringBeforeLast('.', "moving_photo") + ".mp4"
                }
            }
        }
        require(imageSize >= 0 && imageSize <= Long.MAX_VALUE - videoSize) { "动态照片大小无效" }
        source.md5 = imageMd5; source.imageBytes = imageSize
        source.videoOffset = videoOffset; source.videoBytes = videoSize; source.videoMd5 = videoMd5; source.videoName = videoName
        if (previous != Triple(imageMd5, videoMd5, imageSize to videoSize)) {
            source.session = null; source.completedParts = 0
        }
        if (videoSize > 0 && source.session != null && !source.session!!.reuse && source.session!!.live == null) source.session = null
    }

    private fun done(id: Long, fileId: String, size: Long) {
        update(id) { it.copy(phase = UploadPhase.DONE, bytes = size, fileId = fileId, speed = 0) }
        sources.remove(id)
        completedRevision++
        persist()
    }

    private suspend fun putPart(url: String, headers: Map<String, String>, uri: Uri, offset: Long, length: Long, job: Job, progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val type = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value ?: "application/octet-stream"
        val body = object : RequestBody() {
            override fun contentType() = type.toMediaTypeOrNull()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                openStream(uri).use { input ->
                    UploadStreams.skipFully(input, offset) { job.ensureActive() }
                    UploadStreams.copyExactly(input, length, { job.ensureActive() }, progress) { bytes, count -> sink.write(bytes, 0, count) }
                }
            }
        }
        val builder = Request.Builder().url(url).put(body)
        headers.forEach { (key, value) ->
            if (!key.equals("Content-Length", true) && !key.equals("Content-Type", true)) builder.header(key, value)
        }
        val call = Http.client.newCall(builder.build())
        com.cloud123.app.core.CancellableHttp.use(call) { response, _ ->
            if (!response.isSuccessful) throw IOException("分片上传失败（HTTP ${response.code}）")
            if (response.header("ETag").isNullOrBlank()) throw IOException("分片上传未返回 ETag")
        }
    }

    private var lastSampleAt = mutableMapOf<Long, Long>()
    private var lastSampleBytes = mutableMapOf<Long, Long>()

    private fun clearRuntimeState(id: Long) {
        if (jobs[id] != null) return
        taskLocks.remove(id)
        lastSampleAt.remove(id)
        lastSampleBytes.remove(id)
    }
    private fun update(id: Long, block: (UploadTask) -> UploadTask) {
        val now = System.currentTimeMillis()
        tasks = tasks.map { task ->
            if (task.id != id) task else {
                val next = block(task)
                if (next.phase != UploadPhase.UPLOADING) {
                    lastSampleAt.remove(id)
                    lastSampleBytes.remove(id)
                    if (next.speed != 0L) next.copy(speed = 0) else next
                } else if (next.bytes < task.bytes || task.phase != UploadPhase.UPLOADING) {
                    lastSampleAt[id] = now
                    lastSampleBytes[id] = next.bytes
                    next.copy(speed = 0)
                } else if (next.bytes > task.bytes) {
                    val at = lastSampleAt[id]
                    val bytes = lastSampleBytes[id]
                    if (at == null || bytes == null || next.bytes < bytes) {
                        lastSampleAt[id] = now
                        lastSampleBytes[id] = next.bytes
                        next.copy(speed = 0)
                    } else {
                        val elapsed = now - at
                        if (elapsed >= MIN_SPEED_SAMPLE_WINDOW_MS) {
                            lastSampleAt[id] = now
                            lastSampleBytes[id] = next.bytes
                            val speed = (next.bytes - bytes).coerceAtLeast(0) * 1000L / elapsed
                            next.copy(speed = speed)
                        } else {
                            next
                        }
                    }
                } else next
            }
        }
    }

    private companion object {
        const val MIN_SPEED_SAMPLE_WINDOW_MS = 300L
    }

    private fun queryMeta(uri: Uri): Pair<String, Long> {
        if (uri.scheme == "file") {
            val file = java.io.File(uri.path ?: return "" to 0L)
            return if (file.isFile) file.name to file.length().coerceAtLeast(0) else "" to 0L
        }
        var name = ""; var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) { name = it.getString(0).orEmpty(); size = it.getLong(1).coerceAtLeast(0) }
            }
        }
        return name to size
    }
    private suspend fun digest(uri: Uri, offset: Long = 0, limit: Long? = null): Pair<String, Long> {
        val digest = MessageDigest.getInstance("MD5")
        val digestJob = coroutineContext[Job]!!
        var size = 0L
        openStream(uri).use { input ->
            UploadStreams.skipFully(input, offset) { digestJob.ensureActive() }
            val stream = if (limit == null) input else MotionPhoto.bounded(input, limit)
            val buffer = ByteArray(64 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read); size += read
            }
        }
        require(limit == null || size == limit) { "动态照片内容被截断，请重新选择" }
        return digest.digest().joinToString("") { "%02x".format(it) } to size
    }
    private fun InputStream.readHeader(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            if (n > 0) out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
    private fun openStream(uri: Uri): InputStream = if (uri.scheme == "file") {
        java.io.FileInputStream(java.io.File(uri.path ?: error("上传文件路径无效")))
    } else context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件，请重新选择")

    private fun sessionJson(session: UploadSession, child: Boolean = false): JSONObject = JSONObject()
        .put("reuse", session.reuse).put("fileId", session.fileId).put("bucket", session.bucket)
        .put("key", session.key).put("uploadId", session.uploadId).put("storageNode", session.storageNode)
        .put("sliceSize", session.sliceSize).put("size", session.size).put("uploadFileStatus", session.uploadFileStatus)
        .also { if (!child) session.live?.let { live -> it.put("live", sessionJson(live, true)) } }

    private fun sessionFromJson(s: JSONObject, child: Boolean = false): UploadSession = UploadSession(
        s.getBoolean("reuse"), s.getString("fileId"), s.getString("bucket"), s.getString("key"), s.getString("uploadId"),
        s.getString("storageNode"), s.getLong("sliceSize"), s.getLong("size"), s.optInt("uploadFileStatus", 0),
        if (child) null else s.optJSONObject("live")?.let { sessionFromJson(it, true) },
    )

    private fun persist(required: Boolean = false) {
        if (storageError.isNotBlank()) { if (required) error(storageError); return }
        val array = JSONArray()
        tasks.forEach { task ->
            val row = JSONObject().put("id", task.id).put("name", task.name).put("size", task.size).put("parentId", task.parentId)
                .put("phase", task.phase.name).put("bytes", task.bytes).put("error", task.error).put("fileId", task.fileId)
            sources[task.id]?.let { source ->
                row.put("uri", source.uri.toString()).put("md5", source.md5).put("parts", source.completedParts).put("policy", source.policy.name).put("savedAt", source.savedAt)
                row.put("motion", source.detectMotion).put("durablePermission", source.durablePermission)
                    .put("videoUri", source.videoUri?.toString().orEmpty())
                    .put("imageBytes", source.imageBytes).put("videoOffset", source.videoOffset).put("videoBytes", source.videoBytes)
                    .put("videoMd5", source.videoMd5).put("videoName", source.videoName)
                source.session?.let { row.put("session", sessionJson(it)) }
            }
            array.put(row)
        }
        val raw = array.toString()
        require(raw.toByteArray(Charsets.UTF_8).size <= 32*1024*1024) { "上传记录超过32MiB，已停止保存；请分批处理" }
        val saved = prefs.edit().putString("tasks", raw).commit()
        if (!saved) {
            tasks = tasks.map { it.copy(error = "上传记录保存失败，请检查设备存储；已提交的操作请先核对云端") }
            if (required) error("上传检查点保存失败，已停止任务；请先核对云端结果")
        }
    }
    private fun restore() {
        try {
            val rows = TransferQueueJson.rows(prefs.getString("tasks", "[]") ?: error("上传队列格式无效"))
            val restoredSources = mutableMapOf<Long, Source>()
            var restoredSequence = sequence
            val restoredTasks = rows.map { row ->
                val id = TransferQueueJson.long(row, "id")
                require(id > 0 && id < Long.MAX_VALUE) { "上传任务ID无效" }
                restoredSequence = maxOf(restoredSequence, id)
                val size = TransferQueueJson.long(row, "size")
                val parent = row.getString("parentId")
                require(size >= 0 && com.cloud123.app.core.validCloudFileId(parent, provider, rootAllowed = true)) { "上传任务大小或目录无效" }
                val phase = UploadPhase.valueOf(row.getString("phase"))
                if (row.has("uri")) {
                    val uri = row.getString("uri").also { require(it.isNotBlank()) { "上传来源为空" } }
                    val durablePermission = row.optBoolean("durablePermission", true)
                    val source = Source(
                        uri = Uri.parse(uri),
                        md5 = row.optString("md5"),
                        completedParts = row.optInt("parts"),
                        policy = UploadConflictPolicy.valueOf(row.optString("policy", UploadConflictPolicy.ASK.name)),
                        detectMotion = row.optBoolean("motion"),
                        videoUri = row.optString("videoUri").takeIf { it.isNotBlank() }?.let(Uri::parse),
                        durablePermission = durablePermission,
                    )
                    row.optJSONObject("session")?.let { source.session = sessionFromJson(it) }
                    source.savedAt = row.optLong("savedAt", 0)
                    source.imageBytes = row.optLong("imageBytes", 0); source.videoOffset = row.optLong("videoOffset", 0)
                    source.videoBytes = row.optLong("videoBytes", 0); source.videoMd5 = row.optString("videoMd5"); source.videoName = row.optString("videoName")
                    require(source.completedParts >= 0 && source.imageBytes >= 0 && source.videoOffset >= 0 && source.videoBytes >= 0) { "上传会话范围无效" }
                    if (durablePermission) restoredSources[id] = source
                } else require(phase in setOf(UploadPhase.DONE, UploadPhase.ERROR)) { "上传任务来源缺失" }
                val durableSourceMissing = row.has("uri") && !row.optBoolean("durablePermission", true)
                UploadTask(id, row.getString("name"), size, parent,
                    when {
                        durableSourceMissing -> UploadPhase.ERROR
                        phase in setOf(UploadPhase.DONE, UploadPhase.ERROR, UploadPhase.CONFLICT) -> phase
                        else -> UploadPhase.PAUSED
                    },
                    row.optLong("bytes").also { require(it >= 0) },
                    error = if (durableSourceMissing) "外部分享来源授权已过期，请重新选择文件" else row.optString("error"),
                    fileId = row.optString("fileId"))
            }
            sequence = restoredSequence; sources.putAll(restoredSources); tasks = restoredTasks
        } catch (error: Exception) {
            storageError = "上传记录读取失败，原记录已保留，未开启新上传：${error.message}"
        }
    }
}
