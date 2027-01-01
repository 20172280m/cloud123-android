package com.cloud123.app.ui.pan115

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.*
import com.cloud123.app.ui.components.FileRowThumb
import com.cloud123.app.ui.components.FullScreenLayer
import com.cloud123.app.ui.files.FileMetadata
import com.cloud123.app.ui.files.Pan115PinnedCorner
import com.cloud123.app.ui.resource.HgemeCompactSearchInput
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class PickerOrder(val label: String, val key: SortKey, val asc: Boolean) {
    NAME("A→Z", SortKey.NAME, true), NEW("新→旧", SortKey.CREATED, false), SMALL("小→大", SortKey.SIZE, true),
    REVERSE("Z→A", SortKey.NAME, false), OLD("旧→新", SortKey.CREATED, true), LARGE("大→小", SortKey.SIZE, false),
}
private val filters = listOf(null, FileTypeFilter.AUDIO, FileTypeFilter.DOCUMENT, FileTypeFilter.BOOK,
    FileTypeFilter.VIDEO, FileTypeFilter.IMAGE, FileTypeFilter.APPLICATION, FileTypeFilter.ARCHIVE, FileTypeFilter.OTHER)
private data class PickerOptions(
    val grid: Boolean = false, val order: PickerOrder = PickerOrder.NAME,
    val filter: FileTypeFilter? = null, val foldersFirst: Boolean = true,
)
internal data class PickerQuery(
    val parent: String, val keyword: String, val key: SortKey, val ascending: Boolean,
    val filter: FileTypeFilter?, val foldersFirst: Boolean,
)

internal fun togglePickerSelection(current: Map<String, PanFile>, rows: List<PanFile>): Map<String, PanFile> {
    val group = rows.associateBy { it.id }
    return if (group.keys.all(current::containsKey)) current - group.keys else current + group
}

@Composable
internal fun Pan115PickFilesSheet(
    title: String, folderOnly: Boolean, onDismiss: () -> Unit,
    onConfirmFiles: (List<PanFile>) -> Unit, onConfirmFolder: (String) -> Unit,
    load: suspend (PickerQuery, Int) -> FilePage = { q, page ->
        AppGraph.pan115Files.listForPicker(q.parent, page, q.key, q.ascending, q.filter, q.keyword, q.foldersFirst)
    },
    readHidden: suspend () -> Boolean = { AppGraph.pan115Files.hiddenMode() },
    setHidden: suspend (Boolean, String) -> Unit = { show, key -> AppGraph.pan115Files.changeHiddenMode(show, key) },
) {
    var path by remember { mutableStateOf(listOf(rootCrumb())) }
    var selected by remember { mutableStateOf<Map<String, PanFile>>(emptyMap()) }
    var options by remember { mutableStateOf(PickerOptions()) }
    var search by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var changingHidden by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf(false) }
    val current = path.last()
    val query = PickerQuery(current.id, keyword, options.order.key, options.order.asc,
        if (folderOnly) FileTypeFilter.FOLDER else options.filter, options.foldersFirst)
    var rows by remember(query, revision) { mutableStateOf<List<PanFile>>(emptyList()) }
    var manualNext by remember(query, revision) { mutableStateOf(false) }
    var next by remember(query, revision) { mutableIntStateOf(1) }
    var error by remember(query, revision) { mutableStateOf("") }
    var loading by remember(query, revision) { mutableStateOf(true) }
    var fetchAll by remember(query, revision) { mutableStateOf(false) }
    var request by remember(query, revision) { mutableIntStateOf(0) }
    val pending = input.trim() != keyword
    val shown = when { review -> selected.values.toList(); pending -> emptyList(); else -> rows }
    val all = next == 0 && shown.isNotEmpty() && shown.all { it.id in selected }
    val state = rememberLazyGridState()
    fun closeSearch() { search = false; input = ""; keyword = "" }
    fun back() {
        when {
            more -> if (!changingHidden) more = false
            fetchAll -> { fetchAll = false; loading = false; manualNext = true }
            review -> review = false
            search -> closeSearch()
            path.size > 1 -> path = path.dropLast(1)
            else -> onDismiss()
        }
    }
    LaunchedEffect(input) {
        if (input.isNotBlank()) delay(320)
        keyword = input.trim()
    }
    LaunchedEffect(query, revision, review) { state.scrollToItem(0) }
    LaunchedEffect(query, revision, request, fetchAll) {
        if (!loading && !fetchAll) return@LaunchedEffect
        error = ""
        try {
            val accumulated = rows.associateByTo(linkedMapOf()) { it.id }
            manualNext = false
            while (next > 0) {
                val page = load(query, next)
                ensureActive()
                val before = accumulated.size
                page.files.filter { !folderOnly || it.isFolder }.forEach { accumulated[it.id] = it }
                check(!page.hasMore || (page.nextPage > next && (page.files.isEmpty() || accumulated.size > before))) {
                    "115 返回重复分页，请重试"
                }
                manualNext = page.filteredWindowEmpty || page.files.isEmpty()
                next = if (page.hasMore) page.nextPage else 0
                rows = accumulated.values.toList()
                if (!fetchAll) break
            }
            if (fetchAll) selected = selected + accumulated
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.userMessage("读取 115 目录失败") }
        loading = false
        fetchAll = false
    }
    FullScreenLayer(onClose = ::back) {
        val colors = MiuixTheme.colorScheme
        val dark = colors.background.luminance() < 0.45f
        val bg = colors.surface
        val focus = LocalFocusManager.current
        Box(Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PickerIcon(MiuixSymbols.back, "返回", ::back)
                    if (folderOnly) Text("选择转存目录", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    if (!folderOnly) {
                        val ready = !pending && !loading && (shown.isNotEmpty() || (next > 0 && error.isBlank()))
                        val action = when { review -> "清空"; fetchAll -> "停止"; all -> "取消全选"; else -> "全选" }
                        Text(action, Modifier.clickable(enabled = ready || fetchAll || review) {
                            when {
                                review -> { selected = emptyMap(); review = false }
                                fetchAll -> { fetchAll = false; loading = false; manualNext = true }
                                next > 0 -> { fetchAll = true; loading = true }
                                else -> selected = togglePickerSelection(selected, shown)
                            }
                        }.padding(horizontal = 9.dp, vertical = 14.dp), fontSize = 15.sp,
                            color = if (ready || fetchAll || review) colors.onSurface else colors.onSurfaceVariantSummary)
                    }
                    val enabled = if (folderOnly) !loading && error.isEmpty() && !search else selected.isNotEmpty() && !fetchAll && !pending
                    Text(if (selected.isEmpty()) "确定" else "确定(" + selected.size + ")",
                        Modifier.clickable(enabled = enabled) {
                            if (folderOnly) onConfirmFolder(current.id) else onConfirmFiles(selected.values.toList())
                        }.padding(horizontal = 10.dp, vertical = 12.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium,
                        color = if (enabled) colors.primary else colors.onSurfaceVariantSummary)
                    if (!review) {
                        PickerIcon(if (search) MiuixSymbols.close1 else MiuixSymbols.search, if (search) "关闭搜索" else "搜索", {
                            if (search) closeSearch() else search = true
                        })
                        PickerIcon(MiuixSymbols.more, "更多", { focus.clearFocus(); more = true })
                    }
                }
                if (folderOnly) Text(title, Modifier.padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                if (search && !review) HgemeCompactSearchInput(
                    value = input, onValueChange = { input = it }, onClear = { input = "" },
                    placeholder = if (folderOnly) "搜索目标文件夹" else "搜索 115 文件或文件夹",
                    onSearch = { keyword = input.trim(); focus.clearFocus() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val scroll = rememberScrollState()
                    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                    Row(Modifier.weight(1f).horizontalScroll(scroll)) {
                        if (!review) path.forEachIndexed { index, crumb ->
                            Text((if (index > 0) "  /  " else "") + crumb.name,
                                Modifier.clickable { path = path.take(index + 1); closeSearch() }.padding(vertical = 9.dp),
                                fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
                        } else Text("已选文件", Modifier.padding(vertical = 9.dp), fontSize = 14.sp)
                    }
                    if (options.filter != null && !review) Text(options.filter!!.label + " ×", Modifier.clickable {
                        options = options.copy(filter = null)
                    }.padding(horizontal = 8.dp, vertical = 10.dp), color = colors.primary, fontSize = 13.sp)
                    if (selected.isNotEmpty() && !fetchAll) Text(if (review) "继续选择" else "查看已选 ›",
                        Modifier.clickable { review = !review }.padding(8.dp), fontSize = 13.sp, color = colors.primary)
                }
                LazyVerticalGrid(columns = GridCells.Fixed(if (options.grid) 3 else 1), state = state,
                    modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 14.dp)) {
                    items(shown, key = { it.id }) { file ->
                        val toggle = {
                            selected = togglePickerSelection(selected, listOf(file))
                            if (selected.isEmpty()) review = false
                        }
                        PickerFile(file, options.grid, !folderOnly, file.id in selected, !fetchAll, toggle) {
                            if (file.isFolder && !review) {
                                path = path + Crumb(file.id, file.name)
                                closeSearch()
                            } else toggle()
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            when {
                                review -> Unit
                                loading || pending -> if (fetchAll) Text("正在读取全部文件 · " + rows.size) else CircularProgressIndicator(size = 24.dp)
                                error.isNotEmpty() -> Text("$error  ·  点击重试", Modifier.clickable { loading = true; request++ }.padding(12.dp), color = colors.error)
                                next > 0 -> {
                                    if (!manualNext) LaunchedEffect(next) { loading = true; request++ }
                                    else Text("继续查找", Modifier.clickable { loading = true; request++ }.padding(12.dp), color = colors.primary)
                                }
                                rows.isEmpty() -> Text(if (keyword.isEmpty() && options.filter == null) "当前目录为空" else "没有符合条件的文件", color = colors.onSurfaceVariantSummary)
                            }
                        }
                    }
                }
            }
            if (more) PickerSettings(options, folderOnly, dark, readHidden, setHidden,
                onHiddenChanged = { selected = emptyMap(); path = listOf(rootCrumb()); closeSearch(); revision++ },
                onBusy = { changingHidden = it }, onChange = { options = it }, onClose = ::back)
        }
    }
}

@Composable
private fun PickerIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(23.dp), tint = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun PickerFile(file: PanFile, grid: Boolean, selectable: Boolean, checked: Boolean, enabled: Boolean,
    onToggle: () -> Unit, onOpen: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val meta = remember(file) {
        listOfNotNull(if (file.isFolder) null else formatSize(file.size),
            file.modifiedAt.takeIf { it > 0L }?.let { formatShortDateTime(it) }).joinToString("  ·  ")
    }
    val check: @Composable () -> Unit = {
        if (selectable) Box(Modifier.size(46.dp).semantics { contentDescription = "选择 " + file.name }
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() }),
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(21.dp).clip(CircleShape).background(if (checked) colors.primary else Color.Transparent)
                .border(2.5.dp, if (checked) colors.primary else colors.onSurface.copy(alpha = 0.82f), CircleShape), contentAlignment = Alignment.Center) {
                if (checked) Icon(MiuixSymbols.ok, null, Modifier.size(14.dp), tint = colors.onPrimary)
            }
        }
    }
    val thumb: @Composable () -> Unit = {
        val size = if (grid) 58.dp else 52.dp
        if (file.isFolder) Icon(MiuixSymbols.folderFill, "文件夹", Modifier.size(size), tint = Color(0xFFFFC94D))
        else FileRowThumb(file, size)
    }
    Box(Modifier.fillMaxWidth().background(if (checked) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
        .clickable(enabled = enabled, onClick = onOpen)) {
        if (grid) {
            Column(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp, start = 6.dp, end = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                thumb()
                FileMetadata(file.cloudStarred) { Text(file.name, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (!file.isFolder) Text(formatSize(file.size), color = colors.onSurfaceVariantSummary, fontSize = 11.sp)
            }
            Box(Modifier.align(Alignment.TopEnd)) { check() }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = if (selectable) 5.dp else 15.dp), verticalAlignment = Alignment.CenterVertically) {
                check()
                Spacer(Modifier.width(7.dp))
                thumb()
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 9.dp)) {
                    Text(file.name, fontSize = 17.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
                    Spacer(Modifier.height(4.dp))
                    FileMetadata(file.cloudStarred) { Text(meta, fontSize = 12.sp, color = colors.onSurfaceVariantSummary, maxLines = 1) }
                }
            }
            HorizontalDivider(Modifier.align(Alignment.BottomStart).padding(start = if (selectable) 126.dp else 90.dp),
                thickness = 0.5.dp, color = colors.onSurface.copy(alpha = 0.11f))
        }
        if (file.cloudPinned) Pan115PinnedCorner(Modifier.align(Alignment.TopStart).padding(start = if (grid || !selectable) 0.dp else 43.dp))
    }
}

@Composable
private fun PickerSettings(
    options: PickerOptions, folderOnly: Boolean, dark: Boolean, readHidden: suspend () -> Boolean,
    setHidden: suspend (Boolean, String) -> Unit, onHiddenChanged: () -> Unit,
    onBusy: (Boolean) -> Unit, onChange: (PickerOptions) -> Unit, onClose: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val panel = if (dark) colors.surfaceContainer else colors.surface
    val tile = colors.secondaryContainer
    val scope = rememberCoroutineScope()
    var hidden by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        busy = true
        error = ""
        try { hidden = readHidden() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.userMessage("无法获取隐藏模式") }
        finally { busy = false }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(ask, scroll.maxValue) { if (ask) scroll.scrollTo(scroll.maxValue) }
    val line = colors.onSurface.copy(alpha = 0.1f)
    val sub = colors.onSurface.copy(alpha = 0.8f)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)).clickable(onClick = onClose))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)).background(panel)
        .clickable(interactionSource = null, indication = null) {}.padding(horizontal = 21.dp)) {
        Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
            Text("更多", fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.align(Alignment.CenterEnd)) { PickerIcon(MiuixSymbols.close1, "关闭更多", onClose) }
        }
        Column(Modifier.verticalScroll(scroll).padding(bottom = 18.dp)) {
            Text("视图设置", fontSize = 14.sp, color = sub, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(13.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tile).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("视图模式", fontSize = 13.sp, color = sub)
                Spacer(Modifier.height(7.dp))
                Row(Modifier.clip(RoundedCornerShape(5.dp)).border(1.dp, line, RoundedCornerShape(5.dp))) {
                    listOf(false, true).forEach { grid ->
                        val selected = options.grid == grid
                        Box(Modifier.size(52.dp, 46.dp).background(if (selected) colors.primary else tile)
                            .clickable { onChange(options.copy(grid = grid)) }, contentAlignment = Alignment.Center) {
                            Icon(if (grid) MiuixSymbols.gridView else MiuixSymbols.listView, if (grid) "网格视图" else "列表视图",
                                Modifier.size(21.dp), tint = if (selected) colors.onPrimary else colors.onSurface)
                        }
                    }
                }
            }
            @Composable fun heading(label: String) {
                HorizontalDivider(Modifier.padding(vertical = 18.dp), thickness = 0.5.dp, color = line)
                Text(label, fontSize = 14.sp, color = sub, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
            }
            heading("文件排序")
            PickerOrder.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { order ->
                        val active = options.order == order
                        Choice(Modifier.weight(1f), tile, active, order.label, if (active) MiuixSymbols.sort1 else null) {
                            onChange(options.copy(order = order))
                        }
                    }
                }
            }
            if (!folderOnly) {
                heading("文件筛选")
                filters.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { type ->
                            val icon = when (type) {
                                FileTypeFilter.AUDIO -> MiuixSymbols.earphones
                                FileTypeFilter.DOCUMENT -> MiuixSymbols.document
                                FileTypeFilter.BOOK -> MiuixSymbols.notes
                                FileTypeFilter.VIDEO -> MiuixSymbols.movie
                                FileTypeFilter.IMAGE -> MiuixSymbols.image
                                FileTypeFilter.APPLICATION -> MiuixSymbols.appData
                                FileTypeFilter.ARCHIVE -> MiuixSymbols.compress
                                FileTypeFilter.OTHER -> MiuixSymbols.gridView
                                else -> MiuixSymbols.folderFill
                            }
                            val label = if (type == FileTypeFilter.APPLICATION) "应用" else type?.label ?: "全部"
                            Choice(Modifier.weight(1f), tile, options.filter == type, label, icon) { onChange(options.copy(filter = type)) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("隐藏模式", Modifier.weight(1f), fontSize = 16.sp)
                if (busy) CircularProgressIndicator(size = 22.dp)
                else if (hidden == null) TextButton(text = "重试", onClick = { attempt++ })
                else Switch(checked = hidden == true, onCheckedChange = { ask = !ask; key = ""; error = "" })
            }
            if (ask) {
                val enable = hidden == false
                Text("此设置影响整个 115 账号，切换后会清空已选并返回根目录。", fontSize = 13.sp, color = sub)
                if (enable) TextField(value = key, onValueChange = { key = it.filter { c -> c in '0'..'9' }.take(6) },
                    label = "115 安全密钥（6 位）", singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(text = "取消", onClick = { ask = false; key = ""; error = "" }, enabled = !busy)
                    TextButton(text = if (enable) "确认开启" else "确认关闭", enabled = !busy && (!enable || key.length == 6), onClick = {
                        busy = true
                        onBusy(true)
                        scope.launch {
                            try {
                                setHidden(enable, key)
                                hidden = enable
                                error = ""
                                ask = false
                                onHiddenChanged()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = e.userMessage("隐藏模式切换失败") }
                            finally { key = ""; busy = false; onBusy(false) }
                        }
                    })
                }
            }
            if (error.isNotEmpty()) Text(error, fontSize = 13.sp, color = colors.error)
            if (!folderOnly) Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("文件夹置顶", Modifier.weight(1f), fontSize = 16.sp)
                Switch(checked = options.foldersFirst, onCheckedChange = { onChange(options.copy(foldersFirst = it)) })
            }
        }
    }
}

@Composable
private fun Choice(modifier: Modifier, tile: Color, active: Boolean, label: String, icon: ImageVector?, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val foreground = if (active) colors.onPrimary else colors.onSurface.copy(alpha = 0.82f)
    Row(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(5.dp)).background(if (active) colors.primary else tile)
        .clickable(onClick = onClick).padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(15.dp), tint = foreground)
            Spacer(Modifier.width(5.dp))
        }
        Text(label, fontSize = 13.sp, color = foreground)
    }
}
