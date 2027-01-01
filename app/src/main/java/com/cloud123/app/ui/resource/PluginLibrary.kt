package com.cloud123.app.ui.resource

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.cloud123.app.core.*
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.SharedPlaybackPlaylist
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.MiuixSymbols as S
import kotlinx.coroutines.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.BufferedInputStream
import java.util.zip.ZipInputStream

private val primary @Composable get() = MiuixTheme.colorScheme.primary
private val ink @Composable get() = MiuixTheme.colorScheme.onSurface
private val muted @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private val registry = ResourcePluginStore

private fun importResource(ctx: Context, uri: Uri, accept: (String) -> Unit) {
    BufferedInputStream(requireNotNull(ctx.contentResolver.openInputStream(uri)) { "无法打开文件" }).use { stream ->
        stream.mark(8)
        val zip = stream.read() == 80 && stream.read() == 75
        stream.reset()
        if (!zip) {
            accept(registry.install(ctx, readPackageBytes(stream)).displayName)
            return
        }
        ZipInputStream(stream).use { archive ->
            var count = 0
            var seen = 0
            var size = 0L
            while (true) {
                val entry = archive.nextEntry ?: break
                require(++seen <= 40) { "合集中条目过多" }
                if (entry.isDirectory) continue
                require(entry.name.endsWith(".yhp", true)) { "请选择仅含 .yhp 文件的插件合集" }
                val bytes = readPackageBytes(archive)
                size += bytes.size
                require(++count <= 20 && size <= 64 * 1024 * 1024) { "插件合集过大" }
                accept(registry.install(ctx, bytes).displayName)
            }
            require(count > 0) { "压缩包里没有插件" }
        }
    }
}

@Composable
private fun PluginManager(
    installed: List<ResourcePackage>, enabled: List<ResourcePackage>, busy: Boolean,
    back: () -> Unit, choose: () -> Unit, more: (ResourcePackage) -> Unit, openSettings: (ResourcePackage) -> Unit,
    toggle: (ResourcePackage, Boolean) -> Unit, move: (Int, Int) -> Unit,
) {
    var sorting by remember { mutableStateOf(false) }
    fun exit() { if (sorting) sorting = false else back() }
    BackHandler { exit() }
    PluginSurface(if (sorting) "调整顺序" else "插件管理", ::exit, action = {
        if (installed.size > 1) Row(Modifier.heightIn(min = 44.dp).clip(CircleShape)
            .clickable(enabled = !busy) { sorting = !sorting }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!sorting) Icon(S.sort1, null, Modifier.padding(end = 5.dp).size(18.dp), tint = muted)
            Text(if (sorting) "完成" else "排序", fontSize = 15.sp, color = if (sorting) primary else ink)
        }
    }) {
        if (busy) Box(Modifier.fillMaxWidth().height(65.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        if (installed.isNotEmpty()) PluginGroup(if (sorting) "资源库显示顺序" else "已安装 "+installed.size+" 个   ·   已启用 "+enabled.size+" 个") {
            installed.forEachIndexed { index, pkg -> key(pkg.id) {
                if (index > 0) PluginDivider(78)
                val on = pkg in enabled
                Row(Modifier.fillMaxWidth().heightIn(min = 86.dp).combinedClickable(enabled = !busy && !sorting, onLongClickLabel = "更多操作",
                    onLongClick = { more(pkg) }, onClick = { openSettings(pkg) })
                    .padding(start = 16.dp, end = if (sorting) 8.dp else 17.dp), verticalAlignment = Alignment.CenterVertically) {
                    PluginLogo(pkg.id)
                    Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(pkg.displayName, fontSize = 17.sp, color = ink, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, modifier = Modifier.weight(1f, fill = false))
                            if (!sorting) Icon(S.chevronForward, "设置", Modifier.padding(start = 5.dp).size(12.dp), tint = ink.copy(.36f))
                        }
                        Text("v" + pkg.version, color = muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (sorting) {
                        PluginAction(S.chevronDown, "上移" + pkg.displayName, index > 0, flip = true) { move(index, -1) }
                        PluginAction(S.chevronDown, "下移" + pkg.displayName, index < installed.lastIndex) { move(index, 1) }
                    } else Switch(checked = on, onCheckedChange = { if (!busy) toggle(pkg, it) },
                        modifier = Modifier.semantics { contentDescription = "启用" + pkg.displayName })
                }
            } }
        }
        if (!sorting) {
            Spacer(Modifier.height(21.dp))
            PluginGroup {
                Row(Modifier.fillMaxWidth().heightIn(min = 81.dp).clickable(enabled = !busy, onClick = choose).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(S.add, null, Modifier.size(46.dp).background(primary.copy(.10f), RoundedCornerShape(15.dp)).padding(11.dp), tint = primary)
                    Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
                        Text("导入插件", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = ink)
                        Text("选择 .yhp 文件或 ZIP 合集", color = muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Icon(S.chevronForward, null, Modifier.size(15.dp), tint = muted)
                }
            }
            PluginNote("长按插件可更新或卸载。")
        }
    }
}

@Composable
private fun SmallAction(symbol: ImageVector, label: String, click: () -> Unit) {
    Box(Modifier.size(43.dp).clip(CircleShape).clickable(onClick = click), contentAlignment = Alignment.Center) {
        Icon(symbol, label, Modifier.size(21.dp), tint = ink)
    }
}

@Composable
internal fun PluginLibrary(
    bottom: Dp,
    transfer: (CloudProvider) -> Unit,
    play: (ResourceSearchItem, () -> Unit) -> Unit,
    open: Boolean,
    show: (Boolean) -> Unit,
    playShared: (SharedPlaybackPlaylist) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var change by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(emptyList<ResourcePackage>()) }
    var managing by remember { mutableStateOf(open && ResourceLibrarySessionState.managing) }
    var selected by remember { mutableStateOf(if (open) ResourceLibrarySessionState.selectedId else "") }
    var configuring by remember { mutableStateOf(managing && selected.isNotEmpty()) }
    var menu by remember { mutableStateOf<ResourcePackage?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf<ResourceSearchItem?>(null) }
    var message by remember { mutableStateOf("") }
    var switches by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf<ShelfItem?>(null) }
    val home = remember { ResourceHomeState() }
    val enabled = remember(installed, switches, change) { installed.filter { registry.enabled(app,it.id) } }
    fun notice(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    fun enter(id: String, item: ShelfItem? = null) {
        target = item
        selected = id
        ResourceLibrarySessionState.selectedId = id
        ResourceLibrarySessionState.managing = managing
        ResourceLibrarySessionState.pluginOpen = id.isNotEmpty() || managing
        show(ResourceLibrarySessionState.pluginOpen)
    }
    fun close() { configuring = false; search = ""; enter("") }
    fun manage(value: Boolean) { managing = value; close() }
    fun toggle(pkg: ResourcePackage, on: Boolean) {
        registry.toggle(app, pkg.id, on)
        if (!on && selected == pkg.id) close()
        switches++
    }
    fun finishSettings() { if (managing) close() else configuring = false }
    LaunchedEffect(change) {
        val packages = withContext(Dispatchers.IO) { registry.list(app) }
        installed = packages
        ready = true
        if (selected.isNotEmpty() && packages.none { it.id == selected && registry.enabled(app, it.id) }) close()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty() || busy) return@rememberLauncherForActivityResult
        busy = true
        message = "正在验证插件签名…"
        scope.launch {
            try {
                val imported = mutableListOf<String>()
                val errors = mutableListOf<String>()
                withContext(Dispatchers.IO) {
                    for (uri in uris.distinct().take(20)) {
                        try { importResource(app, uri) { imported.add(it) } }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { errors.add(e.message ?: "无法导入此文件") }
                        catch (_: LinkageError) { errors.add("插件与此版本不兼容") }
                    }
                }
                if (selected.isNotEmpty() && imported.isNotEmpty()) close()
                change++
                message = listOfNotNull(if (imported.isNotEmpty()) "已导入 ${imported.size} 个插件" else null, errors.firstOrNull()).joinToString("，")
                notice(message)
            } finally { busy = false }
        }
    }
    fun choose() { if (!busy) picker.launch(arrayOf("*/*")) }
    val active = installed.find { it.id == selected }
    var runtime by remember(active) { mutableStateOf<ResourcePlugin?>(null) }
    LaunchedEffect(active) {
        if (active != null) {
            try {
                runtime = withContext(Dispatchers.IO) { registry.load(app, active) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice("插件无法加载，请重新导入"); close() }
            catch (_: LinkageError) { notice("插件与当前云合不兼容"); close() }
        }
    }
    BackHandler(enabled = selected.isNotEmpty() && menu == null && saving == null) {
        if (configuring) finishSettings() else close()
    }
    if (active != null && open) {
        val module = runtime
        val host = ResourcePluginHost(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 10.dp,
            ::close, ::notice, transfer, play,
            pick = { item -> if (ResourceSourcePrefs.loadMagnetPlan()?.mode == MagnetMode.MANUAL) saving = item
                else play(item) { saving = item } },
            save = { saving = it },
            search = { query ->
                if (enabled.any { it.id == "magnet" }) { search = query; enter("magnet") }
                else notice("请先导入并启用磁力搜索插件")
            }, searchQuery = search, consumeQuery = { search = "" }, playShared = playShared)
        val controls = PluginControls(active, disable = { toggle(active, false) }, more = { menu = active })
        CompositionLocalProvider(LocalPluginControls provides controls, LocalShelfTarget provides target) { key(active.id, active.code) {
            if (module == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else if (configuring) module.Settings(::finishSettings)
            else if (active.id == "catalog") module.Content(host)
            else Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallAction(S.chevronBackward, "返回资源库", ::close)
                    Text(active.displayName, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink, modifier = Modifier.weight(1f))
                    SmallAction(S.settings, "插件设置") { configuring = true }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { module.Content(host) }
            }
        } }
    } else if (managing) {
        PluginManager(installed, enabled, busy || !ready, { manage(false) }, ::choose, more = { menu = it },
            openSettings = { pkg ->
                if (pkg !in enabled) menu = pkg
                else { configuring = true; enter(pkg.id) }
            }, toggle = ::toggle, move = { from, offset ->
                if (from in installed.indices && from + offset in installed.indices) {
                    val next = installed.toMutableList().apply { add(from + offset, removeAt(from)) }
                    registry.order(app, next.map { it.id })
                    installed = next
                }
            })
    } else {
        ResourceHome(home, bottom, enabled, installed.isEmpty(), ready, busy, message, ::choose,
            manage = { manage(true) }, openPlugin = { enter(it) }, openItem = { item ->
                if (item.link != null) saving = item.link else enter(item.owner, item)
            })
    }
    saving?.let { item -> SaveMagnetSheet(item = item, onDismiss = { saving = null }, onSaved = { p, msg ->
        saving = null; notice(msg); transfer(p)
    }) }
    menu?.let { pkg ->
        fun dismiss() { menu = null; confirm = false }
        AppSheet(onDismiss = ::dismiss) {
            Text(pkg.displayName, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = ink, modifier = Modifier.padding(12.dp))
            @Composable fun action(title: String, destructive: Boolean = false, click: () -> Unit) {
                Text(title, color = if (destructive) MiuixTheme.colorScheme.error else ink, fontSize = 16.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = click).padding(14.dp))
            }
            if (confirm) {
                Text("只移除插件包，保留账号、站源和收藏。重新导入即可继续使用。", color = muted, modifier = Modifier.padding(12.dp))
                action("确认卸载", true) {
                    runCatching { registry.remove(app, pkg.id) }.onSuccess { if (active == pkg) close(); change++ }.onFailure { notice("卸载失败") }
                    dismiss()
                }
                action("取消", click = ::dismiss)
            } else {
                if (pkg !in enabled) action("启用插件") { toggle(pkg, true); dismiss() }
                action("导入更新") { dismiss(); choose() }
                action("卸载插件", true) { confirm = true }
            }
        }
    }
}
