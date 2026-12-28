package com.cloud123.app.ui.backup

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceEntry
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import com.cloud123.app.ui.components.PageScaffold
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.BackupStore
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = remember { com.cloud123.app.core.AccountStorage.namespace }
    val token = remember { com.cloud123.app.AppGraph.auth.currentTokenOrNull() }
    if (token == null) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }
        return
    }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<BackupStore.Document?>(null) }
    var pendingName by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            try {
                runCatching {
                    val text = withContext(Dispatchers.IO) {
                        com.cloud123.app.AppGraph.auth.ensureCurrent(token)
                        BackupStore.export(context, account)
                    }
                    withContext(Dispatchers.IO) {
                        com.cloud123.app.AppGraph.auth.ensureCurrent(token)
                        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                            ?: throw IllegalStateException("无法写入备份文件")
                    }
                }.onSuccess { status = "已导出备份文件" }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.userMessage("导出失败") }
            } finally {
                busy = false
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            try {
                runCatching {
                    val text = withContext(Dispatchers.IO) {
                        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
                        com.cloud123.app.AppGraph.auth.ensureCurrent(token)
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val output = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                job.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                require(output.size() + read <= BackupStore.MAX_BACKUP_BYTES) { "备份文件超过 32 MB 上限" }
                                output.write(buffer, 0, read)
                            }
                            output.toString("UTF-8")
                        } ?: throw IllegalStateException("无法读取备份文件")
                    }
                    withContext(Dispatchers.IO) { BackupStore.parse(text) }
                }.onSuccess {
                    pending = it
                    pendingName = uri.lastPathSegment.orEmpty()
                    error = ""
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.userMessage("导入失败") }
            } finally {
                busy = false
            }
        }
    }

    BackupContent(
        status = status,
        error = error,
        onClose = { if (!busy) onClose() },
        onExport = {
            if (busy) return@BackupContent
            error = ""
            status = ""
            val name = "123云盘备份-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date()) + ".json"
            busy = true
            try {
                exportLauncher.launch(name)
            } catch (failure: Exception) {
                busy = false
                error = failure.userMessage("无法打开文件选择器")
            }
        },
        onImport = {
            if (busy) return@BackupContent
            error = ""
            status = ""
            busy = true
            try {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            } catch (failure: Exception) {
                busy = false
                error = failure.userMessage("无法打开文件选择器")
            }
        },
    )

    pending?.let { document ->
        OverlayDialog(show = true, title = "确认还原备份", onDismissRequest = { if (!busy) pending = null }) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            "来源：${document.source}。将还原 ${document.totalEntries} 项本机设置。Android 备份覆盖所含分区；鸿蒙备份仅替换已转换字段及所含的收藏/标签/备注集合，其他数据保留。",
                            fontSize = FontSize.sub,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        if (document.converted.isNotEmpty()) {
                            Spacer(Modifier.height(Space.sm))
                            Text("可转换：" + document.converted.joinToString("、"), fontSize = FontSize.caption)
                        }
                        if (document.warnings.isNotEmpty()) {
                            Spacer(Modifier.height(Space.sm))
                            Text("未导入或注意事项：\n" + document.warnings.joinToString("\n"), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        }
                        if (pendingName.isNotBlank()) {
                            Spacer(Modifier.height(Space.xs))
                            Text(pendingName, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { pending = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "覆盖还原",
                            onClick = {
                            if (busy) return@TextButton
                            val restoring = document
                            pending = null
                            busy = true
                            scope.launch {
                                try {
                                    status = "正在还原…"
                                    runCatching {
                                        com.cloud123.app.AppGraph.mediaLibraryScan.stopAndJoin()
                                        withContext(Dispatchers.IO) {
                                            com.cloud123.app.AppGraph.auth.ensureCurrent(token)
                                            BackupStore.apply(context, restoring, account)
                                        }
                                    }
                                        .onSuccess { status = "已还原 ${restoring.totalEntries} 项设置${if (restoring.warnings.isNotEmpty()) "（部分内容未导入，见导入预览）" else ""}；浏览和整理页面如仍显示旧状态，请重新打开页面"; error = "" }
                                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.userMessage("还原失败"); status = "" }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BackupContent(
    status: String,
    error: String,
    onClose: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    PageScaffold(
        title = "备份与还原",
        onBack = onClose,
        scrollState = rememberScrollState(),
        modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
    ) {
        PreferenceGroup("本地备份") {
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Backup,
                title = "导出备份到本地",
                onClick = onExport,
            )
            PreferenceEntry(
                symbol = MiuixIcons.Symbol.Import,
                title = "从本地导入备份",
                onClick = onImport,
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
            Spacer(Modifier.height(Space.md))
            Text("包含深浅色模式、收藏、标签、备注、播放设置与进度、整理配置与记录、重命名预设、媒体库及浏览偏好。不包含本机的导航样式、缩放与取色偏好、登录凭据、系统下载任务或上传会话。备份可能含个人备注和自定义 API Key，请妥善保管。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(Space.md))
                Text(status, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.primary)
            }
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(Space.md))
                Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
            }
        }
    }
}
