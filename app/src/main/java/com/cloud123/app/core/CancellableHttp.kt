package com.cloud123.app.core

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response

/** execute/read 阻塞期间也能立即取消连接；所有返回路径都关闭响应体。 */
internal object CancellableHttp {
    suspend fun <T> use(call: Call, block: (Response, Job) -> T): T = withContext(Dispatchers.IO) {
        coroutineScope {
            val job = currentCoroutineContext()[Job]!!
            val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                job.ensureActive()
                call.execute().use { response ->
                    job.ensureActive()
                    block(response, job).also { job.ensureActive() }
                }
            } catch (error: Exception) {
                job.ensureActive()
                throw error
            } finally { watcher.cancel() }
        }
    }
}
