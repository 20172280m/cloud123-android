package com.cloud123.app.ui.resource

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val BACKUP_LIMIT = 4L * 1024 * 1024
internal fun backupLocation(directory: String, pluginId: String): HttpUrl {
    val base = directory.trim().toHttpUrl()
    require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null)
    require(pluginId.isNotBlank())
    return base.newBuilder().addPathSegment("yunhe-$pluginId.json").build()
}

internal fun backupSummary(raw: String, expected: String): String {
    val obj = JSONObject(raw)
    require(expected.isNotBlank() && obj.getString("format") == "yunhe-library-1" && obj.getString("plugin") == expected)
    val movies = obj.getJSONArray("favorites").length()
    val history = obj.getJSONArray("history").length()
    val lists = obj.getJSONObject("shelves").length()
    return "$movies 部收藏 · $history 条足迹 · $lists 个片单"
}

private enum class DavAction { TEST, BACKUP, RESTORE }
private val davClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(30, TimeUnit.SECONDS).build()
}

/** 由用户点击后连接其指定的 HTTPS 目录。不复用片库或网盘请求头，不向跳转地址发认证信息。 */
private suspend fun davTransfer(target: HttpUrl, user: String, password: String, action: DavAction, data: String?): String {
    val request = Request.Builder().url(if (action == DavAction.TEST) target.resolve("./")!! else target)
    if (user.isNotBlank()) request.header("Authorization", Credentials.basic(user.trim(), password))
    when (action) {
        DavAction.TEST -> request.header("Depth", "0").method("PROPFIND", ByteArray(0).toRequestBody(null))
        DavAction.RESTORE -> request.get()
        DavAction.BACKUP -> {
            val bytes = requireNotNull(data).toByteArray()
            require(bytes.size <= BACKUP_LIMIT)
            request.put(bytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }
    }
    return CancellableHttp.use(davClient.newCall(request.build())) { response, job ->
        if (!response.isSuccessful) throw IOException("WebDAV HTTP ${response.code}")
        if (action == DavAction.RESTORE) {
            val body = requireNotNull(response.body)
            body.byteStream().use { BoundedInput.read(it, BACKUP_LIMIT) { job.ensureActive() }.decodeToString() }
        } else ""
    }
}

@Composable
internal fun PluginCloudBackup(pluginId: String, close: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var directory by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<DavAction?>(null) }
    var snapshot by remember { mutableStateOf("") }
    val target = remember(directory) { runCatching { backupLocation(directory, pluginId) }.getOrNull() }
    fun execute(action: DavAction) {
        if (target == null || busy) return
        busy = true
        status = "正在连接…"
        scope.launch {
            try {
                val data = davTransfer(target, user, password, action, if (action == DavAction.BACKUP) snapshot else null)
                status = when (action) {
                    DavAction.TEST -> "目录可访问"
                    DavAction.BACKUP -> "备份已上传"
                    DavAction.RESTORE -> backupSummary(data, pluginId).also { snapshot = data; pending = DavAction.RESTORE }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (err: Exception) { status = err.message?.takeIf { it.startsWith("WebDAV HTTP") } ?: "无法访问或备份格式无效，请检查地址和权限" }
            finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        PluginBar("WebDAV 云备份", close)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("备份当前插件的本机收藏、关注、足迹、片单和搜索历史。登录状态不导出，本页密码仅在当前页面使用。", color = c.onSurfaceVariantSummary, fontSize = 13.sp)
            @Composable fun field(title: String, text: String, secret: Boolean = false, change: (String) -> Unit) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, color = c.onSurface, fontSize = 14.sp)
                    BasicTextField(value = text, onValueChange = change, enabled = !busy, singleLine = true,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.onSurface.copy(alpha = 0.06f)).padding(13.dp),
                        textStyle = TextStyle(color = c.onSurface, fontSize = 15.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text),
                        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
                }
            }
            field("HTTPS 目录地址", directory) { directory = it; status = "" }
            field("账号", user) { user = it }
            field("应用密码", password, true) { password = it }
            if (status.isNotEmpty()) Text(status, color = c.onSurfaceVariantSummary, fontSize = 14.sp)
            TextButton(text = "测试连接", onClick = { execute(DavAction.TEST) }, modifier = Modifier.fillMaxWidth(), enabled = !busy && target != null)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "恢复预览", modifier = Modifier.weight(1f), enabled = !busy && target != null, onClick = { execute(DavAction.RESTORE) })
                TextButton(text = "立即备份", modifier = Modifier.weight(1f), enabled = !busy && target != null,
                    colors = ButtonDefaults.textButtonColorsPrimary(), onClick = { snapshot = PluginLibrary.exportJson(); pending = DavAction.BACKUP })
            }
        }
    }
    if (pending != null) {
        val sending = pending == DavAction.BACKUP
        OverlayDialog(show = true, title = if (sending) "上传到选定目录？" else "合并远端数据？", onDismissRequest = { pending = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(backupSummary(snapshot, pluginId), fontSize = 14.sp)
                Text(if (sending) "将覆盖 $target 的同名文件。" else "保留本机记录，合并同一插件的内容。", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { pending = null })
                    TextButton(text = if (sending) "上传" else "合并", modifier = Modifier.weight(1f), onClick = {
                        pending = null
                        if (sending) execute(DavAction.BACKUP) else {
                            status = runCatching { PluginLibrary.importJson(snapshot); "合并完成" }.getOrDefault("数据异常，无法合并")
                        }
                    })
                }
            }
        }
    }
}
