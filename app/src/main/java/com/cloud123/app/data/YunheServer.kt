package com.cloud123.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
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

// Device-wide. A paired token is bound to the normalized origin and reverse proxy path.
internal class ServerPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("yunhe_server", Context.MODE_PRIVATE)
    val address: String get() = prefs.getString("address", null).orEmpty()

    private fun key(): SecretKey {
        val alias = "yunhe_server_pairing_v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    fun tokenFor(endpoint: String): String {
        if (endpoint.isBlank() || endpoint != address) return ""
        val encoded = prefs.getString("pairing", null) ?: return ""
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(endpoint.toByteArray())
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun save(endpoint: String, token: String) {
        val edit = prefs.edit().remove("pairing").putString("address", endpoint.ifBlank { null })
        if (endpoint.isNotEmpty() && token.isNotEmpty()) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(endpoint.toByteArray())
            check(cipher.iv.size == 12)
            edit.putString("pairing", Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()), Base64.NO_WRAP))
        }
        edit.apply()
    }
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

internal data class ServerHealth(val version: String, val nasMounted: Boolean, val adminRequired: Boolean)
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

internal class YunheServer(address: String, private val token: String = "") {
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
            if (token.isNotEmpty() && route != "health" && route != "admin/pair") header("Authorization", "Bearer $token")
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
        return ServerHealth(result.getString("version"), result.getBoolean("nasMounted"), result.optBoolean("adminRequired"))
    }

    suspend fun pair(code: String): String {
        require(Regex("[0-9]{8}").matches(code)) { "请输入 8 位手机配对码" }
        return request("admin/pair", JSONObject().put("code", code)).getString("token").also {
            check(it.matches(Regex("[a-zA-Z0-9_-]{1,256}"))) { "服务器未返回有效的配对凭据" }
        }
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
