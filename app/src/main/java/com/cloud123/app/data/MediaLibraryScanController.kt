package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.core.OrganizePrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 媒体库扫描提升到应用级：切页签、进后台都不再跟着 MediaLibraryScreen 的
 * rememberCoroutineScope 一起取消。界面只订阅状态，重进媒体库时能接着看进度。
 *
 * 扫描本身仍是前台级协程（进程存活期间持续），不申请常驻通知权限；
 * 大数据量按批落盘，进程被系统回收后已扫出的海报仍然保留。
 */
class MediaLibraryScanController(
    private val context: Context,
    private val scanner: MediaLibraryScanner,
    private val store: MediaLibraryStore,
) {
    data class State(
        val scanning: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val current: String = "",
        val error: String = "",
        val finishedAt: Long = 0,
        val cancelled: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    fun start(force: Boolean = false) {
        // A canceled job is not necessarily finished running its finally block yet.
        if (job?.isCompleted == false) return
        val config = OrganizePrefs.load(context)
        if (!config.ready) {
            _state.value = State(error = "先在整理设置里选择媒体库目录并填写 TMDB Key")
            return
        }
        val snapshot = try { store.snapshot() } catch (error: Exception) {
            _state.value = State(error = "原媒体库读取失败，未开始扫描：${error.message}", finishedAt = System.currentTimeMillis())
            return
        }
        val baseline = snapshot.second
        var expectedRevision = snapshot.first
        _state.value = State(scanning = true)
        fun ensureRootStillSelected() {
            check(OrganizePrefs.load(context).rootId == config.rootId) {
                "媒体库目录已更换，本次扫描结果已丢弃"
            }
        }
        var ownedJob: Job? = null
        val work = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val result = scanner.scan(
                    apiKey = config.apiKey,
                    rootId = config.rootId,
                    rootName = config.rootName,
                    existing = baseline,
                    force = force,
                    onProgress = { progress ->
                        _state.value = _state.value.copy(
                            scanning = true,
                            done = progress.done,
                            total = progress.total,
                            current = progress.current,
                            error = "",
                        )
                    },
                    onPartial = { partial ->
                        ensureRootStillSelected()
                        // 每次增量落盘都与扫描开始前的旧条目合并，避免扫到一半退出时
                        // 还没轮到的旧海报被整库覆盖掉。
                        val keys = partial.map { it.key }.toSet()
                        expectedRevision = store.saveIfUnchanged(baseline.filterNot { it.key in keys } + partial, expectedRevision)
                    },
                )
                ensureRootStillSelected()
                expectedRevision = store.saveIfUnchanged(result, expectedRevision)
                store.markAutoScanAttempted()
                _state.value = State(
                    scanning = false,
                    done = result.size,
                    total = result.size,
                    finishedAt = System.currentTimeMillis(),
                )
            } catch (e: CancellationException) {
                _state.value = _state.value.copy(
                    scanning = false,
                    cancelled = true,
                    finishedAt = _state.value.finishedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                )
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    scanning = false,
                    error = e.message ?: "扫描失败",
                    finishedAt = System.currentTimeMillis(),
                )
            } finally {
                if (job === ownedJob) job = null
            }
        }
        ownedJob = work
        job = work
        work.start()
    }

    suspend fun stopAndJoin() {
        val running = job
        running?.cancel(); running?.join()
        if (job === running) job = null
        // start() may have installed a new job while join resumed on another dispatcher.
        if (job == null) _state.value = State()
    }

    fun cancel() {
        job?.cancel()
        if (_state.value.scanning) {
            _state.value = _state.value.copy(
                scanning = false,
                cancelled = true,
                finishedAt = System.currentTimeMillis(),
            )
        }
    }
}
