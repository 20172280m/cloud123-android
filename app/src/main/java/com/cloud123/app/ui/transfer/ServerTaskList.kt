package com.cloud123.app.ui.transfer

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.cloud123.app.core.formatSize
import com.cloud123.app.core.formatSpeed
import com.cloud123.app.data.ServerFile
import com.cloud123.app.data.ServerTask
import com.cloud123.app.data.YunheServer
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ServerTaskList(address: String, bottom: Dp, onOpenServer: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    if (address.isBlank()) {
        Column(Modifier.fillMaxSize().padding(bottom = bottom), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(MiuixSymbols.computer, null, Modifier.size(52.dp), tint = colors.primary)
            Spacer(Modifier.height(Space.md))
            Text("尚未连接云合服务器", fontSize = FontSize.titleCompact, fontWeight = FontWeight.SemiBold)
            Text("连接后可以在这里管理 NAS 上的任务", fontSize = FontSize.sub, color = colors.onSurfaceVariantSummary)
            Spacer(Modifier.height(Space.md))
            ServerButton("连接服务器", onClick = onOpenServer)
        }
        return
    }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val api = remember(address) { YunheServer(address, com.cloud123.app.data.ServerPreferences(context).tokenFor(address)) }
    var tasks by remember { mutableStateOf<List<ServerTask>?>(null) }
    var error by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ServerTask?>(null) }
    fun submit(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { operation() }
            catch (e: Exception) { Toast.makeText(context, e.serverMessage(), Toast.LENGTH_LONG).show() }
            finally { busy = false; refresh++ }
        }
    }
    LaunchedEffect(owner, api, refresh) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            loading = true
            while (isActive) {
                try {
                    tasks = api.tasks()
                    error = ""
                } catch (e: Exception) { error = e.serverMessage() }
                loading = false
                delay(if (error.isEmpty() && tasks.orEmpty().any { it.action == "cancel" }) 2000L else 10000L)
            }
        }
    }
    val list = tasks.orEmpty()
    val running = list.count { it.action == "cancel" }
    val online = tasks != null && error.isEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = bottom + Space.md),
        verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        item(key = "toolbar") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(address.substringAfter("://"), fontSize = FontSize.callout, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when {
                        loading -> "正在刷新…"
                        !online -> if (tasks == null) "连接失败" else "离线 · 上次刷新结果"
                        list.isEmpty() -> "在线 · 暂无任务"
                        running == 0 -> "在线 · 最近 "+list.size+" 项"
                        else -> "在线 · $running 项进行中"
                    }, fontSize = FontSize.caption, color = if (online) colors.primary else colors.onSurfaceVariantSummary)
                }
                PageIconButton(onClick = { if (!loading) refresh++ }) {
                    Icon(MiuixSymbols.refresh, "刷新任务", Modifier.size(21.dp))
                }
                if (online) TransferControl("新建 ED2K") { if (!busy) picker = true }
            }
        }
        if (error.isNotEmpty()) item(key = "failure") {
            Text(error, fontSize = FontSize.sub, color = colors.error)
            TransferControl("检查连接", onOpenServer)
        }
        if (online && list.isEmpty()) item(key = "empty") {
            Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(MiuixSymbols.playlist, null, Modifier.size(44.dp), tint = colors.onSurfaceVariantSummary)
                Spacer(Modifier.height(Space.sm))
                Text("暂无服务器任务", fontWeight = FontWeight.Medium)
                Text("在这里新建 ED2K，或在网页控制台添加任务", color = colors.onSurfaceVariantSummary, fontSize = FontSize.caption)
            }
        }
        items(list, key = { "task-"+it.id }) { task ->
            ServerTaskCard(task, enabled = online && !busy, onAction = { pending = task })
        }
    }
    pending?.let { task ->
        val action = task.action ?: return@let
        val current = list.find { it.id == task.id }
        val valid = online && current?.action == action
        val label = if (action == "cancel") "取消任务" else "重新执行"
        AppSheet(onDismiss = { pending = null }) {
            Text(if (valid) label else "任务状态已改变", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
            Text(task.title, modifier = Modifier.padding(vertical = Space.md), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(text = "返回", onClick = { pending = null }, modifier = Modifier.weight(1f))
                if (valid) ServerButton(label, Modifier.weight(1f)) {
                    pending = null
                    submit { api.control(task.id, action) }
                }
            }
        }
    }
    if (picker) NasPicker(api, onClose = { picker = false }) { path ->
        picker = false
        submit {
            api.createEd2k(path)
            Toast.makeText(context, "已提交到服务器", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun ServerTaskCard(task: ServerTask, enabled: Boolean, onAction: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val status = when (task.status) {
        "running" -> "执行中 " + task.progress + "%" + if (task.speed > 0) " · " + formatSpeed(task.speed) else ""
        "queued" -> "排队中"
        "done" -> "已完成"
        "cancelled" -> "已取消"
        "error" -> "失败"
        else -> "未知状态"
    }
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(task.title, fontSize = FontSize.callout, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val time = if (task.createdAt > 0) android.text.format.DateFormat.format("MM-dd HH:mm", task.createdAt) else ""
                Text("$status   $time", fontSize = FontSize.caption, color = when (task.status) {
                    "error" -> colors.error
                    "running", "done" -> colors.primary
                    else -> colors.onSurfaceVariantSummary
                })
            }
            if (enabled && task.action != null) TransferControl(if (task.action == "cancel") "取消" else "重试", onAction)
            if (task.links.isNotEmpty()) TransferControl("复制链接") {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText("ED2K", task.links.joinToString("\n")))
                Toast.makeText(context, "已复制 ED2K 链接", Toast.LENGTH_SHORT).show()
            }
        }
        if (task.status == "running") LinearProgressIndicator(progress = task.progress / 100f,
            modifier = Modifier.fillMaxWidth().padding(top = Space.xs), height = 4.dp)
        if (task.message.isNotBlank()) Text(task.message, fontSize = FontSize.caption,
            color = colors.onSurfaceVariantSummary, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Space.xxs))
    }
}

@Composable
private fun NasPicker(api: YunheServer, onClose: () -> Unit, onSubmit: (String) -> Unit) {
    var path by remember { mutableStateOf("/") }
    var retry by remember { mutableIntStateOf(0) }
    var files by remember(path) { mutableStateOf<List<ServerFile>?>(null) }
    var error by remember(path) { mutableStateOf("") }
    var selected by remember(path) { mutableStateOf<ServerFile?>(null) }
    val colors = MiuixTheme.colorScheme
    LaunchedEffect(path, retry) {
        error = ""
        try { files = api.files(path) } catch (e: Exception) { error = e.serverMessage() }
    }
    AppSheet(onDismiss = onClose) {
        Text("新建 ED2K", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
        val file = selected
        if (file != null) {
            Text(file.path, modifier = Modifier.padding(vertical = Space.sm), maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text("服务器将读取 " + formatSize(file.size) + " 的文件，完成后可在任务列表复制链接。", fontSize = FontSize.sub, color = colors.onSurfaceVariantSummary)
            Spacer(Modifier.height(Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(text = "重新选择", onClick = { selected = null }, modifier = Modifier.weight(1f))
                ServerButton("提交任务", Modifier.weight(1f)) { onSubmit(file.path) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                if (path != "/") TransferControl("上一级") { path = path.substringBeforeLast('/').ifEmpty { "/" } }
                Text("NAS · $path", modifier = Modifier.weight(1f), fontSize = FontSize.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (files.isNullOrEmpty()) Text(error.ifEmpty { if (files == null) "正在读取…" else "目录为空" }, color = colors.onSurfaceVariantSummary)
            if (error.isNotEmpty()) TransferControl("重新加载") { retry++ }
            key(path) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(files.orEmpty(), key = { it.path }) { item ->
                        BasicComponent(title = item.name, summary = if (item.folder) null else formatSize(item.size),
                            startAction = { Icon(if (item.folder) MiuixSymbols.folder else MiuixSymbols.link, null) },
                            onClick = { if (item.folder) path = item.path else selected = item })
                    }
                }
            }
        }
    }
}
