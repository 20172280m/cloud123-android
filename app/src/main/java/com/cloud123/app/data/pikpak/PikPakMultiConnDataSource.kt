package com.cloud123.app.data.pikpak

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.core.PlayerCacheLevel
import com.cloud123.app.model.PanFile
import io.github.nihildigit.pikpak.BufferBudget
import io.github.nihildigit.pikpak.ConsumerIntent
import io.github.nihildigit.pikpak.FileKind
import io.github.nihildigit.pikpak.PikPakFileCache
import io.github.nihildigit.pikpak.PikPakFileHandle
import io.github.nihildigit.pikpak.ReadEndReason
import io.github.nihildigit.pikpak.ReadTicket
import io.github.nihildigit.pikpak.ServiceIntent
import io.github.nihildigit.pikpak.TransferDemand
import io.github.nihildigit.pikpak.fileHandle
import io.github.nihildigit.pikpak.getFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.time.Duration.Companion.seconds

/** 抽象单次 Range 读取票据，便于纯 JVM 单元测试验证并发播放 DataSource 行为。 */
internal interface PikPakByteTicket {
    suspend fun readSome(buffer: ByteArray, offset: Int, length: Int): Int
    fun endRead(completed: Boolean)
}

/** 抽象可复用分块缓存的 PikPak 文件读取会话（底层由 pikpak-kotlin 多连接调度承担）。 */
internal interface PikPakByteRangeReader : Closeable {
    @Throws(IOException::class)
    fun ensureSize(): Long

    @Throws(IOException::class)
    fun openTicket(startOffset: Long, endExclusive: Long): PikPakByteTicket
}

/** 计算单次 Range 请求的剩余读取字节数；越界时返回 null 交由 DataSource 抛出标准越界异常。 */
internal fun resolvePikPakByteRange(start: Long, requestedLength: Long, totalSize: Long): Long? {
    if (start < 0L || totalSize < 0L) return null
    if (start > totalSize) return null
    return if (requestedLength == C.LENGTH_UNSET.toLong()) {
        totalSize - start
    } else {
        minOf(requestedLength.coerceAtLeast(0L), totalSize - start)
    }
}

/** 将 PlayerCacheLevel 映射为 SDK 内存预读预算（控制在 SDK 默认 64 MiB 内存上限内）。 */
internal fun pikpakReadAheadBytes(cacheLevel: PlayerCacheLevel): Long = when (cacheLevel) {
    PlayerCacheLevel.DISABLED -> 8L * 1024 * 1024
    PlayerCacheLevel.MB300 -> 16L * 1024 * 1024
    PlayerCacheLevel.MB500 -> 24L * 1024 * 1024
    PlayerCacheLevel.GB1 -> 32L * 1024 * 1024
    PlayerCacheLevel.GB2,
    PlayerCacheLevel.GB4,
    PlayerCacheLevel.GB6,
    PlayerCacheLevel.GB10,
    PlayerCacheLevel.GB20,
    -> 48L * 1024 * 1024
}

/**
 * 基于 MIT pikpak-kotlin SDK 的多连接并发播放会话：
 * - 单文件共享一个 [PikPakFileHandle] + [PikPakFileCache] + [TransferDemand]；
 * - 自动并发 Range 拉取 256 KiB 分块、绕开拥堵 CDN 节点、过期直链自动续签、失效 fileId 自动重建；
 * - Seek 时仅关闭当前 [ReadTicket]，保留已缓存分块与热连接池。
 */
internal class PikPakSdkPlaybackSession(
    private val auth: PikPakAuthRepository,
    private val fileId: String,
    private val fallbackSize: Long,
    private val cacheLevel: PlayerCacheLevel,
) : PikPakByteRangeReader {

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var closed = false
    @Volatile private var fileSize: Long = -1L
    private var handle: PikPakFileHandle? = null
    private var fileCache: PikPakFileCache? = null
    private var demand: TransferDemand? = null

    private data class ReadyState(
        val cache: PikPakFileCache,
        val demand: TransferDemand,
        val size: Long,
    )

    private fun ensureReady(): ReadyState {
        synchronized(lock) {
            if (closed) throw IOException("PikPak 播放会话已关闭")
            val existingCache = fileCache
            val existingDemand = demand
            if (existingCache != null && existingDemand != null && fileSize > 0L) {
                return ReadyState(existingCache, existingDemand, fileSize)
            }
            return try {
                runBlocking {
                    val client = auth.client()
                    val detail = client.getFile(fileId)
                    if (detail.kind == FileKind.FOLDER) {
                        throw IOException("无法播放文件夹")
                    }
                    val resolvedSize = detail.sizeBytes.takeIf { it > 0L } ?: fallbackSize
                    if (resolvedSize <= 0L) {
                        throw IOException("PikPak 文件大小无效，无法开启多连接播放")
                    }
                    val newHandle = client.fileHandle(detail)
                    val newCache = try {
                        newHandle.openCache(coroutineContext = ioScope.coroutineContext)
                    } catch (error: Throwable) {
                        runCatching { newHandle.close() }
                        throw error
                    }
                    val readAhead = pikpakReadAheadBytes(cacheLevel)
                    val newDemand = TransferDemand(
                        ConsumerIntent(
                            epoch = 1L,
                            service = ServiceIntent.PLAYING,
                            bufferBudget = BufferBudget(
                                targetBuffer = cacheLevel.readaheadSeconds.coerceAtLeast(10).seconds,
                                maxReadAheadBytes = readAhead,
                                waitingReadAheadBytes = minOf(readAhead, 8L * 1024 * 1024),
                            ),
                        ),
                    )
                    handle = newHandle
                    fileCache = newCache
                    demand = newDemand
                    fileSize = resolvedSize
                    ReadyState(newCache, newDemand, resolvedSize)
                }
            } catch (cancel: CancellationException) {
                throw InterruptedIOException("PikPak 多连接播放初始化被取消").apply { initCause(cancel) }
            } catch (io: IOException) {
                throw io
            } catch (error: Throwable) {
                throw IOException(PikPakMappers.friendlyError(error), error)
            }
        }
    }

    override fun ensureSize(): Long = ensureReady().size

    override fun openTicket(startOffset: Long, endExclusive: Long): PikPakByteTicket {
        val ready = ensureReady()
        val sdkTicket: ReadTicket = try {
            ready.cache.beginRead(
                owner = ready.demand,
                startOffset = startOffset,
                endExclusive = endExclusive,
            )
        } catch (error: Throwable) {
            throw IOException(PikPakMappers.friendlyError(error), error)
        }
        return object : PikPakByteTicket {
            override suspend fun readSome(buffer: ByteArray, offset: Int, length: Int): Int =
                sdkTicket.readSome(buffer, offset, length)

            override fun endRead(completed: Boolean) {
                runCatching {
                    sdkTicket.endRead(
                        if (completed) ReadEndReason.RangeCompleted else ReadEndReason.ConsumerClosed,
                    )
                }
            }
        }
    }

    override fun close() {
        val cacheToClose: PikPakFileCache?
        val demandToClose: TransferDemand?
        val handleToClose: PikPakFileHandle?
        synchronized(lock) {
            if (closed) return
            closed = true
            cacheToClose = fileCache
            demandToClose = demand
            handleToClose = handle
            fileCache = null
            demand = null
            handle = null
        }
        runCatching { cacheToClose?.close() }
        runCatching { demandToClose?.close() }
        runCatching { handleToClose?.close() }
        ioScope.cancel()
    }
}

/** 绑定到单次 ExoPlayer 播放周期的 PikPak 多连接会话句柄（负责 uri 与生命周期收口）。 */
class PikPakPlaybackSessionHandle internal constructor(
    val uri: String,
    internal val session: PikPakByteRangeReader,
) : Closeable {
    override fun close() {
        session.close()
    }

    companion object {
        fun create(
            auth: PikPakAuthRepository,
            file: PanFile,
            cacheLevel: PlayerCacheLevel,
        ): PikPakPlaybackSessionHandle? {
            if (file.isFolder || file.id.isBlank() || file.size <= 0L) return null
            if (auth.currentTokenOrNull().isNullOrBlank()) return null
            val uri = PikPakConfig.streamUri(file.id, file.name)
            return PikPakPlaybackSessionHandle(
                uri = uri,
                session = PikPakSdkPlaybackSession(
                    auth = auth,
                    fileId = file.id,
                    fallbackSize = file.size,
                    cacheLevel = cacheLevel,
                ),
            )
        }
    }
}

/**
 * ExoPlayer (Media3) 多连接并发 DataSource：
 * - `pikpak-stream://` 走 PikPak 多连接分块缓存；
 * - 其余协议（http/https 外挂字幕、content/file 本地字幕等）原样委托给 [fallbackFactory]。
 */
@UnstableApi
internal class PikPakMultiConnDataSource(
    private val session: PikPakByteRangeReader,
    private val fallbackFactory: DataSource.Factory,
    transferListener: TransferListener? = null,
) : BaseDataSource(/* isNetwork = */ true) {

    init {
        if (transferListener != null) {
            addTransferListener(transferListener)
        }
    }

    @Volatile private var activeTicket: PikPakByteTicket? = null
    private var delegate: DataSource? = null
    private var activeUri: android.net.Uri? = null
    private var bytesRemaining: Long = 0L
    private var openedStream = false

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        if (!PikPakConfig.isStreamUri(uri.toString())) {
            val next = fallbackFactory.createDataSource()
            delegate = next
            return next.open(dataSpec)
        }
        activeUri = uri
        val totalSize = try {
            session.ensureSize()
        } catch (io: IOException) {
            throw io
        } catch (error: Throwable) {
            throw IOException(PikPakMappers.friendlyError(error), error)
        }
        val start = dataSpec.position
        if (start < 0L) {
            throw IOException("无效的播放偏移：$start")
        }
        val remaining = resolvePikPakByteRange(start, dataSpec.length, totalSize)
            ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        bytesRemaining = remaining
        transferInitializing(dataSpec)
        if (remaining > 0L) {
            activeTicket = session.openTicket(start, start + remaining)
        }
        openedStream = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        delegate?.let { return it.read(buffer, offset, length) }
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val ticket = activeTicket ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = try {
            runBlocking { ticket.readSome(buffer, offset, toRead) }
        } catch (cancel: CancellationException) {
            throw InterruptedIOException("PikPak 播放读取已中断").apply { initCause(cancel) }
        } catch (io: IOException) {
            throw io
        } catch (error: Throwable) {
            throw IOException(PikPakMappers.friendlyError(error), error)
        }
        if (read <= 0) return C.RESULT_END_OF_INPUT
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): android.net.Uri? = delegate?.uri ?: activeUri

    override fun close() {
        val existingDelegate = delegate
        if (existingDelegate != null) {
            delegate = null
            existingDelegate.close()
            return
        }
        val ticket = activeTicket
        activeTicket = null
        val completed = bytesRemaining == 0L
        bytesRemaining = 0L
        ticket?.endRead(completed)
        activeUri = null
        if (openedStream) {
            openedStream = false
            transferEnded()
        }
    }
}

@UnstableApi
internal class PikPakMultiConnDataSourceFactory(
    private val session: PikPakByteRangeReader,
    private val fallbackFactory: DataSource.Factory,
    private val transferListener: TransferListener? = null,
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        PikPakMultiConnDataSource(
            session = session,
            fallbackFactory = fallbackFactory,
            transferListener = transferListener,
        )
}
