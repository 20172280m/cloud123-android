package com.cloud123.app.ui.share

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.FastlinkImportResult
import com.cloud123.app.data.FastlinkImportStatus
import com.cloud123.app.data.guangya.GuangyaFastTransferOptions
import com.cloud123.app.data.guangya.GuangyaFastTransferParsed
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class QueueFilterTab(val label: String) {
    ALL("全部"),
    SUCCESS("成功"),
    SKIPPED("已跳过"),
    MISS("未命中"),
    FAILED("失败"),
}

/**
 * 光鸭秒传工作台（内嵌于「分享链接与秒传」页面，仅在激活光鸭云盘时呈现）：
 * 对齐 `guangya_flutter` `_FastTransferTool` 与 `flashjson` 双通道协议：
 * - 生成秒传 JSON：本地文件流式散列 / 光鸭云盘目录递归（可选 60KB Range 采样 CID） / 导出 .json 文件
 * - 导入秒传 JSON：粘贴或读取 .json 文件、目录与同名策略开关、并发控制、双通道秒传、队列分组与失败重试
 */
@Composable
internal fun GuangyaFastTransferPanel(
    jsonInput: String,
    onJsonInputChange: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var createDirectories by remember { mutableStateOf(true) }
    var skipExisting by remember { mutableStateOf(true) }
    var includeCloudCid by remember { mutableStateOf(true) }
    var concurrency by remember { mutableIntStateOf(3) }

    var parsed by remember { mutableStateOf<GuangyaFastTransferParsed?>(null) }
    var parseError by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("") }

    var generating by remember { mutableStateOf(false) }
    var importBusy by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var importResult by remember { mutableStateOf<FastlinkImportResult?>(null) }
    var lastTargetFolderId by remember { mutableStateOf("0") }
    var queueFilter by remember { mutableStateOf(QueueFilterTab.ALL) }

    // 目标目录选择（用于执行导入）
    var targetPickerOpen by remember { mutableStateOf(false) }
    var pickerLoading by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf("") }
    var pickerFolders by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var pickerVersion by remember { mutableIntStateOf(0) }
    val pickerCrumbs = remember { mutableStateListOf("0" to "光鸭根目录") }

    // 云盘来源选择（用于从光鸭目录/文件生成秒传 JSON）
    var cloudSourcePickerOpen by remember { mutableStateOf(false) }
    var cloudLoading by remember { mutableStateOf(false) }
    var cloudError by remember { mutableStateOf("") }
    var cloudItems by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var cloudVersion by remember { mutableIntStateOf(0) }
    val cloudCrumbs = remember { mutableStateListOf("0" to "光鸭根目录") }
    val cloudSelected = remember { mutableStateMapOf<String, PanFile>() }

    fun loadTargetFolders(parentId: String) {
        val ver = ++pickerVersion
        pickerFolders = emptyList()
        pickerError = ""
        pickerLoading = true
        scope.launch {
            runCatching { AppGraph.guangyaFiles.listAll(parentId).filter { it.isFolder } }
                .onSuccess { if (ver == pickerVersion) pickerFolders = it }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (ver == pickerVersion) pickerError = it.message ?: "读取目录失败"
                }
            if (ver == pickerVersion) pickerLoading = false
        }
    }

    fun loadCloudSources(parentId: String) {
        val ver = ++cloudVersion
        cloudItems = emptyList()
        cloudError = ""
        cloudLoading = true
        scope.launch {
            runCatching { AppGraph.guangyaFiles.listAll(parentId) }
                .onSuccess { if (ver == cloudVersion) cloudItems = it }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (ver == cloudVersion) cloudError = it.message ?: "读取云盘目录失败"
                }
            if (ver == cloudVersion) cloudLoading = false
        }
    }

    fun parseCurrentInput(silent: Boolean = false): GuangyaFastTransferParsed? {
        val raw = jsonInput.trim()
        if (raw.isEmpty()) {
            parsed = null
            parseError = ""
            return null
        }
        return try {
            val result = AppGraph.guangyaFastTransfer.parseFastTransfer(raw)
            if (result.entries.isEmpty()) {
                parsed = null
                parseError = "未识别到有效光鸭秒传条目（需含 path、size 与 gcid 或 md5/etag）"
                null
            } else {
                parsed = result
                parseError = ""
                result
            }
        } catch (error: Exception) {
            parsed = null
            if (!silent) parseError = error.message ?: "JSON 解析失败"
            null
        }
    }

    LaunchedEffect(jsonInput) {
        if (jsonInput.isBlank()) {
            parsed = null
            parseError = ""
        } else if (jsonInput.length <= 512 * 1024) {
            parseCurrentInput(silent = true)
        }
    }

    fun runImport(targetFolderId: String, retry: Boolean = false) {
        if (importBusy || generating) return
        val options = GuangyaFastTransferOptions(
            createDirectories = createDirectories,
            skipExisting = skipExisting,
            concurrency = concurrency,
        )
        val prev = importResult
        val parsedSnapshot = if (retry) null else parseCurrentInput(silent = false)
        if (!retry && parsedSnapshot == null) {
            onShowToast(parseError.ifBlank { "请先输入有效的光鸭秒传 JSON" })
            return
        }
        if (retry && (prev == null || prev.retryableCount == 0)) {
            onShowToast("没有可重试的失败项")
            return
        }
        lastTargetFolderId = targetFolderId
        importBusy = true
        statusText = if (retry) "正在重试失败项…" else "正在准备秒传…"
        activeJob = scope.launch {
            try {
                val res = if (retry && prev != null) {
                    AppGraph.guangyaFastTransfer.retryFailed(
                        previous = prev,
                        targetFolderId = targetFolderId,
                        options = options,
                        onProgress = { done, total, name ->
                            statusText = "正在重试 $done/$total：$name"
                        },
                    )
                } else {
                    val data = parsedSnapshot!!
                    AppGraph.guangyaFastTransfer.importParsedEntries(
                        entries = data.entries,
                        targetFolderId = targetFolderId,
                        options = options,
                        invalidCount = data.skippedCount,
                        onProgress = { done, total, name ->
                            statusText = "正在秒传 $done/$total：$name"
                        },
                    )
                }
                importResult = res
                queueFilter = if (res.failures > 0) QueueFilterTab.FAILED else QueueFilterTab.ALL
                statusText = "完成：成功 ${res.succeeded} · 跳过 ${res.skipped} · 未命中 ${res.misses} · 失败 ${res.failures}"
            } catch (cancel: CancellationException) {
                statusText = "已停止当前秒传任务"
                throw cancel
            } catch (error: Exception) {
                statusText = error.message ?: "光鸭秒传失败"
                onShowToast(statusText)
            } finally {
                importBusy = false
                activeJob = null
            }
        }
    }

    val importJsonFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().toString(Charsets.UTF_8)
                    } ?: error("无法读取所选文件")
                }
            }.onSuccess { text ->
                onJsonInputChange(text)
                importResult = null
                val p = try {
                    AppGraph.guangyaFastTransfer.parseFastTransfer(text)
                } catch (_: Exception) { null }
                if (p != null && p.entries.isNotEmpty()) {
                    parsed = p
                    parseError = ""
                    statusText = "已导入 JSON 文件：${p.entries.size} 个文件"
                } else {
                    onShowToast("文件内容不是有效的光鸭秒传 JSON")
                }
            }.onFailure {
                onShowToast(it.message ?: "读取文件失败")
            }
        }
    }

    val exportJsonFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val text = jsonInput.trim()
        if (text.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }.onSuccess {
                onShowToast("已导出秒传 JSON 文件")
            }.onFailure {
                onShowToast(it.message ?: "导出失败")
            }
        }
    }

    val localFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        generating = true
        importResult = null
        statusText = "正在计算本地文件指纹（MD5 + GCID + CID）…"
        activeJob = scope.launch {
            try {
                val exported = AppGraph.guangyaFastTransfer.generateFromLocalUris(
                    context = context,
                    uris = uris,
                    onProgress = { done, total, name ->
                        statusText = "正在散列 $done/$total：$name"
                    },
                )
                onJsonInputChange(exported.jsonText)
                statusText = if (exported.warnings.isEmpty()) {
                    "已生成 ${exported.entries.size} 个本地文件秒传 JSON（共 ${formatSize(exported.totalSize)}，含完整 GCID+CID）"
                } else {
                    "已生成 ${exported.entries.size} 项（${exported.warnings.size} 项读取失败）"
                }
            } catch (cancel: CancellationException) {
                statusText = "已取消本地计算"
                throw cancel
            } catch (error: Exception) {
                statusText = error.message ?: "生成本地秒传 JSON 失败"
                onShowToast(statusText)
            } finally {
                generating = false
                activeJob = null
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Text(
            "光鸭秒传工具",
            fontSize = FontSize.sub,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            "支持光鸭秒传 JSON（files[].path / size / gcid / md5 / cid）与 commonPath。可从本地文件或光鸭目录生成并导入，支持跳过重名、自动建目录与重试。",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.sm))

        // 生成来源快捷按钮（本地文件 / 云盘目录 / 导入文件）
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Button(
                onClick = { localFilesLauncher.launch(arrayOf("*/*")) },
                enabled = !generating && !importBusy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("选本地生成", fontSize = FontSize.caption, maxLines = 1, color = MiuixTheme.colorScheme.onSurface)
            }
            Button(
                onClick = {
                    cloudSelected.clear()
                    cloudCrumbs.clear()
                    cloudCrumbs.add("0" to "光鸭根目录")
                    cloudSourcePickerOpen = true
                    loadCloudSources("0")
                },
                enabled = !generating && !importBusy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("从光鸭生成", fontSize = FontSize.caption, maxLines = 1, color = MiuixTheme.colorScheme.onSurface)
            }
            Button(
                onClick = { importJsonFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                enabled = !generating && !importBusy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("导入 .json", fontSize = FontSize.caption, maxLines = 1, color = MiuixTheme.colorScheme.onSurface)
            }
        }

        Spacer(Modifier.height(Space.sm))
        TextField(
            value = jsonInput,
            onValueChange = {
                onJsonInputChange(it)
                importResult = null
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp, max = 210.dp),
            label = "粘贴光鸭秒传 JSON（或从上方生成/导入）",
            useLabelAsPlaceholder = true,
            singleLine = false,
            insideMargin = DpSize(12.dp, 10.dp),
            textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
        )
        Spacer(Modifier.height(Space.xs))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                text = "粘贴",
                onClick = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isNotBlank()) {
                        onJsonInputChange(clip)
                        importResult = null
                        parseCurrentInput(silent = false)
                    } else {
                        onShowToast("剪贴板为空")
                    }
                },
                enabled = !importBusy && !generating,
                minWidth = 0.dp,
            )
            TextButton(
                text = "复制",
                onClick = {
                    if (jsonInput.isBlank()) onShowToast("暂无可复制内容")
                    else {
                        clipboard.setText(AnnotatedString(jsonInput))
                        onShowToast("已复制光鸭秒传 JSON")
                    }
                },
                enabled = jsonInput.isNotBlank(),
                minWidth = 0.dp,
            )
            TextButton(
                text = "导出",
                onClick = {
                    val fileName = "guangya-fast-${System.currentTimeMillis() / 1000}.json"
                    exportJsonFileLauncher.launch(fileName)
                },
                enabled = jsonInput.isNotBlank() && !generating,
                minWidth = 0.dp,
            )
            if (jsonInput.isNotBlank() || importResult != null) {
                TextButton(
                    text = "清空",
                    onClick = {
                        onJsonInputChange("")
                        parsed = null
                        parseError = ""
                        importResult = null
                        statusText = ""
                    },
                    enabled = !importBusy && !generating,
                    minWidth = 0.dp,
                )
            }
        }

        // 解析信息卡片
        parsed?.let { p ->
            val meta = p.meta
            val totalBytes = meta?.totalSize ?: p.entries.sumOf { it.size.coerceAtLeast(0L) }
            val parts = buildList {
                add("有效 ${p.entries.size} 个文件")
                add("大小 ${meta?.formattedTotalSize ?: formatSize(totalBytes)}")
                val withCid = p.entries.count { it.cid.isNotBlank() }
                if (withCid > 0) add("含 CID $withCid")
                if (p.skippedCount > 0) add("忽略无效 ${p.skippedCount}")
            }
            Spacer(Modifier.height(Space.xs))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
                cornerRadius = Radius.sm,
            ) {
                Text(
                    parts.joinToString(" · "),
                    modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        if (parseError.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Text(parseError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
        }

        // 导入选项卡（对应 guangya_flutter 创建目录 / 跳过重名 / 并发配置）
        Spacer(Modifier.height(Space.sm))
        Card(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = "自动创建目录",
                summary = "按 JSON 中的相对路径自动建立缺失文件夹",
                checked = createDirectories,
                onCheckedChange = { if (!importBusy) createDirectories = it },
            )
            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            SwitchPreference(
                title = "跳过同名文件",
                summary = "目标目录已有同名文件时跳过，避免重复写入",
                checked = skipExisting,
                onCheckedChange = { if (!importBusy) skipExisting = it },
            )
            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("并发数", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    listOf(1, 2, 3, 4, 6).forEach { n ->
                        val active = concurrency == n
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.sm))
                                .background(
                                    if (active) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.secondaryContainer,
                                )
                                .clickable(enabled = !importBusy) { concurrency = n }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "$n",
                                fontSize = FontSize.caption,
                                fontWeight = FontWeight.Medium,
                                color = if (active) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(Space.sm))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (importBusy || generating) {
                Button(
                    onClick = { activeJob?.cancel() },
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.error),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        if (generating) "停止生成" else "停止秒传",
                        fontSize = FontSize.body,
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            } else {
                Button(
                    onClick = {
                        val snapshot = parseCurrentInput(silent = false) ?: return@Button
                        if (snapshot.entries.isEmpty()) return@Button
                        pickerCrumbs.clear()
                        pickerCrumbs.add("0" to "光鸭根目录")
                        targetPickerOpen = true
                        loadTargetFolders("0")
                    },
                    enabled = jsonInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    val label = parsed?.let { "解析并选择目录（${it.entries.size} 项）" } ?: "解析并选择导入目录"
                    Text(label, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }

        if (statusText.isNotBlank()) {
            Spacer(Modifier.height(Space.xs))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                if (importBusy || generating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                }
                Text(statusText, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }

        importResult?.let { res ->
            Spacer(Modifier.height(Space.sm))
            Text(
                "成功 ${res.succeeded} · 跳过 ${res.skipped} · 未命中 ${res.misses} · 失败 ${res.failures}",
                fontSize = FontSize.caption,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.xs))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                QueueFilterTab.entries.forEach { tab ->
                    val count = when (tab) {
                        QueueFilterTab.ALL -> res.items.size
                        QueueFilterTab.SUCCESS -> res.succeeded
                        QueueFilterTab.SKIPPED -> res.skipped
                        QueueFilterTab.MISS -> res.misses
                        QueueFilterTab.FAILED -> res.failures
                    }
                    val selectedTab = queueFilter == tab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selectedTab) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.secondaryContainer,
                            )
                            .clickable { queueFilter = tab }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "${tab.label} $count",
                            fontSize = FontSize.caption,
                            color = if (selectedTab) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            Spacer(Modifier.height(Space.xs))
            val shown = res.items.filter { item ->
                when (queueFilter) {
                    QueueFilterTab.ALL -> true
                    QueueFilterTab.SUCCESS -> item.status == FastlinkImportStatus.SUCCESS
                    QueueFilterTab.SKIPPED -> item.status == FastlinkImportStatus.SKIPPED
                    QueueFilterTab.MISS -> item.status == FastlinkImportStatus.MISS
                    QueueFilterTab.FAILED -> item.status == FastlinkImportStatus.FAILED || item.status == FastlinkImportStatus.UNKNOWN
                }
            }
            shown.take(25).forEach { item ->
                val tag = when (item.status) {
                    FastlinkImportStatus.SUCCESS -> "成功"
                    FastlinkImportStatus.SKIPPED -> "跳过"
                    FastlinkImportStatus.MISS -> "未命中"
                    FastlinkImportStatus.FAILED -> "失败"
                    FastlinkImportStatus.UNKNOWN -> "未知"
                }
                val color = if (item.status == FastlinkImportStatus.FAILED || item.status == FastlinkImportStatus.UNKNOWN) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                }
                Text(
                    "$tag：${item.entry.path}${item.message.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()}",
                    fontSize = FontSize.caption,
                    color = color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (shown.size > 25) {
                Text(
                    "还有 ${shown.size - 25} 项未展开",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (res.retryableCount > 0) {
                    TextButton(
                        text = "重试失败 ${res.retryableCount} 项",
                        onClick = { runImport(lastTargetFolderId, retry = true) },
                        enabled = !importBusy,
                    )
                }
                if (res.misses > 0 || res.failures > 0) {
                    TextButton(
                        text = "复制未完成清单",
                        onClick = {
                            val unfinished = res.items.filter {
                                it.status == FastlinkImportStatus.MISS || it.status == FastlinkImportStatus.FAILED
                            }.map { item ->
                                com.cloud123.app.data.guangya.GuangyaFastTransferEntry(
                                    path = item.entry.path,
                                    size = item.entry.size,
                                    md5 = item.entry.etag.takeIf { it.length == 32 }.orEmpty(),
                                    gcid = item.entry.gcid.ifBlank { item.entry.etag.takeIf { it.length == 40 }.orEmpty() },
                                    cid = item.entry.cid,
                                )
                            }
                            clipboard.setText(AnnotatedString(AppGraph.guangyaFastTransfer.buildExportJson(unfinished)))
                            onShowToast("已复制 ${unfinished.size} 条未完成秒传 JSON")
                        },
                    )
                }
            }
        }
    }

    // 导入目标目录选择弹层
    if (targetPickerOpen) {
        AppSheet(onDismiss = { targetPickerOpen = false }) {
            Text("选择光鸭导入目录", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(Space.xs))
            BreadcrumbBar(
                items = pickerCrumbs.map { BreadcrumbItem(path = it.first, text = it.second) },
                onItemClick = { index ->
                    val crumb = pickerCrumbs.getOrNull(index) ?: return@BreadcrumbBar
                    while (pickerCrumbs.size > index + 1) pickerCrumbs.removeAt(pickerCrumbs.lastIndex)
                    loadTargetFolders(crumb.first)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.xs))
            if (pickerError.isNotEmpty()) {
                Text(pickerError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                TextButton(text = "重试", onClick = { loadTargetFolders(pickerCrumbs.last().first) })
            } else if (pickerLoading) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(pickerFolders, key = { it.id }) { folder ->
                        BasicComponent(
                            title = folder.name,
                            startAction = {
                                Icon(MiuixSymbols.folder, null, Modifier.padding(end = Space.sm), tint = MiuixTheme.colorScheme.primary)
                            },
                            onClick = {
                                pickerCrumbs.add(folder.id to folder.name)
                                loadTargetFolders(folder.id)
                            },
                        )
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
            Button(
                onClick = {
                    val dst = pickerCrumbs.last().first
                    targetPickerOpen = false
                    runImport(dst)
                },
                enabled = !pickerLoading && pickerError.isEmpty(),
                modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("秒传到「${pickerCrumbs.last().second}」", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }

    // 云盘来源选择弹层（从光鸭文件/目录生成 JSON）
    if (cloudSourcePickerOpen) {
        AppSheet(onDismiss = { cloudSourcePickerOpen = false }) {
            Text("从光鸭生成秒传 JSON", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(Space.xs))
            SwitchPreference(
                title = "导出时计算 CID（推荐）",
                summary = "每个文件仅 Range 拉取 60KB 算 CID，提升 GCID+CID 双通道秒传命中率",
                checked = includeCloudCid,
                onCheckedChange = { includeCloudCid = it },
            )
            Spacer(Modifier.height(Space.xs))
            BreadcrumbBar(
                items = cloudCrumbs.map { BreadcrumbItem(path = it.first, text = it.second) },
                onItemClick = { index ->
                    val crumb = cloudCrumbs.getOrNull(index) ?: return@BreadcrumbBar
                    while (cloudCrumbs.size > index + 1) cloudCrumbs.removeAt(cloudCrumbs.lastIndex)
                    loadCloudSources(crumb.first)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.xs))
            if (cloudError.isNotEmpty()) {
                Text(cloudError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                TextButton(text = "重试", onClick = { loadCloudSources(cloudCrumbs.last().first) })
            } else if (cloudLoading) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(cloudItems, key = { it.id }) { item ->
                        BasicComponent(
                            title = item.name,
                            summary = if (item.isFolder) "文件夹（点击进入）" else formatSize(item.size),
                            startAction = {
                                Checkbox(
                                    state = ToggleableState(item.id in cloudSelected),
                                    onClick = {
                                        if (item.id in cloudSelected) cloudSelected.remove(item.id)
                                        else cloudSelected[item.id] = item
                                    },
                                )
                                Icon(
                                    imageVector = if (item.isFolder) MiuixSymbols.folder else MiuixSymbols.file,
                                    contentDescription = null,
                                    modifier = Modifier.padding(horizontal = Space.xs),
                                    tint = if (item.isFolder) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            },
                            onClick = {
                                if (item.isFolder) {
                                    cloudCrumbs.add(item.id to item.name)
                                    loadCloudSources(item.id)
                                } else {
                                    if (item.id in cloudSelected) cloudSelected.remove(item.id)
                                    else cloudSelected[item.id] = item
                                }
                            },
                        )
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
            Button(
                onClick = {
                    val currentCrumb = cloudCrumbs.last()
                    val targets = if (cloudSelected.isNotEmpty()) {
                        cloudSelected.values.toList()
                    } else if (currentCrumb.first != "0") {
                        listOf(
                            PanFile(
                                id = currentCrumb.first,
                                name = currentCrumb.second,
                                isFolder = true,
                                size = 0L,
                                downloadSize = 0L,
                                modifiedAt = 0L,
                                createdAt = 0L,
                                isSystem = false,
                                parentId = "0",
                                etag = "",
                                s3KeyFlag = "",
                                downloadUrl = "",
                                thumbnail = "",
                                directLink = 0,
                                liveSize = 0L,
                                liveLink = "",
                            ),
                        )
                    } else {
                        cloudItems
                    }
                    cloudSourcePickerOpen = false
                    if (targets.isEmpty()) {
                        onShowToast("当前目录没有可导出的内容")
                        return@Button
                    }
                    generating = true
                    importResult = null
                    statusText = if (includeCloudCid) "正在扫描并计算 CID…" else "正在扫描光鸭目录…"
                    activeJob = scope.launch {
                        try {
                            val exported = AppGraph.guangyaFastTransfer.generateFromCloud(
                                targets = targets,
                                includeCid = includeCloudCid,
                                onProgress = { done, total, name ->
                                    statusText = "正在导出 $done/$total：$name"
                                },
                            )
                            onJsonInputChange(exported.jsonText)
                            statusText = buildString {
                                append("已导出 ${exported.entries.size} 个文件（${formatSize(exported.totalSize)}）")
                                if (exported.cidComputedCount > 0) append(" · CID ${exported.cidComputedCount}")
                                if (exported.warnings.isNotEmpty()) append(" · 警告 ${exported.warnings.size}")
                            }
                        } catch (cancel: CancellationException) {
                            statusText = "已取消生成"
                            throw cancel
                        } catch (error: Exception) {
                            statusText = error.message ?: "从光鸭生成失败"
                            onShowToast(statusText)
                        } finally {
                            generating = false
                            activeJob = null
                        }
                    }
                },
                enabled = !cloudLoading && cloudError.isEmpty() && (cloudSelected.isNotEmpty() || cloudItems.isNotEmpty()),
                modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val label = if (cloudSelected.isNotEmpty()) {
                    "导出已选 ${cloudSelected.size} 项"
                } else {
                    "导出当前目录「${cloudCrumbs.last().second}」"
                }
                Text(label, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
}
