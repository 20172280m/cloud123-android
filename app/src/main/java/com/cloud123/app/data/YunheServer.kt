package com.cloud123.app.data

import android.content.Context
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// Device-wide, independent of the selected cloud account. Only the base address is stored.
internal class ServerPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("yunhe_server", Context.MODE_PRIVATE)
    var address: String
        get() = prefs.getString("address", null).orEmpty()
        set(value) { prefs.edit().putString("address", value.ifBlank { null }).apply() }
}

internal fun serverAddress(input: String): String {
    val value = input.trim()
    val url = (if ("://" in value) value else "http://$value").toHttpUrlOrNull()
    require(url != null && url.username.isEmpty() && url.password.isEmpty() &&
        url.query == null && url.fragment == null && value.none { it.isWhitespace() }) {
        "请填写服务器地址和端口，不含账号、密码或查询参数"
    }
    return url.toString().trimEnd('/')
}

internal data class ServerHealth(val version: String, val nasMounted: Boolean)
internal data class ServerFile(val path: String, val name: String, val folder: Boolean, val size: Long)
internal data class ServerTask(
    val id: String, val title: String, val status: String, val progress: Int,
    val speed: Long, val message: String, val links: List<String>, val createdAt: Long,
) {
    val action get() = when (status) {
        "queued", "running" -> "cancel"
        "cancelled", "error" -> "retry"
        else -> null
    }
}

internal fun parseServerTasks(json: JSONObject): List<ServerTask> {
    val tasks = json.getJSONArray("tasks")
    return List(tasks.length()) { index ->
        val task = tasks.getJSONObject(index)
        val results = task.optJSONArray("results")
        val links = buildList {
            if (results != null) for (i in 0 until results.length()) {
                val link = results.optJSONObject(i)?.optString("ed2k").orEmpty()
                if (link.startsWith("ed2k://|file|")) add(link)
            }
        }
        ServerTask(
            id = task.getString("id"), title = task.optString("title").ifBlank { "服务器任务" },
            status = task.getString("status"), progress = task.optInt("progress").coerceIn(0, 100),
            speed = task.optLong("speedBps"), message = task.optString("error").ifBlank { task.optString("detail") },
            links = links, createdAt = task.optLong("createdAt"),
        )
    }.distinctBy { it.id }
}

internal class YunheServer(address: String) {
    private val base = (serverAddress(address) + "/api/v1/").toHttpUrlOrNull()!!

    // No cloud cookies, provider interceptors, redirects or automatic resubmission of POSTs.
    private companion object {
        // The Node server expires idle connections after 5 s, before the next idle poll.
        val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(2, 3, TimeUnit.SECONDS))
            .callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
        val writer = client.newBuilder().retryOnConnectionFailure(false).build()
    }

    private suspend fun request(
        route: String, body: JSONObject? = null, path: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegments(route).apply {
            if (path != null) addQueryParameter("path", path)
        }.build()
        val req = Request.Builder().url(url).apply {
            if (body != null) post(body.toString().toRequestBody("application/json".toMediaType()))
        }.build()
        suspendCancellableCoroutine { continuation ->
            val call = (if (body == null) client else writer).newCall(req)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            val source = it.body?.source() ?: throw JSONException("Empty response")
                            check(!source.request(8L * 1024 * 1024 + 1)) { "服务器返回的列表过大" }
                            val text = source.readUtf8()
                            if (!it.isSuccessful) {
                                val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                                error(message?.take(120)?.takeIf { msg -> msg.isNotBlank() } ?: "服务器响应异常（HTTP "+it.code+"）")
                            }
                            JSONObject(text)
                        }
                    })
                }
            })
        }
    }

    suspend fun health(): ServerHealth {
        val result = request("health")
        check(result.getBoolean("ok")) { "服务器尚未就绪" }
        return ServerHealth(result.getString("version"), result.getBoolean("nasMounted"))
    }

    suspend fun tasks() = withContext(Dispatchers.Default) { parseServerTasks(request("tasks")) }

    suspend fun files(path: String): List<ServerFile> = withContext(Dispatchers.Default) {
        val result = request("nas/files", path = path)
        check(result.getBoolean("mounted")) { "服务器尚未挂载 NAS 目录" }
        val items = result.getJSONArray("items")
        List(items.length()) { i ->
            val file = items.getJSONObject(i)
            ServerFile(file.getString("path"), file.getString("name"), file.getBoolean("isFolder"), file.optLong("size"))
        }
    }

    suspend fun createEd2k(path: String) {
        val payload = JSONObject().put("sourceType", "nas").put("paths", JSONArray().put(path))
        request("tasks", JSONObject().put("type", "ed2k").put("createdBy", "android").put("payload", payload))
            .getJSONObject("task").getString("id")
    }

    suspend fun control(id: String, action: String) {
        require(id.matches(Regex("[a-zA-Z0-9_-]+")) && action in listOf("cancel", "retry"))
        val result = request("tasks/$id/action", JSONObject().put("action", action)).getJSONObject("result")
        check(result.getString("id") == id) { "任务状态已改变，请刷新" }
    }
}
