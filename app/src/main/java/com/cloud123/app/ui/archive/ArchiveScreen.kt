package com.cloud123.app.ui.archive

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.ArchiveListResult
import com.cloud123.app.data.ArchiveNode
import com.cloud123.app.data.ArchivePasswordRequired
import com.cloud123.app.data.ArchiveSubmitPending
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.rootCrumb
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.files.MovePickerSheet
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch

/** 云解压 / 免解压浏览：123 云盘一次拉整棵树；PikPak 逐层免解压浏览并支持选择性解压。 */
@Composable
fun ArchiveScreen(file: PanFile, onClose: () -> Unit, onToast: (String) -> Unit = {}) {
    val isPikPak = AppGraph.provider.current == CloudProvider.PIKPAK
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ArchiveListResult?>(null) }
    val pikpakCache = remember(file.id) { mutableStateMapOf<String, List<ArchiveNode>>() }
    var path by remember { mutableStateOf<List<ArchiveNode>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var password by remember { mutableStateOf("") }
    var needPassword by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var submitOutcomeUnknown by remember(file.id, isPikPak) {
        mutableStateOf(if (isPikPak) false else AppGraph.archives.isUncompressPending(file.id))
    }
    var confirmClearPending by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Crumb>(rootCrumb()) }
    var showPicker by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun showToast(message: String) {
        toast = message
        onToast(message)
    }

    fun loadPikPakLevel(dirPath: String, pwd: String, forceRefresh: Boolean = false) {
        if (!forceRefresh && dirPath in pikpakCache) {
            loading = false
            error = ""
            return
        }
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.pikpakArchives.listLevel(file, path = dirPath, password = pwd) }
                .onSuccess { nodes ->
                    if (forceRefresh && dirPath.isEmpty()) pikpakCache.clear()
                    pikpakCache[dirPath] = nodes
                    password = pwd
                    needPassword = false
                    passwordError = ""
                    loading = false
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    loading = false
                    if (it is ArchivePasswordRequired) {
                        needPassword = true
                        passwordError = it.message.orEmpty()
                    } else {
                        error = it.message ?: "读取 PikPak 压缩包失败"
                    }
                }
        }
    }

    fun load(pwd: String) {
        if (isPikPak) {
            val currentDir = path.lastOrNull()?.key.orEmpty()
            loadPikPakLevel(currentDir, pwd, forceRefresh = pwd != password || currentDir.isEmpty())
            return
        }
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.archives.list(file.id, pwd) }
                .onSuccess {
                    result = it
                    password = pwd
                    needPassword = false
                    passwordError = ""
                    loading = false
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    loading = false
                    if (it is ArchivePasswordRequired) {
                        needPassword = true
                        passwordError = ""
                    } else {
                        error = it.userMessage("获取压缩包列表失败")
                    }
                }
        }
    }

    LaunchedEffect(file.id, isPikPak) { load("") }
    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            kotlinx.coroutines.delay(2000)
            toast = ""
        }
    }

    val allNodes = if (isPikPak) pikpakCache[""].orEmpty() else result?.nodes.orEmpty()
    val level = if (isPikPak) {
        val currentDir = path.lastOrNull()?.key.orEmpty()
        pikpakCache[currentDir].orEmpty()
    } else {
        path.fold(allNodes) { nodes, node -> nodes.firstOrNull { it.key == node.key }?.children.orEmpty() }
    }
    val levelKeys = level.map { it.key }
    val allSelected = levelKeys.isNotEmpty() && levelKeys.all { it in selected }

    fun toggle(node: ArchiveNode) {
        selected = if (node.key in selected) selected - node.key else selected + node.key
    }

    fun toggleAll() {
        selected = if (allSelected) selected - levelKeys.toSet() else selected + levelKeys.toSet()
    }

    fun collect(nodes: List<ArchiveNode>, out: MutableList<kotlinx.serialization.json.JsonObject>) {
        for (node in nodes) {
            if (node.key in selected) out += node.payload else collect(node.children, out)
        }
    }

    fun back() {
        if (submitting) {
            showToast("解压任务正在提交或查询，请等待确认后再离开")
            return
        }
        if (path.isNotEmpty()) {
            path = path.dropLast(1)
            if (isPikPak) loadPikPakLevel(path.lastOrNull()?.key.orEmpty(), password)
        } else onClose()
    }
    BackHandler {
        if (confirmClearPending) confirmClearPending = false else back()
    }

    ArchiveContent(
        file = file,
        path = path,
        allNodes = allNodes,
        level = level,
        selected = selected,
        allSelected = allSelected,
        loading = loading,
        error = error,
        submitting = submitting,
        submitOutcomeUnknown = submitOutcomeUnknown,
        target = target,
        toast = toast,
        isPikPak = isPikPak,
        back = ::back,
        onPath = { nextPath ->
            path = nextPath
            if (isPikPak) loadPikPakLevel(nextPath.lastOrNull()?.key.orEmpty(), password)
        },
        toggleAll = ::toggleAll,
        toggle = ::toggle,
        onRetry = { load(password) },
        onPick = { showPicker = true },
        onClearPending = { confirmClearPending = true },
        onExtract = {
            if (isPikPak) {
                submitting = true
                val selectedPaths = selected.toList()
                scope.launch {
                    runCatching {
                        AppGraph.pikpakArchives.extract(
                            file = file,
                            targetParentId = target.id,
                            password = password,
                            paths = selectedPaths,
                        )
                    }.onSuccess {
                        submitting = false
                        showToast(
                            if (selectedPaths.isEmpty()) "已全部解压至「${target.name}」"
                            else "解压完成，已保存至「${target.name}」",
                        )
                    }.onFailure { err ->
                        if (err is kotlinx.coroutines.CancellationException) throw err
                        submitting = false
                        if (err is ArchivePasswordRequired) {
                            needPassword = true
                            passwordError = err.message ?: "需要压缩包密码"
                        } else {
                            showToast(err.message ?: "解压失败")
                        }
                    }
                }
            } else if (submitOutcomeUnknown) {
                showToast("上次解压结果尚未确认；请先检查目标目录，当前会话不会重复提交")
            } else {
                submitting = true
                val payloads = mutableListOf<kotlinx.serialization.json.JsonObject>()
                collect(allNodes, payloads)
                scope.launch {
                    runCatching {
                        AppGraph.archives.uncompress(
                            fileId = file.id,
                            password = password,
                            targetFileId = target.id,
                            payloads = payloads,
                            taskId = result?.taskId ?: 0L,
                        )
                    }.onSuccess {
                        submitting = false
                        submitOutcomeUnknown = false
                        showToast("解压完成，文件已保存到「${target.name}」")
                    }.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        submitting = false
                        when (error) {
                            is ArchiveSubmitPending -> {
                                submitOutcomeUnknown = true
                                showToast(error.userMessage("解压结果不明，请检查目标目录"))
                            }
                            is ArchivePasswordRequired -> {
                                needPassword = true
                                passwordError = error.userMessage("需要压缩包密码")
                            }
                            else -> showToast(error.userMessage("解压失败"))
                        }
                    }
                }
            }
        },
    )

    if (confirmClearPending) {
        OverlayDialog(
            show = true,
            title = "解除解压重复提交保护？",
            onDismissRequest = { confirmClearPending = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text("只有在刷新并检查目标目录、确认上次没有解压结果后，才解除此保护。否则再次提交可能产生重复文件。", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        modifier = Modifier.weight(1f), text = "保留保护",
                        onClick = { confirmClearPending = false },
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                    )
                    TextButton(
                        modifier = Modifier.weight(1f), text = "确认后解除",
                        onClick = {
                            if (AppGraph.archives.clearPendingUncompress(file.id)) {
                                submitOutcomeUnknown = false
                                showToast("已解除保护，请确认目标目录后再提交")
                            } else {
                                showToast("未找到待核对的解压记录")
                            }
                            confirmClearPending = false
                        },
                        colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                    )
                }
            }
        }
    }

    if (showPicker) {
        MovePickerSheet(
            fileName = file.name,
            startCrumbs = listOf(rootCrumb()),
            busy = false,
            serverError = "",
            onDismiss = { showPicker = false },
            onMove = { id ->
                target = Crumb(id, if (id == "0") "全部文件" else "已选目录")
                showPicker = false
            },
            title = "解压至",
            confirmText = "解压到这里",
        )
    }

    if (needPassword) {
        OverlayDialog(
            show = true,
            title = "请输入压缩包密码",
            onDismissRequest = { if (!submitting) needPassword = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column {
                        TextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it; passwordError = "" },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = "压缩包密码",
                            useLabelAsPlaceholder = true,
                            colors = TextFieldDefaults.textFieldColors(borderColor = if (passwordError.isNotBlank()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary),
                        )
                        if (passwordError.isNotBlank()) {
                            Spacer(Modifier.height(Space.xxs))
                            Text(passwordError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        }
                        if (error.isNotBlank()) {
                            Spacer(Modifier.height(Space.xxs))
                            Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { needPassword = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "确定",
                            enabled = passwordInput.isNotBlank(),
                            onClick = {
                                passwordError = ""
                                load(passwordInput)
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    if (submitting) {
        OverlayDialog(show = true, title = "解压中", onDismissRequest = { }) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("正在解压到「${target.name}」，请稍候…")
                }
            }
        }
    }
}

private fun countFiles(nodes: List<ArchiveNode>): Int =
    nodes.sumOf { node -> if (node.isFolder) countFiles(node.children) else 1 }

@Composable
internal fun ArchiveContent(
    file: PanFile,
    path: List<ArchiveNode>,
    allNodes: List<ArchiveNode>,
    level: List<ArchiveNode>,
    selected: Set<String>,
    allSelected: Boolean,
    loading: Boolean,
    error: String,
    submitting: Boolean,
    submitOutcomeUnknown: Boolean,
    target: Crumb,
    toast: String,
    back: () -> Unit,
    onPath: (List<ArchiveNode>) -> Unit,
    toggleAll: () -> Unit,
    toggle: (ArchiveNode) -> Unit,
    onRetry: () -> Unit,
    onPick: () -> Unit,
    onClearPending: () -> Unit,
    onExtract: () -> Unit,
    isPikPak: Boolean = false,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = if (isPikPak) "压缩包浏览" else "云解压",
            onBack = { back() },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs)) {
                Text(
                    text = if (isPikPak) "免解压浏览 · ${file.name}" else file.name,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (path.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BreadcrumbBar(
                        items = listOf(BreadcrumbItem(path = "/", text = "压缩包根目录")) +
                            path.map { BreadcrumbItem(path = it.key, text = it.name) },
                        onItemClick = { index -> onPath(path.take(index)) },
                        modifier = Modifier.weight(1f),
                    )
                    if (level.isNotEmpty()) {
                        TextButton(
                            text = if (allSelected) "取消全选" else "全选",
                            onClick = { toggleAll() },
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                                disabledColor = Color.Transparent,
                            ),
                            insideMargin = PaddingValues(Space.xxs),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                        )
                    }
                }
            } else if (level.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (isPikPak) "当前层 ${level.size} 项" else "共 ${countFiles(allNodes)} 个文件",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = if (allSelected) "取消全选" else "全选",
                        onClick = { toggleAll() },
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.primary,
                            disabledColor = Color.Transparent,
                        ),
                        insideMargin = PaddingValues(Space.xxs),
                        minWidth = 0.dp,
                        minHeight = 34.dp,
                    )
                }
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.primary,
                            ),
                            size = 26.dp,
                        )
                        Spacer(Modifier.height(Space.sm))
                        Text("正在读取压缩包…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        TextButton(
                            text = "重试",
                            onClick = onRetry,
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
                level.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("压缩包内没有可显示的文件", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                else -> LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 90.dp),
                ) {
                    items(level, key = { it.key }) { node ->
                        if (node.isFolder) {
                            ArrowPreference(
                                title = node.name,
                                summary = if (isPikPak) "文件夹 · 点击浏览" else "文件夹 · ${node.children.size} 项",
                                startAction = { Icon(MiuixSymbols.compress, null, Modifier.padding(end = Space.sm)) },
                                onClick = { onPath(path + node) },
                            )
                        } else {
                            BasicComponent(
                                title = node.name,
                                summary = formatSize(node.size),
                                startAction = {
                                    FileTypeIcon(fileName = node.name, size = 44.dp)
                                    Spacer(Modifier.width(Space.sm))
                                },
                                endActions = { SelectionCheck(node.key in selected) { toggle(node) } },
                                onClick = { toggle(node) },
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(start = Space.md + 44.dp + Space.sm, end = Space.md),
                            thickness = Control.hairline,
                            color = MiuixTheme.colorScheme.dividerLine,
                        )
                    }
                }
            }

            if (!loading && error.isEmpty() && level.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm)) {
                    if (submitOutcomeUnknown) {
                        Text("上次解压结果不明。请先检查目标目录；当前压缩包会话已禁用再次提交。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                        TextButton(
                            text = "已核对目标目录，解除保护…", onClick = onClearPending,
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                        )
                    }
                    ArrowPreference(
                        title = "解压至",
                        summary = target.name,
                        startAction = { Icon(MiuixSymbols.compress, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                        endActions = { Text("选择目录", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = onPick,
                        enabled = !submitting && !submitOutcomeUnknown,
                    )
                    TextButton(
                        text = when {
                            submitting -> "解压中…"
                            submitOutcomeUnknown -> "结果待核对"
                            selected.isEmpty() && isPikPak -> "全部解压"
                            selected.isEmpty() -> "请勾选要解压的文件"
                            else -> "解压 ${selected.size} 项"
                        },
                        onClick = onExtract,
                        modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                        enabled = !submitting && !submitOutcomeUnknown && (isPikPak || selected.isNotEmpty()),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 8.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp))
        }
    }
}
