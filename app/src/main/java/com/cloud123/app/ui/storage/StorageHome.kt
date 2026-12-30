package com.cloud123.app.ui.storage

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.core.*
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.UserProfile
import com.cloud123.app.ui.components.TopBarProviderSwitcher
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.mine.MineViewModel
import com.cloud123.app.ui.theme.MiuixSymbols as S
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal enum class StoragePage(val title: String) { HOME("网盘"), TRANSFER("传输"), SHARES("分享"), FILES("全部文件") }

internal data class OpenedFile(val file: PanFile, val opened: Long)

// 仅保留本次运行的最近记录，预览和下载地址不写入偏好设置。
internal object RecentFiles {
    private var owner by mutableStateOf("")
    private var items by mutableStateOf<List<OpenedFile>>(emptyList())
    fun list() = if (owner == AccountStorage.namespace) items else emptyList()
    fun record(file: PanFile) {
        if (file.isFolder || file.trashed) return
        items = listOf(OpenedFile(file, System.currentTimeMillis())) + list().filterNot { it.file.id == file.id }.take(19)
        owner = AccountStorage.namespace
    }
    fun remove(id: String) { items = items.filterNot { it.file.id == id } }
    fun clear() { items = emptyList() }
}

private enum class Shortcut(val title: String, val symbol: ImageVector, val color: Color, val route: String) {
    OFFLINE("离线下载", S.cloudFill, Color(0xff377bff), "addOffline"),
    UPLOAD("上传文件", S.uploadCloud, Color(0xff00b99c), "addUpload"),
    SAVE("链接转存", S.link, Color(0xff8963fb), "sharedLink"),
    STARRED("星标文件", S.starFill, Color(0xffffab21), "pan115Starred"),
    FAVORITE("我的收藏", S.starFill, Color(0xffffab21), "favorites"),
    DOWNLOAD("已下载", S.download, Color(0xff438bff), "downloads"),
    HISTORY("播放记录", S.play, Color(0xffff5267), "playbackHistory"),
    SORT("媒体整理", S.folderFill, Color(0xff4b87ff), "organizeSettings"),
    TRASH("回收站", S.delete, Color(0xff8495ae), "trash"),
    MUSIC("音乐", S.music1, Color(0xffe86193), "music"),
    TAGS("我的标签", S.tags, Color(0xff5b7cef), "tags"),
    CLEAN("空间清理", S.visionSpark, Color(0xff21adaa), "storageCleanup"),
    SHARE("分享管理", S.share, Color(0xff6285ed), "shares"),
}

private val ink @Composable get() = MiuixTheme.colorScheme.onSurface
private val muted @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private val panel @Composable get() = if (ink.luminance() > .45f) Color(0xff1d1e22) else Color.White
private val cardShape = RoundedCornerShape(21.dp)

@Composable
internal fun StorageHome(
    onPan115Filter: (FileTypeFilter) -> Unit,
    page: StoragePage, active: Boolean, bottom: Dp, safeBox: Boolean, topRequest: Int,
    onPage: (StoragePage) -> Unit, onRoute: (String) -> Unit, onOpen: (PanFile) -> Unit,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val provider = AppGraph.provider.current
    val prefs = remember { context.getSharedPreferences("yunhe_storage_home", 0) }
    var warm by remember { mutableStateOf(prefs.getBoolean("warm", false)) }
    var showRecent by remember { mutableStateOf(prefs.getBoolean("recent", true)) }
    var sheet by remember { mutableStateOf("") }
    var downloads by remember { mutableIntStateOf(0) }
    val uploads by remember { derivedStateOf { AppGraph.uploads.tasks.count { it.active } } }
    val currentDownloads = AppGraph.downloads
    LaunchedEffect(active, currentDownloads, page) {
        while (active) {
            downloads = runCatching { currentDownloads.snapshots().count { it.running } }.getOrDefault(0)
            delay(if (downloads > 0) 2000 else 5000)
        }
    }
    val accent by animateColorAsState(if (warm) Color(0xffbe8635) else Color(0xff397eff))
    val scroll = rememberScrollState()
    LaunchedEffect(topRequest) { if (topRequest > 0) scroll.animateScrollTo(0) }
    val options = remember(provider) {
        Shortcut.entries.filter { (it != Shortcut.OFFLINE || provider.supportsCloudOffline) &&
            (it != Shortcut.STARRED || provider == CloudProvider.PAN115) }
            .sortedBy { it == Shortcut.FAVORITE && provider == CloudProvider.PAN115 }
    }
    val prefKey = "tools_" + provider.id
    var tools by remember(provider) { mutableStateOf(prefs.getString(prefKey, null)?.split(',')?.mapNotNull { value ->
        options.find { it.name == value }
    }?.distinct()?.take(8)?.takeIf { it.isNotEmpty() } ?: options.take(8)) }
    fun setTools(list: List<Shortcut>) {
        tools = list
        prefs.edit().putString(prefKey, list.joinToString(",") { it.name }).apply()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TopBarProviderSwitcher() }
            HeaderButton(S.search, "搜索文件") { onRoute("search") }
            HeaderButton(S.theme, "存储配色") { sheet = "color" }
            HeaderButton(S.more, "更多选项") { sheet = "more" }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp)) {
            @Composable fun RowScope.section(label: String, selected: Boolean, count: Int = 0, click: () -> Unit) {
                val emphasis by animateFloatAsState(if (selected) 1f else 0f)
                Column(Modifier.weight(1f).clickable(onClick = click), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.heightIn(min = 45.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = if (selected) ink else muted, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        if (count > 0) Text(if (count > 99) "99+" else count.toString(), color = accent, fontSize = 11.sp,
                            modifier = Modifier.padding(start = 4.dp).background(accent.copy(alpha = .11f), CircleShape).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                    Box(Modifier.size((22 * emphasis).dp, 3.dp).background(accent, CircleShape))
                }
            }
            StoragePage.entries.filter { it != StoragePage.FILES }.forEach { item ->
                section(item.title, page == item, if (item == StoragePage.TRANSFER) uploads + downloads else 0) { onPage(item) }
            }
            if (safeBox) section("保险箱", false) { onRoute("safebox") }
        }
        if (page == StoragePage.HOME) {
            val vm: MineViewModel = viewModel(factory = viewModelFactory { initializer { MineViewModel(AppGraph.users) } })
            LaunchedEffect(uploads, active) { if (active && uploads == 0 && !vm.state.loading) vm.reload() }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (provider == CloudProvider.PAN115) {
                    Pan115SpaceCard(active, uploads, vm.state.profile, accent, onPan115Filter) { onPage(StoragePage.FILES) }
                } else CapacityCard(vm.state.profile, vm.state.loading, accent) { onPage(StoragePage.FILES) }
                Column(Modifier.fillMaxWidth().background(panel, cardShape).padding(horizontal = 11.dp, vertical = 12.dp)) {
                    SectionTitle("常用功能", "编辑", S.edit, true) { sheet = "edit" }
                    tools.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { tool ->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable {
                                    if (tool == Shortcut.STARRED) onPan115Filter(FileTypeFilter.STARRED) else onRoute(tool.route)
                                }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    ToolIcon(tool, if (warm) accent else tool.color)
                                    Spacer(Modifier.height(8.dp))
                                    Text(tool.title, fontSize = 13.sp, color = ink.copy(alpha = .82f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (showRecent) {
                    val recent = RecentFiles.list()
                    Column(Modifier.fillMaxWidth().background(panel, cardShape).padding(horizontal = 11.dp, vertical = 11.dp)) {
                        SectionTitle("最近打开", "全部", S.chevronForward, false) { sheet = "recent" }
                        if (recent.isEmpty()) Text("打开过的网盘文件会显示在这里", fontSize = 13.sp, color = muted,
                            modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 18.dp))
                        recent.take(2).forEach { RecentRow(it, onOpen) }
                    }
                }
            }
        } else Box(Modifier.fillMaxSize()) { content() }
    }
    if (sheet.isNotBlank() && active) AppSheet(onDismiss = { sheet = "" }, scrollable = true) {
        fun close() { sheet = "" }
        @Composable fun entry(title: String, icon: ImageVector, value: String = "", action: () -> Unit) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = action).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(23.dp), tint = accent)
                Text(title, color = ink, fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp).weight(1f))
                Text(value, color = muted, fontSize = 14.sp)
            }
        }
        when (sheet) {
            "color" -> {
                listOf(false to "云合蓝", true to "暖金").forEach { (selected, label) ->
                    entry(label, S.theme, if (selected == warm) "使用中" else "") {
                        warm = selected
                        prefs.edit().putBoolean("warm", warm).apply()
                        close()
                    }
                }
            }
            "edit" -> {
                Text("按选择顺序排列，最多 8 项", fontSize = 14.sp, color = muted, modifier = Modifier.padding(12.dp))
                options.forEach { tool ->
                    val order = tools.indexOf(tool)
                    entry(tool.title, tool.symbol, if (order >= 0) (order + 1).toString() else "＋") {
                        if (order >= 0 && tools.size > 1) setTools(tools - tool)
                        else if (order < 0 && tools.size < 8) setTools(tools + tool)
                        else android.widget.Toast.makeText(context, if (order < 0) "请先移除一个常用功能" else "至少保留一项", 0).show()
                    }
                }
                entry("恢复默认", S.undo) { setTools(options.take(8)) }
                entry("完成", S.ok) { close() }
            }
            "recent" -> {
                val list = RecentFiles.list()
                if (list.isEmpty()) Text("还没有打开过文件", color = muted, modifier = Modifier.padding(16.dp))
                else entry("清空最近记录", S.delete) { RecentFiles.clear(); close() }
                list.forEach { RecentRow(it) { file -> close(); onOpen(file) } }
            }
            else -> {
                if (provider == CloudProvider.PAN115) {
                    entry("星标文件", S.starFill) { close(); onPan115Filter(FileTypeFilter.STARRED) }
                    entry("我的收藏", S.favorites) { close(); onRoute("favorites") }
                }
                entry("编辑常用功能", S.edit) { sheet = "edit" }
                entry("显示最近打开", if (showRecent) S.show else S.hide, if (showRecent) "已开启" else "已关闭") {
                    showRecent = !showRecent
                    prefs.edit().putBoolean("recent", showRecent).apply()
                    close()
                }
                entry("底栏设置", S.tune) { close(); onRoute("homeNav") }
                entry("设置", S.settings) { close(); onRoute("settings") }
            }
        }
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, title: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp, 48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, title, Modifier.size(23.dp), tint = ink)
    }
}

@Composable
private fun SectionTitle(title: String, action: String, symbol: ImageVector, iconFirst: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 41.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Row(Modifier.clickable(onClick = click).padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (iconFirst) Icon(symbol, null, Modifier.size(14.dp), tint = muted)
            Text(action, color = muted, fontSize = 13.sp)
            if (!iconFirst) Icon(symbol, null, Modifier.size(13.dp), tint = muted)
        }
    }
}

@Composable
private fun CapacityCard(profile: UserProfile?, loading: Boolean, accent: Color, click: () -> Unit) {
    val base = panel
    val ratio by animateFloatAsState(profile?.usedRatio ?: 0f)
    Row(Modifier.fillMaxWidth().clip(cardShape).background(Brush.horizontalGradient(listOf(base, lerp(base, accent, .10f))))
        .clickable(onClick = click).heightIn(min = 134.dp).padding(horizontal = 21.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("全部文件", fontWeight = FontWeight.Bold, color = ink, fontSize = 21.sp)
                Icon(S.chevronForward, null, Modifier.padding(start = 8.dp).size(15.dp), tint = ink)
            }
            Spacer(Modifier.height(9.dp))
            if (profile != null && profile.spaceTotal > 0) {
                Text("已用 ${formatSize(profile.spaceUsed)} / ${formatSize(profile.spaceTotal)}", fontSize = 13.sp, color = muted)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(accent.copy(alpha = .13f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(Brush.horizontalGradient(listOf(lerp(accent, Color.White, .34f), accent)), CircleShape))
                    }
                    Text("${(ratio * 100).roundToInt()}%", modifier = Modifier.padding(start = 10.dp), color = accent, fontSize = 13.sp)
                }
            } else Text(if (loading) "正在读取容量…" else "查看网盘目录", fontSize = 13.sp, color = muted)
        }
        Spacer(Modifier.width(18.dp))
        CloudFolder(accent, Modifier.width(104.dp).height(88.dp))
    }
}

@Composable
internal fun CloudFolder(accent: Color, modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 108f, size.height / 90f, pivot = Offset.Zero) {
            drawOval(Brush.radialGradient(listOf(accent.copy(alpha = .22f), Color.Transparent), Offset(56f,80f),48f), Offset(7f,72f), Size(96f,14f))
            rotate(-7f, Offset(54f,46f)) {
                val light = lerp(accent,Color(0xffbdeaff),.54f)
                drawRoundRect(light, Offset(6f,8f), Size(43f,28f), CornerRadius(10f))
                drawRoundRect(accent, Offset(6f,16f), Size(96f,61f), CornerRadius(11f))
                rotate(11f, Offset(50f,39f)) { drawRoundRect(lerp(light,Color.White,.54f), Offset(20f,10f),Size(70f,42f),CornerRadius(6f)) }
                rotate(3f, Offset(50f,39f)) { drawRoundRect(Color.White, Offset(14f,14f),Size(80f,43f),CornerRadius(6f)) }
                drawRoundRect(Brush.verticalGradient(listOf(light,accent),24f,75f),Offset(6f,25f),Size(95f,53f),CornerRadius(10f))
                drawCircle(Color.White, 11f, Offset(53f,48f))
                drawRoundRect(Color.White, Offset(34f,47f), Size(39f,16f), CornerRadius(10f))
            }
        }
    }
}

@Composable
private fun ToolIcon(tool: Shortcut, tint: Color) {
    val plain = tool in listOf(Shortcut.STARRED, Shortcut.FAVORITE, Shortcut.SAVE, Shortcut.SORT, Shortcut.TRASH, Shortcut.OFFLINE)
    val shape = if (tool in listOf(Shortcut.HISTORY, Shortcut.DOWNLOAD)) CircleShape else RoundedCornerShape(8.dp)
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        if (!plain) Box(Modifier.size(28.dp).background(Brush.verticalGradient(listOf(lerp(tint, Color.White, .24f), tint)), shape))
        Icon(tool.symbol, null, Modifier.size(if (plain) 32.dp else 19.dp), tint = if (plain) tint else Color.White)
        if (tool == Shortcut.OFFLINE) Icon(S.download, null, Modifier.size(15.dp), tint = Color.White)
        if (tool == Shortcut.SORT) Icon(S.visionSpark, null, Modifier.size(14.dp), tint = Color.White)
    }
}

@Composable
private fun RecentRow(item: OpenedFile, onOpen: (PanFile) -> Unit) {
    val file = item.file
    val symbol = when (file.name.substringAfterLast('.').lowercase()) {
        "mp4", "mkv", "mov", "avi" -> S.movie
        "png", "jpg", "webp", "jpeg" -> S.image
        "mp3", "flac", "wav" -> S.music1
        else -> S.document
    }
    Row(Modifier.fillMaxWidth().clickable { onOpen(file) }.padding(start = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(symbol, null, Modifier.size(44.dp).background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(11.dp)).padding(9.dp), tint = MiuixTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(file.name, color = ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${formatShortDateTime(item.opened)}  ·  ${formatSize(file.size)}", fontSize = 12.sp, color = muted)
        }
        HeaderButton(S.close1, "移除记录") { RecentFiles.remove(file.id) }
    }
}
