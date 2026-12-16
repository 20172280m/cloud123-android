package com.cloud123.app.ui.share

import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.unit.DpSize
import com.cloud123.app.ui.components.CloudSearch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.parseSharedLink
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * 他人分享转存：粘贴/识别 123 分享链接 → 浏览分享目录 → 勾选内容 → 转存到我的云盘根目录。
 * 目录与转存参数对齐鸿蒙 SharedLinkPage / SharedLinkRepository。
 */
@Composable
fun SharedLinkScreen(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var input by remember { mutableStateOf("") }
    var ref by remember { mutableStateOf<SharedLinkRef?>(null) }
    var info by remember { mutableStateOf<com.cloud123.app.data.SharedLinkInfo?>(null) }
    var pwdRequired by remember { mutableStateOf(false) }
    var pwdInput by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<SharedLinkFile>>(emptyList()) }
    val crumbs = remember { mutableStateListOf<Pair<Long, String>>(0L to "分享根目录") }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchNext by remember { mutableStateOf("-1") }
    var browseSnapshot by remember { mutableStateOf<List<SharedLinkFile>>(emptyList()) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerLoading by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf("") }
    var pickerFolders by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var saveTarget by remember { mutableStateOf(0L) }
    val pickerCrumbs = remember { mutableStateListOf<Pair<Long, String>>(Pair(0L, "全部文件")) }
    val selected = remember { mutableStateListOf<String>() }

    var requestVersion by remember { mutableStateOf(0) }
    var pickerVersion by remember { mutableStateOf(0) }
    fun load(target: SharedLinkRef, parentId: Long) {
        val version = ++requestVersion
        selected.clear()
        files = emptyList()
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.sharedLinks.listAll(target, parentId) }
                .onSuccess { if (version == requestVersion) files = it }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version != requestVersion) return@onFailure
                    if (info?.hasPwd == true && target.sharePwd.isNotEmpty() &&
                        (it.message.orEmpty().contains("提取码") || it.message.orEmpty().contains("密码"))) {
                        ref = target.copy(sharePwd = "")
                        pwdRequired = true
                        toast = it.message ?: "提取码错误"
                    } else {
                        error = it.message ?: "打开分享失败"
                    }
                }
            if (version == requestVersion) loading = false
        }
    }

    fun openLink(text: String) {
        val parsed = parseSharedLink(text)
        if (parsed == null) {
            error = "未识别到 123 云盘分享链接"
            return
        }
        val version = ++requestVersion
        searchMode = false; searchQuery = ""; searchNext = "-1"
        files = emptyList()
        ref = parsed
        info = null
        pwdRequired = false
        pwdInput = ""
        selected.clear()
        crumbs.clear()
        crumbs.add(Pair(0L, "分享根目录"))
        loading = true
        scope.launch {
            runCatching { AppGraph.sharedLinks.info(parsed) }
                .onSuccess { loaded ->
                    if (version != requestVersion) return@onSuccess
                    info = loaded
                    when {
                        loaded.expired -> {
                            error = "分享已过期"
                            loading = false
                        }
                        loaded.hasPwd && parsed.sharePwd.isEmpty() -> {
                            pwdRequired = true
                            loading = false
                        }
                        else -> load(parsed, 0)
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version != requestVersion) return@onFailure
                    error = it.message ?: "分享不存在或已失效"
                    loading = false
                }
        }
    }

    fun enterSearch(query: String) {
        val target = ref ?: return
        if (query.isBlank()) return
        val version = ++requestVersion
        if (!searchMode) browseSnapshot = files
        searchMode = true
        searchQuery = query
        searchNext = "-1"
        selected.clear()
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.sharedLinks.searchAll(target, query) }
                .onSuccess {
                    if (version != requestVersion) return@onSuccess
                    files = it
                    searchNext = "-1"
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version == requestVersion) error = it.message ?: "搜索失败"
                }
            if (version == requestVersion) loading = false
        }
    }

    fun exitSearch() {
        searchMode = false
        searchQuery = ""
        searchNext = "-1"
        val target = ref
        if (target != null) {
            // 取消搜索后按当前面包屑重新拉目录，避免沿用搜索前的旧快照（含返回时的并发响应）。
            load(target, crumbs.lastOrNull()?.first ?: 0L)
        } else {
            files = browseSnapshot
        }
    }

    fun loadPicker(parentId: Long) {
        val version = ++pickerVersion
        pickerFolders = emptyList()
        pickerError = ""
        pickerLoading = true
        scope.launch {
            runCatching { AppGraph.files.listAll(parentId.toString()).filter { it.isFolder } }
                .onSuccess { if (version == pickerVersion) pickerFolders = it }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version == pickerVersion) pickerError = it.message ?: "加载目录失败"
                }
            if (version == pickerVersion) pickerLoading = false
        }
    }

    fun save() {
        if (saving) return
        val target = ref ?: return
        val picked = files.filter { it.id in selected }
        if (picked.isEmpty()) {
            toast = "请先选择要转存的内容"
            return
        }
        saving = true
        scope.launch {
            runCatching {
                val taskId = AppGraph.sharedLinks.save(target, picked, saveTarget)
                AppGraph.sharedLinks.awaitSave(taskId)
            }.onSuccess {
                toast = "已转存 ${picked.size} 项到我的云盘"
                selected.clear()
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                toast = if (it is com.cloud123.app.data.SaveResultPending) it.message.orEmpty() else "转存失败：" + (it.message ?: "请重试")
            }
            saving = false
        }
    }

    BackHandler {
        if (searchMode) {
            exitSearch()
        } else if (crumbs.size > 1) {
            crumbs.removeAt(crumbs.lastIndex)
            ref?.let { load(it, crumbs.last().first) }
        } else {
            onClose()
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        SharedLinkContent(
            input = input,
            hasLink = ref != null,
            crumbs = crumbs,
            files = files,
            selected = selected,
            info = info,
            searchMode = searchMode,
            searchQuery = searchQuery,
            pwdRequired = pwdRequired,
            pwdInput = pwdInput,
            saving = saving,
            loading = loading,
            error = error,
            onClose = onClose,
            onRefresh = { ref?.let { load(it, crumbs.last().first) } },
            onInput = { input = it },
            onPaste = {
                val text = clipboard.getText()?.text.orEmpty()
                input = text
                if (text.isNotEmpty()) openLink(text)
            },
            onOpen = { openLink(input) },
            onCrumb = jump@{ index ->
                val crumb = crumbs.getOrNull(index) ?: return@jump
                while (crumbs.size > index + 1) crumbs.removeAt(crumbs.lastIndex)
                ref?.let { load(it, crumb.first) }
            },
            onSearchQuery = { searchQuery = it },
            onSearch = ::enterSearch,
            onExitSearch = { searchQuery = ""; exitSearch() },
            onPassword = { pwdInput = it },
            onUnlock = unlock@{
                val base = ref ?: return@unlock
                if (pwdInput.isBlank()) {
                    toast = "请输入提取码"
                    return@unlock
                }
                val next = base.copy(sharePwd = pwdInput.trim())
                ref = next
                pwdRequired = false
                load(next, 0)
            },
            onCheck = { file -> if (file.id in selected) selected.remove(file.id) else selected.add(file.id) },
            onFolder = { file ->
                if (searchMode) { searchMode = false; searchNext = "-1"; searchQuery = "" }
                crumbs.add(Pair(file.id.toLongOrNull() ?: 0L, file.name))
                ref?.let { load(it, file.id.toLongOrNull() ?: 0L) }
            },
            onSelectAll = {
                if (selected.size == files.size) selected.clear()
                else {
                    selected.clear()
                    selected.addAll(files.map { it.id })
                }
            },
            onSave = {
                if (selected.isEmpty()) toast = "请先选择要转存的内容"
                else {
                    pickerOpen = true
                    // 目标面包屑与实际加载目录必须一致；重新进入从根选择，不能错存旧目录。
                    pickerCrumbs.clear(); pickerCrumbs.add(0L to "全部文件")
                    loadPicker(0)
                }
            },
        )

        if (pickerOpen) {
            AppSheet(onDismiss = { if (!saving) pickerOpen = false }, allowDismiss = !saving) {
                Text("选择转存位置", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                Spacer(Modifier.height(Space.sm))
                BreadcrumbBar(
                    items = pickerCrumbs.map { BreadcrumbItem(path = it.first.toString(), text = it.second) },
                    onItemClick = { index ->
                        val crumb = pickerCrumbs.getOrNull(index) ?: return@BreadcrumbBar
                        while (pickerCrumbs.size > index + 1) pickerCrumbs.removeAt(pickerCrumbs.lastIndex)
                        loadPicker(crumb.first)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Space.xs))
                if (pickerError.isNotEmpty()) {
                    Text(pickerError, color = MiuixTheme.colorScheme.error)
                    TextButton(
                        text = "重试",
                        onClick = { loadPicker(pickerCrumbs.last().first) },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
                if (pickerLoading) {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.primary,
                            ),
                        )
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(pickerFolders, key = { it.id }) { folder ->
                            ArrowPreference(
                                title = folder.name,
                                startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                                onClick = {
                                    val id = folder.id.toLongOrNull() ?: 0L
                                    pickerCrumbs.add(Pair(id, folder.name))
                                    loadPicker(id)
                                },
                            )
                            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Button(
                    onClick = {
                        saveTarget = pickerCrumbs.last().first
                        pickerOpen = false
                        save()
                    },
                    enabled = !saving && !pickerLoading && pickerError.isEmpty(),
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(if (saving) "正在转存…" else "转存到这里", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }

        if (toast.isNotEmpty()) {
            LaunchedEffect(toast) {
                kotlinx.coroutines.delay(2200)
                toast = ""
            }
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
        }
    }
}

@Composable
private fun SharedFileRow(
    file: SharedLinkFile,
    checked: Boolean,
    onCheck: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    BasicComponent(
        title = file.name,
        summary = if (file.isFolder) null else formatSharedSize(file.size),
        startAction = {
            Checkbox(state = ToggleableState(checked), onClick = { onCheck() })
            Icon(
                imageVector = if (file.isFolder) MiuixSymbols.folder else MiuixSymbols.file,
                contentDescription = null,
                modifier = Modifier.padding(horizontal = Space.sm),
                tint = if (file.isFolder) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        },
        onClick = { onOpen?.invoke() ?: onCheck() },
    )
}

private fun formatSharedSize(size: Long): String {
    if (size <= 0) return "—"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = size.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return if (index == 0) "${size}B" else String.format(java.util.Locale.US, "%.1f%s", value, units[index])
}

@Composable
internal fun SharedLinkContent(
    input: String,
    hasLink: Boolean,
    crumbs: List<Pair<Long, String>>,
    files: List<SharedLinkFile>,
    selected: List<String>,
    info: SharedLinkInfo?,
    searchMode: Boolean,
    searchQuery: String,
    pwdRequired: Boolean,
    pwdInput: String,
    saving: Boolean,
    loading: Boolean,
    error: String,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onInput: (String) -> Unit,
    onPaste: () -> Unit,
    onOpen: () -> Unit,
    onCrumb: (Int) -> Unit,
    onSearchQuery: (String) -> Unit,
    onSearch: (String) -> Unit,
    onExitSearch: () -> Unit,
    onPassword: (String) -> Unit,
    onUnlock: () -> Unit,
    onCheck: (SharedLinkFile) -> Unit,
    onFolder: (SharedLinkFile) -> Unit,
    onSelectAll: () -> Unit,
    onSave: () -> Unit,
) {
    PageScaffold(
        title = "转存分享",
        onBack = onClose,
        actions = {
            if (hasLink) {
                PageIconButton(onClick = onRefresh) {
                    Icon(MiuixSymbols.refresh, "刷新", Modifier.size(23.dp))
                }
            }
        },
    ) {

        if (!hasLink) {
            Column(Modifier.padding(horizontal = Space.md, vertical = Space.sm)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(horizontal = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextField(
                        value = input,
                        onValueChange = onInput,
                        modifier = Modifier.weight(1f),
                        label = "粘贴 123 分享链接",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        insideMargin = DpSize(12.dp, 10.dp),
                        textStyle = TextStyle(fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                    IconButton(
                        onClick = onPaste,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            MiuixSymbols.paste,
                            contentDescription = "粘贴",
                            modifier = Modifier.size(36.dp).padding(6.dp),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Button(
                    onClick = onOpen,
                    enabled = input.isNotBlank() && !loading,
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(if (loading) "正在打开…" else "打开分享", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                }
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(Space.sm))
                    Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                }
            }
        } else {
            if (!searchMode) {
                BreadcrumbBar(
                    items = crumbs.map { BreadcrumbItem(path = it.first.toString(), text = it.second) },
                    onItemClick = onCrumb,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                )
            }

            info?.let { meta ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = meta.shareName.ifEmpty { "分享内容" },
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (meta.sharerName.isNotEmpty()) {
                        Text(meta.sharerName, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }

            if (!pwdRequired) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        CloudSearch(searchQuery, onSearchQuery, "搜索分享内容", onSearch = onSearch)
                    }
                    if (searchMode || searchQuery.isNotEmpty()) {
                        TextButton(text = "取消", onClick = onExitSearch)
                    } else {
                        TextButton(text = "搜索", onClick = { onSearch(searchQuery) })
                    }
                }
            }

            if (pwdRequired) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("请输入提取码", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(Space.sm))
                    TextField(
                        value = pwdInput,
                        onValueChange = onPassword,
                        modifier = Modifier.fillMaxWidth(0.8f),
                        label = "提取码",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        insideMargin = DpSize(12.dp, 10.dp),
                        textStyle = TextStyle(fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurface),
                    )
                    Spacer(Modifier.height(Space.sm))
                    Button(
                        onClick = onUnlock,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text("打开分享", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            } else when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                }
                error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
                }
                files.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("分享内容为空", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(files, key = { it.id }) { file ->
                        SharedFileRow(
                            file = file,
                            checked = file.id in selected,
                            onCheck = { onCheck(file) },
                            onOpen = if (file.isFolder) {
                                { onFolder(file) }
                            } else null,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 52.dp, end = Space.md),
                            thickness = Control.hairline,
                            color = MiuixTheme.colorScheme.dividerLine,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = if (selected.isEmpty()) "全选" else "已选 ${selected.size} 项",
                    onClick = onSelectAll,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(6.dp),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onSave,
                    enabled = !saving && selected.isNotEmpty(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(if (saving) "正在转存…" else "转存到我的云盘", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}
